package dev.paste

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * File picker entry ("Paste") that returns whatever is on the clipboard.
 *
 * - content:// URIs are passed through with a read grant.
 * - Plain text / HTML is written to a private cache file and served by [TextProvider].
 * - file:// URIs are dropped (not shareable on modern Android, and unsafe).
 * - Honors the caller's MIME filter (intent type + EXTRA_MIME_TYPES) and EXTRA_ALLOW_MULTIPLE.
 * - Reads the clipboard once, after window focus (Android 10+ blocks unfocused reads).
 */
class PasteActivity : Activity() {

    private var handled = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !handled) {
            handled = true
            run()
        }
    }

    private fun fail(msg: Int) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun run() {
        val clip: ClipData? = try {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        } catch (e: SecurityException) {
            null
        }
        if (clip == null || clip.itemCount == 0) return fail(R.string.empty)

        val filters = acceptedTypes()
        val multiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        TextProvider.cleanup(this)

        val results = ArrayList<Pair<Uri, String>>()
        var sawReadError = false
        for (i in 0 until clip.itemCount) {
            val item = clip.getItemAt(i)
            val uri = item.uri
            var added = false
            if (uri != null && uri.scheme == "content") {
                var readErr = false
                val type = try {
                    contentResolver.getType(uri)
                } catch (e: Exception) {
                    readErr = true
                    null
                } ?: itemFallbackType(clip)
                if (readErr) sawReadError = true
                if (matches(filters, type)) {
                    results.add(uri to type)
                    added = true
                }
            }
            // Non-content URIs (file://, http) are never passed through; fall back to the item's text.
            if (!added && (uri == null || uri.scheme != "content")) {
                val html = item.htmlText
                val text = item.text?.toString()
                val choice = when {
                    !text.isNullOrEmpty() && matches(filters, "text/plain") -> text to "text/plain"
                    !html.isNullOrEmpty() && matches(filters, "text/html") -> html to "text/html"
                    !text.isNullOrEmpty() && matches(filters, "text/*") -> text to "text/plain"
                    else -> null
                }
                if (choice != null) {
                    try {
                        results.add(TextProvider.write(this, choice.first, choice.second) to choice.second)
                    } catch (e: Exception) {
                        sawReadError = true
                    }
                }
            }
            if (!multiple && results.isNotEmpty()) break
        }

        if (results.isEmpty()) return fail(if (sawReadError) R.string.unreadable else R.string.no_match)

        val out = Intent()
        val first = results[0]
        out.setDataAndType(first.first, first.second)
        val cd = ClipData("paste", arrayOf(first.second), ClipData.Item(first.first))
        for (j in 1 until results.size) cd.addItem(ClipData.Item(results[j].first))
        out.clipData = cd
        out.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        setResult(RESULT_OK, out)
        finish()
    }

    /** Best guess when the provider cannot report a type: first real clip MIME type, never the uri-list marker. */
    private fun itemFallbackType(clip: ClipData): String {
        val d = clip.description
        for (i in 0 until d.mimeTypeCount) {
            val t = d.getMimeType(i)
            if (t != "text/uri-list" && !t.startsWith("text/vnd.android.intent")) return t
        }
        return "application/octet-stream"
    }

    private fun acceptedTypes(): List<String> {
        val list = ArrayList<String>()
        intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.let { list.addAll(it) }
        if (list.isEmpty()) intent.type?.let { list.add(it) }
        return if (list.isEmpty()) listOf("*/*") else list
    }

    private fun matches(filters: List<String>, type: String): Boolean = filters.any { f ->
        when {
            f == "*/*" || f == "*" -> true
            f.endsWith("/*") -> type.startsWith(f.dropLast(1), ignoreCase = true)
            else -> f.equals(type, ignoreCase = true)
        }
    }
}
