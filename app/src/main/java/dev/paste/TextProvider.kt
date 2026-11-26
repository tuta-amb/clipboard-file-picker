package dev.paste

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID

/** Read-only provider for clipboard text written to private cache files. */
class TextProvider : ContentProvider() {

    companion object {
        private const val DIR = "paste"
        private const val MAX_AGE_MS = 60 * 60 * 1000L

        private fun dir(ctx: Context) = File(ctx.cacheDir, DIR).apply { mkdirs() }

        fun write(ctx: Context, body: String, type: String): Uri {
            val ext = if (type == "text/html") "html" else "txt"
            val id = UUID.randomUUID().toString()
            File(dir(ctx), "$id.$ext").writeText(body, Charsets.UTF_8)
            return Uri.parse("content://${ctx.packageName}.text/$id.$ext")
        }

        fun cleanup(ctx: Context) {
            val cutoff = System.currentTimeMillis() - MAX_AGE_MS
            dir(ctx).listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
        }
    }

    override fun onCreate() = true

    private fun resolve(uri: Uri): File? {
        val name = uri.lastPathSegment ?: return null
        if (uri.pathSegments.size != 1) return null
        val base = dir(context!!).canonicalFile
        val f = File(base, name).canonicalFile
        return if (f.parentFile == base && f.isFile) f else null
    }

    override fun getType(uri: Uri): String? = when (uri.lastPathSegment?.substringAfterLast('.')) {
        "html" -> "text/html"
        "txt" -> "text/plain"
        else -> null
    }

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? {
        val f = resolve(uri) ?: return null
        val cols = p ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val c = MatrixCursor(cols)
        val name = "clipboard." + f.extension
        c.addRow(cols.map { when (it) {
            OpenableColumns.DISPLAY_NAME -> name
            OpenableColumns.SIZE -> f.length()
            else -> null
        } }.toTypedArray())
        return c
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read-only")
        val f = resolve(uri) ?: throw java.io.FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
