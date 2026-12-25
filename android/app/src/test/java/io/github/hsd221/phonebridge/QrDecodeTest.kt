package io.github.hsd221.phonebridge

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrDecodeTest {
    private val text = "{\"type\":\"phone-bridge-pair\",\"version\":1,\"url\":\"https://bridge.example.com:8790\",\"code\":\"0123456789ABCDEF\",\"expiresAt\":1798200000000}"
    private fun frame(dark: Int, light: Int): PlanarYUVLuminanceSource {
        val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 640, 640, mapOf(EncodeHintType.MARGIN to 4))
        val data = ByteArray(1280 * 960) { light.toByte() }
        for (y in 0 until 640) for (x in 0 until 640) if (bits[x, y]) data[(y + 160) * 1280 + x + 320] = dark.toByte()
        return PlanarYUVLuminanceSource(data, 1280, 960, 0, 0, 1280, 960, false)
    }
    @Test fun readsDarkOnLight() = assertEquals(text, QrScannerActivity.decodeFrame(QRCodeReader(), frame(20, 210)))
    @Test fun readsLightOnDark() = assertEquals(text, QrScannerActivity.decodeFrame(QRCodeReader(), frame(210, 20)))
    @Test fun blankFrameIsNotACode() = assertNull(QrScannerActivity.decodeFrame(QRCodeReader(), frame(120, 120)))
}
