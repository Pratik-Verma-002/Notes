package app.notes.secret.cwp.nativeengine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Loads the real .so on a device or emulator and checks a round trip through it. */
@RunWith(AndroidJUnit4::class)
class NativeEngineInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun nativeLibraryLoadsAndResizesAPhoto() = runBlocking {
        NativeEngine.init(context)
        val client = NativeEngine.clientOrNull()
        assertNotNull("the native library must load on every packaged ABI", client)

        val input = File(context.cacheDir, "engine_test_in.png")
        val output = File(context.cacheDir, "engine_test_out.jpg")
        input.outputStream().use { Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        client!!.resizeToJpeg(input, output, maxSide = 200, quality = 80)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(output.path, bounds)
        assertEquals(200, bounds.outWidth)
        assertEquals(150, bounds.outHeight)
        input.delete()
        output.delete()
        Unit
    }
}
