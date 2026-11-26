package dev.paste

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.FileNotFoundException

class PasteTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = inst.targetContext

    private fun setClip(c: ClipData?) {
        inst.runOnMainSync {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (c == null) cm.clearPrimaryClip() else cm.setPrimaryClip(c)
        }
    }

    private fun launch(action: String = Intent.ACTION_GET_CONTENT, type: String = "*/*",
                       mimes: Array<String>? = null, multiple: Boolean = false): Pair<Int, Intent?> {
        val i = Intent(ctx, PasteActivity::class.java).setAction(action).setType(type)
            .addCategory(Intent.CATEGORY_OPENABLE)
        if (mimes != null) i.putExtra(Intent.EXTRA_MIME_TYPES, mimes)
        if (multiple) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        ActivityScenario.launchActivityForResult<PasteActivity>(i).use { sc ->
            val r = sc.result
            return r.resultCode to r.resultData
        }
    }

    private fun read(u: Uri) = ctx.contentResolver.openInputStream(u)!!.use { it.readBytes().toString(Charsets.UTF_8) }

    @Before fun clear() { setClip(null) }

    @Test fun textClipReturnsPlainTextFile() {
        setClip(ClipData.newPlainText("t", "hello world"))
        val (code, data) = launch()
        assertEquals(Activity.RESULT_OK, code)
        assertEquals("text/plain", data!!.type)
        assertEquals("hello world", read(data.data!!))
        ctx.contentResolver.query(data.data!!, null, null, null, null)!!.use {
            assertTrue(it.moveToFirst())
            assertEquals("clipboard.txt", it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)))
            assertEquals(11L, it.getLong(it.getColumnIndexOrThrow(OpenableColumns.SIZE)))
        }
    }

    @Test fun unicodeTextRoundTrips() {
        val s = "héllo 日本語 🎉\nline2"
        setClip(ClipData.newPlainText("t", s))
        val (code, data) = launch(Intent.ACTION_OPEN_DOCUMENT)
        assertEquals(Activity.RESULT_OK, code)
        assertEquals(s, read(data!!.data!!))
    }

    @Test fun emptyClipboardCancels() {
        val (code, _) = launch()
        assertEquals(Activity.RESULT_CANCELED, code)
    }

    @Test fun emptyStringCancels() {
        setClip(ClipData.newPlainText("t", ""))
        assertEquals(Activity.RESULT_CANCELED, launch().first)
    }

    @Test fun textDoesNotMatchImageFilter() {
        setClip(ClipData.newPlainText("t", "hello"))
        assertEquals(Activity.RESULT_CANCELED, launch(type = "image/*").first)
        assertEquals(Activity.RESULT_CANCELED, launch(mimes = arrayOf("image/png", "application/pdf")).first)
    }

    @Test fun textMatchesTextWildcardAndExplicitList() {
        setClip(ClipData.newPlainText("t", "abc"))
        assertEquals(Activity.RESULT_OK, launch(type = "text/*").first)
        assertEquals(Activity.RESULT_OK, launch(mimes = arrayOf("image/png", "text/plain")).first)
    }

    @Test fun htmlPreferredWhenOnlyHtmlAccepted() {
        setClip(ClipData.newHtmlText("t", "plain", "<b>bold</b>"))
        val (code, data) = launch(type = "text/html")
        assertEquals(Activity.RESULT_OK, code)
        assertEquals("text/html", data!!.type)
        assertEquals("<b>bold</b>", read(data.data!!))
        val (c2, d2) = launch()
        assertEquals(Activity.RESULT_OK, c2)
        assertEquals("text/plain", d2!!.type)
    }

    @Test fun multipleItemsOnlyWhenAllowed() {
        val c = ClipData.newPlainText("t", "one")
        c.addItem(ClipData.Item("two"))
        setClip(c)
        val (_, single) = launch()
        assertEquals(1, single!!.clipData!!.itemCount)
        val (code, multi) = launch(multiple = true)
        assertEquals(Activity.RESULT_OK, code)
        assertEquals(2, multi!!.clipData!!.itemCount)
        assertEquals("two", read(multi.clipData!!.getItemAt(1).uri))
    }

    @Test fun contentUriPassesThroughWithType() {
        val u = TextProvider.write(ctx, "pass", "text/plain")
        setClip(ClipData.newRawUri("u", u))
        val (code, data) = launch()
        assertEquals(Activity.RESULT_OK, code)
        assertEquals(u, data!!.data)
        assertEquals("text/plain", data.type)
        assertTrue(data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test fun contentUriFilteredByType() {
        val u = TextProvider.write(ctx, "pass", "text/plain")
        setClip(ClipData.newRawUri("u", u))
        assertEquals(Activity.RESULT_CANCELED, launch(type = "image/*").first)
    }

    @Test fun fileUriIsNeverReturned() {
        val c = try { ClipData.newRawUri("f", Uri.parse("file:///etc/hosts")) } catch (e: Exception) { return }
        try { setClip(c) } catch (e: Exception) { return }
        assertEquals(Activity.RESULT_CANCELED, launch().first)
    }

    @Test fun providerRejectsTraversalAndWrites() {
        val good = TextProvider.write(ctx, "x", "text/plain")
        val base = "content://${ctx.packageName}.text/"
        for (bad in listOf("..%2F..%2Fshared_prefs%2Fx", "..%2Fx.txt", "nonexistent.txt", "a/b.txt")) {
            try {
                ctx.contentResolver.openInputStream(Uri.parse(base + bad))?.close()
                fail("expected failure for $bad")
            } catch (e: FileNotFoundException) {
            } catch (e: SecurityException) {
            }
        }
        try {
            ctx.contentResolver.openOutputStream(good, "w")!!.close()
            fail("write must be rejected")
        } catch (e: SecurityException) {
        } catch (e: FileNotFoundException) {
        }
        assertEquals("text/plain", ctx.contentResolver.getType(good))
    }
}
