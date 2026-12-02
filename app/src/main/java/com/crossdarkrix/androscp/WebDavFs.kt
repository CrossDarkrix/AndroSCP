package com.crossdarkrix.androscp

import android.net.Uri
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.Route
import okio.BufferedSink
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Digest (RFC 7616, MD5) + Basic authenticator for OkHttp. */
class DigestAuthenticator(private val user: String, private val pass: String) : Authenticator {
    private val nc = AtomicInteger(0)

    override fun authenticate(route: Route?, response: Response): Request? {
        if (responseCount(response) >= 3) return null
        val header = response.header("WWW-Authenticate") ?: return null
        val req = response.request
        return if (header.startsWith("Digest", ignoreCase = true)) {
            val params = parseParams(header.substring(6))
            val realm = params["realm"] ?: ""
            val nonce = params["nonce"] ?: return null
            val qop = params["qop"]?.split(",")?.map { it.trim() }
                ?.firstOrNull { it == "auth" }
            val opaque = params["opaque"]
            val uri = req.url.encodedPath.ifEmpty { "/" } +
                (req.url.encodedQuery?.let { "?$it" } ?: "")
            val cnonce = md5(System.nanoTime().toString()).substring(0, 16)
            val ha1 = md5("$user:$realm:$pass")
            val ha2 = md5("${req.method}:$uri")
            val ncStr = "%08x".format(nc.incrementAndGet())
            val resp = if (qop != null) md5("$ha1:$nonce:$ncStr:$cnonce:$qop:$ha2")
            else md5("$ha1:$nonce:$ha2")
            val auth = buildString {
                append("Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\", ")
                append("uri=\"$uri\", response=\"$resp\"")
                if (qop != null) append(", qop=$qop, nc=$ncStr, cnonce=\"$cnonce\"")
                if (opaque != null) append(", opaque=\"$opaque\"")
            }
            req.newBuilder().header("Authorization", auth).build()
        } else if (header.startsWith("Basic", ignoreCase = true)) {
            val cred = okhttp3.Credentials.basic(user, pass)
            req.newBuilder().header("Authorization", cred).build()
        } else {
            null
        }
    }

    private fun responseCount(response: Response): Int {
        var r: Response? = response
        var count = 1
        while (r?.priorResponse != null) {
            count++
            r = r.priorResponse
        }
        return count
    }

    private fun parseParams(s: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        var i = 0
        while (i < s.length) {
            while (i < s.length && (s[i] == ' ' || s[i] == ',')) i++
            if (i >= s.length) break
            val eq = s.indexOf('=', i)
            if (eq < 0) break
            val key = s.substring(i, eq).trim()
            var j = eq + 1
            val value: String
            if (j < s.length && s[j] == '"') {
                val end = s.indexOf('"', j + 1)
                value = s.substring(j + 1, end)
                j = end + 1
            } else {
                var end = s.indexOf(',', j)
                if (end < 0) end = s.length
                value = s.substring(j, end).trim()
                j = end
            }
            out[key] = value
            i = j
        }
        return out
    }

    companion object {
        fun md5(s: String): String {
            val d = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            return d.joinToString("") { "%02x".format(it) }
        }
    }
}

class WebDavFs(private val s: Session) : RemoteFs {
    private val scheme = if (s.proto == Proto.WEBDAVS) "https" else "http"
    private val base = "$scheme://${s.host}:${s.port}"
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .authenticator(DigestAuthenticator(s.user, s.pass))
        .build()

    private fun urlFor(path: String): String {
        val encoded = path.split("/").joinToString("/") { Uri.encode(it) }
        return base + encoded
    }

    private fun request(path: String): Request.Builder =
        Request.Builder().url(urlFor(path))

    override fun list(path: String): List<REntry> {
        val body = ("<?xml version=\"1.0\" encoding=\"utf-8\" ?>" +
            "<propfind xmlns=\"DAV:\"><prop><resourcetype/><getcontentlength/>" +
            "<getlastmodified/></prop></propfind>")
            .toRequestBody("application/xml".toMediaTypeOrNull())
        val req = request(path).method("PROPFIND", body)
            .header("Depth", "1").build()
        client.newCall(req).execute().use { resp ->
            if (resp.code != 207) throw RuntimeException("WebDAV PROPFIND: HTTP ${resp.code}")
            val text = resp.body?.string() ?: throw RuntimeException("WebDAV: empty response")
            return parseList(text, path)
        }
    }

    private fun parseList(xml: String, dirPath: String): List<REntry> {
        val out = mutableListOf<REntry>()
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(xml.reader())
        var href: String? = null
        var isDir = false
        var size = 0L
        var mtime = 0L
        var inResponse = false
        var tag: String? = null
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    tag = parser.name.substringAfter(':')
                    when (tag) {
                        "response" -> {
                            inResponse = true
                            href = null; isDir = false; size = 0L; mtime = 0L
                        }
                        "collection" -> isDir = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inResponse) {
                        val t = parser.text ?: ""
                        when (tag) {
                            "href" -> href = t
                            "getcontentlength" -> size = t.trim().toLongOrNull() ?: 0L
                            "getlastmodified" -> mtime = parseHttpDate(t.trim())
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.substringAfter(':') == "response" && href != null) {
                        val decoded = Uri.decode(href).trimEnd('/')
                        val dirNorm = dirPath.trimEnd('/')
                        if (decoded != dirNorm && decoded.startsWith(dirNorm)) {
                            val name = decoded.substring(dirNorm.length)
                                .trimStart('/').substringBefore('/')
                            if (name.isNotEmpty()) {
                                out.add(REntry(name, isDir, size, mtime))
                            }
                        }
                        inResponse = false
                    }
                    tag = null
                }
            }
            ev = parser.next()
        }
        return out.sortedWith(
            compareByDescending<REntry> { it.isDir }.thenBy { it.name.lowercase() })
    }

    private fun parseHttpDate(s: String): Long {
        val fmts = arrayOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM dd HH:mm:ss yyyy"
        )
        for (f in fmts) {
            try {
                return SimpleDateFormat(f, Locale.US).parse(s)?.time ?: 0L
            } catch (e: Exception) {
            }
        }
        return 0L
    }

    override fun download(path: String, out: OutputStream, progress: (Long) -> Unit) {
        client.newCall(request(path).get().build()).execute().use { resp ->
            if (!resp.isSuccessful) throw RuntimeException("WebDAV GET: HTTP ${resp.code}")
            val body = resp.body ?: throw RuntimeException("WebDAV GET: no body")
            var done = 0L
            val buf = ByteArray(64 * 1024)
            body.byteStream().use {
                while (true) {
                    val n = it.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    progress(done)
                }
            }
            out.flush()
        }
    }

    override fun upload(path: String, input: InputStream, size: Long, progress: (Long) -> Unit) {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaTypeOrNull()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) {
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    sink.write(buf, 0, n)
                    done += n
                    progress(done)
                }
            }
        }
        client.newCall(request(path).put(body).build()).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 201 && resp.code != 204) {
                throw RuntimeException("WebDAV PUT: HTTP ${resp.code}")
            }
        }
    }

    override fun delete(path: String, isDir: Boolean) {
        client.newCall(request(path).delete().build()).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 404) {
                throw RuntimeException("WebDAV DELETE: HTTP ${resp.code}")
            }
        }
    }

    override fun mkdir(path: String) {
        val req = request(path).method("MKCOL", null).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 405) {
                throw RuntimeException("WebDAV MKCOL: HTTP ${resp.code}")
            }
        }
    }

    override fun rename(from: String, to: String) {
        val req = request(from).method("MOVE", null)
            .header("Destination", urlFor(to))
            .header("Overwrite", "T").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw RuntimeException("WebDAV MOVE: HTTP ${resp.code}")
        }
    }

    override fun close() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}

fun String.toRequestBody(media: okhttp3.MediaType?): RequestBody =
    object : RequestBody() {
        private val bytes = this@toRequestBody.toByteArray(Charsets.UTF_8)
        override fun contentType() = media
        override fun contentLength() = bytes.size.toLong()
        override fun writeTo(sink: BufferedSink) {
            sink.write(bytes)
        }
    }
