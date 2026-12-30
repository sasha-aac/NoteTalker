package com.notetalker.app.ui.sync

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrDecodeTest {
    private val link = "notetalker://pair?relay=https%3A%2F%2Frelay.example&token=abc&key=def"

    private fun matrix(text: String): BitMatrix =
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 300, 300, mapOf(EncodeHintType.MARGIN to 4))

    /** Renders [m] as a camera-style luminance plane whose rows are padded to [stride] bytes. */
    private fun luma(m: BitMatrix, stride: Int, inverted: Boolean = false): ByteArray {
        val data = ByteArray(stride * m.height) { 0x80.toByte() }
        for (y in 0 until m.height) for (x in 0 until m.width) {
            val dark = m.get(x, y) != inverted
            data[y * stride + x] = if (dark) 0x10 else 0xF0.toByte()
        }
        return data
    }

    @Test
    fun decodesFrameWithRowPadding() {
        val m = matrix(link)
        assertEquals(link, decodeQrLuma(QRCodeReader(), luma(m, stride = 320), 320, m.width, m.height))
    }

    @Test
    fun decodesLightOnDarkCode() {
        val m = matrix(link)
        assertEquals(link, decodeQrLuma(QRCodeReader(), luma(m, stride = m.width, inverted = true), m.width, m.width, m.height))
    }

    @Test
    fun returnsNullWhenThereIsNoCode() {
        val blank = ByteArray(300 * 300) { 0xF0.toByte() }
        assertNull(decodeQrLuma(QRCodeReader(), blank, 300, 300, 300))
    }

    @Test
    fun returnsNullForTruncatedFrame() {
        assertNull(decodeQrLuma(QRCodeReader(), ByteArray(10), 300, 300, 300))
    }
}
