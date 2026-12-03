package dev.heyari.ari.devices

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrDecodeTest {

    /** [text] drawn as a QR code in a greyscale frame, rows [stride] apart. */
    private fun frame(text: String, size: Int, stride: Int): ByteArray {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val pixels = ByteArray(stride * size) { 0xFF.toByte() }
        for (y in 0 until size) for (x in 0 until size) {
            if (matrix[x, y]) pixels[y * stride + x] = 0
        }
        return pixels
    }

    @Test
    fun `a pairing code in a camera frame reads back`() {
        val code = "ari-pair:1:eyJrIjoiN3d3N3c3dyIsIm4iOiJLZWl0aCdzIGxhcHRvcCJ9"
        // A camera's rows are often padded past the picture's width.
        assertEquals(code, decodeQr(frame(code, 400, 448), 448, 400, 400))
    }

    @Test
    fun `a frame with no code reads as nothing`() {
        assertNull(decodeQr(ByteArray(400 * 400) { 0x80.toByte() }, 400, 400, 400))
    }
}
