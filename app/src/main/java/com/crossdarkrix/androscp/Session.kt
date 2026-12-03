package com.crossdarkrix.androscp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Proto(val label: String, val defaultPort: Int) {
    FTP("FTP", 21),
    FTPS("FTPS", 21),
    SFTP("SFTP (SSH)", 22),
    WEBDAV("WebDAV", 80),
    WEBDAVS("WebDAV (HTTPS)", 443)
}

data class Session(
    var name: String = "",
    var proto: Proto = Proto.SFTP,
    var host: String = "",
    var port: Int = 22,
    var user: String = "",
    var pass: String = "",
    var basePath: String = "/"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("proto", proto.name)
        put("host", host)
        put("port", port)
        put("user", user)
        put("pass", pass)
        put("basePath", basePath)
    }

    companion object {
        fun fromJson(o: JSONObject): Session = Session(
            name = o.optString("name"),
            proto = try {
                Proto.valueOf(o.optString("proto", "SFTP"))
            } catch (e: Exception) {
                Proto.SFTP
            },
            host = o.optString("host"),
            port = o.optInt("port", 22),
            user = o.optString("user"),
            pass = o.optString("pass"),
            basePath = o.optString("basePath", "/")
        )
    }
}

object SessionStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "sessions.json")

    fun load(ctx: Context): MutableList<Session> {
        val f = file(ctx)
        if (!f.exists()) {
            // First run: one ready-made entry for the user's own hub PC.
            val seed = mutableListOf(
                Session(
                    name = "1335U WebDAV",
                    proto = Proto.WEBDAV,
                    host = "100.124.4.34",
                    port = 8079,
                    user = "Muse",
                    pass = "",
                    basePath = "/"
                )
            )
            save(ctx, seed)
            Diag.log("sessions: seeded ${seed.size}")
            return seed
        }
        parse(f)?.let {
            Diag.log("sessions: loaded ${it.size}")
            return it
        }
        // The main file is corrupt (e.g. the process was OOM-killed in
        // the middle of a write): recover from the backup copy instead
        // of losing every saved connection.
        parse(File(ctx.filesDir, "sessions.json.bak"))?.let {
            Diag.log("sessions: MAIN CORRUPT, recovered ${it.size} from backup")
            return it
        }
        Diag.log("sessions: MAIN AND BACKUP UNREADABLE, starting empty")
        return mutableListOf()
    }

    private fun parse(f: File): MutableList<Session>? {
        return try {
            val arr = JSONArray(f.readText())
            MutableList(arr.length()) { Session.fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            null
        }
    }

    fun save(ctx: Context, list: List<Session>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        val text = arr.toString()
        val dir = ctx.filesDir
        // Write to a temp file and rename it over the real one, so a
        // kill mid-write can never leave a truncated sessions.json.
        val tmp = File(dir, "sessions.json.tmp")
        tmp.writeText(text)
        val main = File(dir, "sessions.json")
        if (!tmp.renameTo(main)) {
            main.writeText(text)
            tmp.delete()
        }
        try {
            File(dir, "sessions.json.bak").writeText(text)
        } catch (e: Exception) {
        }
        Diag.log("sessions: saved ${list.size}")
    }
}
