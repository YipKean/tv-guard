package app.tvguard.ui

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.Window
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** A simulated 1080p TV. */
const val TV = "w960dp-h540dp-land-television-xhdpi"

/** Runs everything that is waiting for the main thread. */
fun settle() = shadowOf(Looper.getMainLooper()).idle()

/**
 * For the state of the app. The screen is updated once, after it. Updating it while waiting would let a test read the
 * screen in the moment between the last change of the state and its arrival there.
 */
fun awaitTrue(condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + 5_000
    while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(5)
    assertTrue("timed out", condition())
    settle()
}

/** For what a screen or dialog shows. */
fun awaitOnScreen(condition: () -> Boolean) = awaitTrue {
    settle()
    condition()
}

fun latestDialog(): AlertDialog = ShadowDialog.getLatestDialog() as AlertDialog

/** Pictures go to app/build/screenshots. */
fun saveWindow(name: String, window: Window) {
    settle()
    val content = window.decorView
    val picture = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
    content.draw(Canvas(picture))
    val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
    file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
