package com.crossdarkrix.androscp

import java.io.InputStream
import java.io.OutputStream

data class REntry(
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val mtime: Long, // epoch millis, 0 = unknown
    val perm: String = ""
)

/** Blocking remote file system. All calls happen off the UI thread. */
interface RemoteFs {
    fun list(path: String): List<REntry>
    fun download(path: String, out: OutputStream, progress: (Long) -> Unit)
    fun upload(path: String, input: InputStream, size: Long, progress: (Long) -> Unit)
    fun delete(path: String, isDir: Boolean)
    fun mkdir(path: String)
    fun rename(from: String, to: String)
    fun close()
}

/** Implemented by the SFTP backend: run a shell command over SSH. */
interface SshExec {
    fun exec(command: String): String
}

fun createFs(s: Session): RemoteFs = when (s.proto) {
    Proto.FTP, Proto.FTPS -> FtpFs(s)
    Proto.SFTP -> SftpFs(s)
    Proto.WEBDAV, Proto.WEBDAVS -> WebDavFs(s)
}

fun joinPath(dir: String, name: String): String =
    if (dir.endsWith("/")) dir + name else "$dir/$name"

fun parentPath(path: String): String {
    val p = path.trimEnd('/')
    val idx = p.lastIndexOf('/')
    return if (idx <= 0) "/" else p.substring(0, idx)
}
