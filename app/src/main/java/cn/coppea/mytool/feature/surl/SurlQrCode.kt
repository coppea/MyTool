package cn.coppea.mytool.feature.surl

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.ceil
import ui.feice.mochi.shape.MochiRoundedRectangle

class SurlQrMatrix(
    val size: Int,
    private val modules: BooleanArray,
) {
    operator fun get(x: Int, y: Int): Boolean = modules[y * size + x]
}

object SurlQrCode {
    fun encode(content: String): SurlQrMatrix? {
        val clean = content.trim()
        if (clean.isEmpty()) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 1,
            )
            val bitMatrix = QRCodeWriter().encode(clean, BarcodeFormat.QR_CODE, 0, 0, hints)
            val width = bitMatrix.width
            val height = bitMatrix.height
            if (width <= 0 || width != height) return@runCatching null
            val modules = BooleanArray(width * width)
            for (y in 0 until width) {
                val rowOffset = y * width
                for (x in 0 until width) {
                    modules[rowOffset + x] = bitMatrix.get(x, y)
                }
            }
            SurlQrMatrix(size = width, modules = modules)
        }.getOrNull()
    }
}

@Composable
fun SurlQrCodeView(
    content: String,
    modifier: Modifier = Modifier,
    size: Dp = 152.dp,
) {
    val matrix = remember(content) { SurlQrCode.encode(content) } ?: return
    val moduleColor = Color(0xFF111111)

    Box(
        modifier = modifier
            .clip(MochiRoundedRectangle(14.dp))
            .background(Color.White)
            .padding(10.dp),
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val cellPx = this.size.width / matrix.size.toFloat()
            val drawSize = Size(ceil(cellPx), ceil(cellPx))
            for (y in 0 until matrix.size) {
                for (x in 0 until matrix.size) {
                    if (matrix[x, y]) {
                        drawRect(
                            color = moduleColor,
                            topLeft = Offset(x * cellPx, y * cellPx),
                            size = drawSize,
                        )
                    }
                }
            }
        }
    }
}
