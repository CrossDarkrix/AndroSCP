package com.crossdarkrix.androscp

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.SftpProgressMonitor
import java.io.InputStream
import java.io.OutputStream

class SftpFs(private val s: Session) : RemoteFs, SshExec {
    private val session: com.jcraft.jsch.Session
    private val sftp: ChannelSftp

    /** ChannelSftp is not thread-safe: thumbnails and transfers share
     *  this one channel, so every operation is serialized on [lock]. */
    private val lock = Object()

    init {
        val jsch = JSch()
        session = jsch.getSession(s.user, s.host, s.port)
        session.setPassword(s.pass)
        session.setConfig("StrictHostKeyChecking", "no")
        session.timeout = 30000
        session.setServerAliveInterval(15000)
        session.connect(15000)
        val ch = session.openChannel("sftp")
        ch.connect(15000)
        sftp = ch as ChannelSftp
    }

    private fun monitor(progress: (Long) -> Unit): SftpProgressMonitor =
        object : SftpProgressMonitor {
            private var done = 0L
            override fun init(op: Int, src: String?, dest: String?, max: Long) {}
            override fun count(count: Long): Boolean {
                done += count
                progress(done)
                return true
            }
            override fun end() {}
        }

    override fun list(path: String): List<REntry> = synchronized(lock) {
        val out = mutableListOf<REntry>()
        val v = sftp.ls(path)
        for (o in v) {
            val e = o as ChannelSftp.LsEntry
            if (e.filename == "." || e.filename == "..") continue
            val a = e.attrs
            var dir = a.isDir
            if (!dir && a.isLink) {
                // Symlink: follow it so a link to a folder behaves as a folder.
                try {
                    dir = sftp.stat(joinPath(path, e.filename)).isDir
                } catch (ex: Exception) {
                    // broken link: keep it a file
                }
            }
            out.add(
                REntry(
                    name = e.filename,
                    isDir = dir,
                    size = a.size,
                    mtime = a.mTime.toLong() * 1000L,
                    perm = a.permissionsString
                )
            )
        }
        out.sortedWith(
            compareByDescending<REntry> { it.isDir }.thenBy { it.name.lowercase() })
    }

    override fun download(path: String, out: OutputStream, progress: (Long) -> Unit) =
        synchronized(lock) { sftp.get(path, out, monitor(progress)) }

    override fun upload(path: String, input: InputStream, size: Long, progress: (Long) -> Unit) =
        synchronized(lock) { sftp.put(input, path, monitor(progress), ChannelSftp.OVERWRITE) }

    override fun delete(path: String, isDir: Boolean) =
        synchronized(lock) { if (isDir) sftp.rmdir(path) else sftp.rm(path) }

    override fun mkdir(path: String) = synchronized(lock) { sftp.mkdir(path) }

    override fun rename(from: String, to: String) =
        synchronized(lock) { sftp.rename(from, to) }

    override fun exec(command: String): String {
        val ch = session.openChannel("exec") as ChannelExec
        ch.setCommand(command)
        ch.setErrStream(null)
        val inp = ch.inputStream
        val err = ch.errStream
        ch.connect(15000)
        val outText = inp.bufferedReader().readText()
        val errText = try {
            err.bufferedReader().readText()
        } catch (e: Exception) {
            ""
        }
        val code = ch.exitStatus
        ch.disconnect()
        return buildString {
            append(outText)
            if (errText.isNotEmpty()) {
                if (isNotEmpty() && !endsWith("\n")) append("\n")
                append(errText)
            }
            append("\n[exit $code]")
        }
    }

    override fun close() {
        try {
            sftp.disconnect()
        } catch (e: Exception) {
        }
        try {
            session.disconnect()
        } catch (e: Exception) {
        }
    }
}
