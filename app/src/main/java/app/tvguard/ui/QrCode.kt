package app.tvguard.ui

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/** A square picture of [text] in black on white, with the white border that scanners need. */
fun qrCodeOf(text: String, sizeInPixels: Int): Bitmap {
    val squares = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizeInPixels, sizeInPixels)
    val pixels = IntArray(sizeInPixels * sizeInPixels) {
        if (squares[it % sizeInPixels, it / sizeInPixels]) Color.BLACK else Color.WHITE
    }
    return Bitmap.createBitmap(pixels, sizeInPixels, sizeInPixels, Bitmap.Config.ARGB_8888)
}
