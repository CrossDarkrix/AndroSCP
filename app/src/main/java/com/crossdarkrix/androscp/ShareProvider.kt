package com.crossdarkrix.androscp

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Serves files to other apps for "Open with…". URIs carry an opaque
 * token instead of a path; the provider is not exported, and each
 * VIEW intent grants read access to exactly that one URI.
 */
class ShareProvider : ContentProvider() {

    companion object {
        private val paths = ConcurrentHashMap<String, String>()

        fun register(ctx: Context, file: File): Uri {
            val token = UUID.randomUUID().toString()
            paths[token] = file.absolutePath
            return Uri.parse("content://${ctx.packageName}.share/f/$token")
        }

        fun mimeOf(name: String): String {
            val ext = name.substringAfterLast('.', "").lowercase()
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "application/octet-stream"
        }
    }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val token = uri.lastPathSegment ?: throw FileNotFoundException("no token")
        val path = paths[token] ?: throw FileNotFoundException("unknown token")
        return ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String {
        val token = uri.lastPathSegment ?: return "application/octet-stream"
        val path = paths[token] ?: return "application/octet-stream"
        return mimeOf(path)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
