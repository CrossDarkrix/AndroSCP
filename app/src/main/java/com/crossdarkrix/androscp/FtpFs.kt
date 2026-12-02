package com.crossdarkrix.androscp

import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPSClient
import java.io.InputStream
import java.io.OutputStream

class FtpFs(private val s: Session) : RemoteFs {
    private val client: FTPClient

    /** One FTP control connection is not thread-safe either (thumbnails
     *  share it with transfers), so operations are serialized. */
    private val lock = Object()

    init {
        client = if (s.proto == Proto.FTPS) FTPSClient("TLS", false) else FTPClient()
        client.connectTimeout = 15000
        client.defaultTimeout = 30000
        client.connect(s.host, s.port)
        val reply = client.replyCode
        if (!org.apache.commons.net.ftp.FTPReply.isPositiveCompletion(reply)) {
            client.disconnect()
            throw RuntimeException("FTP server refused connection: $reply")
        }
        if (!client.login(s.user, s.pass)) {
            throw RuntimeException("FTP login failed")
        }
        if (client is FTPSClient) {
            client.execPBSZ(0)
            client.execPROT("P")
        }
        client.enterLocalPassiveMode()
        client.setFileType(FTP.BINARY_FILE_TYPE)
        client.controlEncoding = "UTF-8"
    }

    private fun permString(f: org.apache.commons.net.ftp.FTPFile): String {
        val sb = StringBuilder(if (f.isDirectory) "d" else "-")
        val whos = intArrayOf(
            org.apache.commons.net.ftp.FTPFile.USER_ACCESS,
            org.apache.commons.net.ftp.FTPFile.GROUP_ACCESS,
            org.apache.commons.net.ftp.FTPFile.WORLD_ACCESS)
        val accs = intArrayOf(
            org.apache.commons.net.ftp.FTPFile.READ_PERMISSION,
            org.apache.commons.net.ftp.FTPFile.WRITE_PERMISSION,
            org.apache.commons.net.ftp.FTPFile.EXECUTE_PERMISSION)
        val chars = charArrayOf('r', 'w', 'x')
        for (w in whos) {
            for (i in accs.indices) {
                sb.append(if (f.hasPermission(w, accs[i])) chars[i] else '-')
            }
        }
        return sb.toString()
    }

    override fun list(path: String): List<REntry> =
        synchronized(lock) { listLocked(path) }

    private fun listLocked(path: String): List<REntry> =
        client.listFiles(path).filter { it.name != "." && it.name != ".." }.map { f ->
            REntry(
                name = f.name,
                isDir = f.isDirectory,
                size = f.size,
                mtime = f.timestamp?.timeInMillis ?: 0L,
                perm = permString(f)
            )
        }.sortedWith(compareByDescending<REntry> { it.isDir }.thenBy { it.name.lowercase() })

    override fun download(path: String, out: OutputStream, progress: (Long) -> Unit) =
        synchronized(lock) { downloadLocked(path, out, progress) }

    private fun downloadLocked(path: String, out: OutputStream, progress: (Long) -> Unit) {
        val inp = client.retrieveFileStream(path)
            ?: throw RuntimeException("FTP download failed: ${client.replyString.trim()}")
        var done = 0L
        val buf = ByteArray(64 * 1024)
        inp.use {
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                done += n
                progress(done)
            }
        }
        out.flush()
        if (!client.completePendingCommand()) {
            throw RuntimeException("FTP download incomplete: ${client.replyString.trim()}")
        }
    }

    override fun upload(path: String, input: InputStream, size: Long, progress: (Long) -> Unit) =
        synchronized(lock) { uploadLocked(path, input, size, progress) }

    private fun uploadLocked(path: String, input: InputStream, size: Long, progress: (Long) -> Unit) {
        val out = client.storeFileStream(path)
            ?: throw RuntimeException("FTP upload failed: ${client.replyString.trim()}")
        var done = 0L
        val buf = ByteArray(64 * 1024)
        out.use {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                it.write(buf, 0, n)
                done += n
                progress(done)
            }
        }
        if (!client.completePendingCommand()) {
            throw RuntimeException("FTP upload incomplete: ${client.replyString.trim()}")
        }
    }

    override fun delete(path: String, isDir: Boolean) = synchronized(lock) {
        val ok = if (isDir) client.removeDirectory(path) else client.deleteFile(path)
        if (!ok) throw RuntimeException("FTP delete failed: ${client.replyString.trim()}")
    }

    override fun mkdir(path: String) = synchronized(lock) {
        if (!client.makeDirectory(path)) {
            throw RuntimeException("FTP mkdir failed: ${client.replyString.trim()}")
        }
    }

    override fun rename(from: String, to: String) = synchronized(lock) {
        if (!client.rename(from, to)) {
            throw RuntimeException("FTP rename failed: ${client.replyString.trim()}")
        }
    }

    override fun close() {
        try {
            client.logout()
        } catch (e: Exception) {
        }
        try {
            client.disconnect()
        } catch (e: Exception) {
        }
    }
}
