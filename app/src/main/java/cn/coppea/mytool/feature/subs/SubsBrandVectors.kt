package cn.coppea.mytool.feature.subs

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Monochrome 24×24 vector marks for recurring brand subscriptions.
 * Designed to be tinted via [androidx.compose.ui.graphics.ColorFilter.tint]
 * inside squircle icon tiles alongside Mochi Lucide icons.
 */
internal object SubsBrandVectors {
    val KEYS: Set<String> = linkedSetOf(
        "xunlei",
        "tencentcloud",
        "taobao",
        "jd",
        "youku",
        "youtube",
        "netease",
        "baidu",
        "onepassword",
        "wps",
    )

    private val BLACK = SolidColor(Color.Black)

    val xunlei: ImageVector by lazy {
        brandVector("xunlei") {
            path(fill = BLACK) {
                moveTo(13.6f, 2.5f)
                lineTo(4.8f, 13.0f)
                lineTo(11.0f, 13.0f)
                lineTo(9.4f, 21.5f)
                lineTo(19.2f, 10.6f)
                lineTo(12.8f, 10.6f)
                close()
            }
        }
    }

    val tencentcloud: ImageVector by lazy {
        brandVector("tencentcloud") {
            path(
                stroke = BLACK,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(7.0f, 18.0f)
                lineTo(17.4f, 18.0f)
                curveTo(19.3f, 18.0f, 20.8f, 16.5f, 20.8f, 14.6f)
                curveTo(20.8f, 12.8f, 19.5f, 11.4f, 17.8f, 11.2f)
                curveTo(17.3f, 8.5f, 14.9f, 6.4f, 12.0f, 6.4f)
                curveTo(9.5f, 6.4f, 7.4f, 7.9f, 6.5f, 10.1f)
                curveTo(4.6f, 10.4f, 3.2f, 12.0f, 3.2f, 14.0f)
                curveTo(3.2f, 16.2f, 4.9f, 18.0f, 7.0f, 18.0f)
                close()
            }
            path(
                stroke = BLACK,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(8.6f, 14.4f)
                quadTo(12.0f, 12.2f, 15.4f, 14.4f)
            }
        }
    }

    val taobao: ImageVector by lazy {
        brandVector("taobao") {
            path(
                stroke = BLACK,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6.7f, 8.2f)
                lineTo(17.3f, 8.2f)
                curveTo(18.5f, 8.2f, 19.5f, 9.2f, 19.5f, 10.4f)
                lineTo(19.5f, 17.3f)
                curveTo(19.5f, 18.5f, 18.5f, 19.5f, 17.3f, 19.5f)
                lineTo(6.7f, 19.5f)
                curveTo(5.5f, 19.5f, 4.5f, 18.5f, 4.5f, 17.3f)
                lineTo(4.5f, 10.4f)
                curveTo(4.5f, 9.2f, 5.5f, 8.2f, 6.7f, 8.2f)
                close()
            }
            path(
                stroke = BLACK,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(8.5f, 8.2f)
                curveTo(8.5f, 4.4f, 15.5f, 4.4f, 15.5f, 8.2f)
            }
            path(
                stroke = BLACK,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(8.5f, 12.6f)
                quadTo(12.0f, 16.0f, 15.5f, 12.6f)
            }
        }
    }

    val jd: ImageVector by lazy {
        brandVector("jd") {
            path(
                stroke = BLACK,
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // J
                moveTo(9.5f, 6.5f)
                lineTo(9.5f, 14.5f)
                curveTo(9.5f, 17.2f, 7.8f, 18.0f, 6.2f, 18.0f)
                curveTo(4.7f, 18.0f, 3.6f, 17.0f, 3.5f, 15.5f)
            }
            path(
                stroke = BLACK,
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // D
                moveTo(13.2f, 6.5f)
                lineTo(13.2f, 17.8f)
                lineTo(15.6f, 17.8f)
                curveTo(19.0f, 17.8f, 20.6f, 15.4f, 20.6f, 12.15f)
                curveTo(20.6f, 8.9f, 19.0f, 6.5f, 15.6f, 6.5f)
                close()
            }
        }
    }

    val youku: ImageVector by lazy {
        brandVector("youku") {
            path(
                stroke = BLACK,
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                addOval(12.0f, 12.0f, 8.6f, 8.6f)
            }
            path(
                stroke = BLACK,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(10.0f, 8.8f)
                lineTo(15.8f, 12.0f)
                lineTo(10.0f, 15.2f)
                close()
            }
        }
    }

    val youtube: ImageVector by lazy {
        brandVector("youtube") {
            path(
                fill = BLACK,
                pathFillType = PathFillType.EvenOdd,
            ) {
                moveTo(21.1f, 7.8f)
                curveTo(20.88f, 6.8f, 20.1f, 6.0f, 19.1f, 5.75f)
                curveTo(17.3f, 5.3f, 12.0f, 5.3f, 12.0f, 5.3f)
                curveTo(12.0f, 5.3f, 6.7f, 5.3f, 4.9f, 5.75f)
                curveTo(3.9f, 6.0f, 3.12f, 6.8f, 2.9f, 7.8f)
                curveTo(2.5f, 9.6f, 2.5f, 12.0f, 2.5f, 12.0f)
                curveTo(2.5f, 12.0f, 2.5f, 14.4f, 2.9f, 16.2f)
                curveTo(3.12f, 17.2f, 3.9f, 18.0f, 4.9f, 18.25f)
                curveTo(6.7f, 18.7f, 12.0f, 18.7f, 12.0f, 18.7f)
                curveTo(12.0f, 18.7f, 17.3f, 18.7f, 19.1f, 18.25f)
                curveTo(20.1f, 18.0f, 20.88f, 17.2f, 21.1f, 16.2f)
                curveTo(21.5f, 14.4f, 21.5f, 12.0f, 21.5f, 12.0f)
                curveTo(21.5f, 12.0f, 21.5f, 9.6f, 21.1f, 7.8f)
                close()
                // Center play cutout
                moveTo(10.0f, 14.9f)
                lineTo(15.2f, 12.0f)
                lineTo(10.0f, 9.1f)
                close()
            }
        }
    }

    val netease: ImageVector by lazy {
        brandVector("netease") {
            path(
                stroke = BLACK,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(16.2f, 5.2f)
                curveTo(14.8f, 3.6f, 12.6f, 3.2f, 12.8f, 6.2f)
                lineTo(13.8f, 12.6f)
                curveTo(14.2f, 14.8f, 12.9f, 16.2f, 11.2f, 15.8f)
                curveTo(9.4f, 15.4f, 8.8f, 13.2f, 10.1f, 11.6f)
                curveTo(11.7f, 9.6f, 15.2f, 9.8f, 17.6f, 12.6f)
                curveTo(19.6f, 15.0f, 17.5f, 20.4f, 11.5f, 20.2f)
                curveTo(6.9f, 20.0f, 4.4f, 16.8f, 5.0f, 13.8f)
                curveTo(5.5f, 11.2f, 7.2f, 9.0f, 9.2f, 7.6f)
            }
        }
    }

    val baidu: ImageVector by lazy {
        brandVector("baidu") {
            path(fill = BLACK) {
                addOval(5.2f, 11.0f, 1.65f, 2.2f)
                addOval(9.2f, 6.9f, 1.7f, 2.3f)
                addOval(14.8f, 6.9f, 1.7f, 2.3f)
                addOval(18.8f, 11.0f, 1.65f, 2.2f)
                // Lower palm pad
                moveTo(12.0f, 11.4f)
                curveTo(14.6f, 11.4f, 17.4f, 14.0f, 17.4f, 16.8f)
                curveTo(17.4f, 18.6f, 15.8f, 19.4f, 14.2f, 19.4f)
                curveTo(13.2f, 19.4f, 12.6f, 18.9f, 12.0f, 18.9f)
                curveTo(11.4f, 18.9f, 10.8f, 19.4f, 9.8f, 19.4f)
                curveTo(8.2f, 19.4f, 6.6f, 18.6f, 6.6f, 16.8f)
                curveTo(6.6f, 14.0f, 9.4f, 11.4f, 12.0f, 11.4f)
                close()
            }
        }
    }

    val onepassword: ImageVector by lazy {
        brandVector("onepassword") {
            path(
                stroke = BLACK,
                strokeLineWidth = 2.3f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                addOval(12.0f, 12.0f, 8.6f, 8.6f)
            }
            path(fill = BLACK) {
                moveTo(12.0f, 7.6f)
                curveTo(12.77f, 7.6f, 13.4f, 8.23f, 13.4f, 9.0f)
                lineTo(13.4f, 10.85f)
                lineTo(12.8f, 11.35f)
                lineTo(12.8f, 12.65f)
                lineTo(13.4f, 13.15f)
                lineTo(13.4f, 15.0f)
                curveTo(13.4f, 15.77f, 12.77f, 16.4f, 12.0f, 16.4f)
                curveTo(11.23f, 16.4f, 10.6f, 15.77f, 10.6f, 15.0f)
                lineTo(10.6f, 13.15f)
                lineTo(11.2f, 12.65f)
                lineTo(11.2f, 11.35f)
                lineTo(10.6f, 10.85f)
                lineTo(10.6f, 9.0f)
                curveTo(10.6f, 8.23f, 11.23f, 7.6f, 12.0f, 7.6f)
                close()
            }
        }
    }

    val wps: ImageVector by lazy {
        brandVector("wps") {
            path(
                stroke = BLACK,
                strokeLineWidth = 2.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3.2f, 6.4f)
                lineTo(7.4f, 17.6f)
                lineTo(12.0f, 8.8f)
                lineTo(16.6f, 17.6f)
                lineTo(20.8f, 6.4f)
            }
        }
    }

    fun forKey(key: String): ImageVector? = when (key) {
        "xunlei" -> xunlei
        "tencentcloud" -> tencentcloud
        "taobao" -> taobao
        "jd" -> jd
        "youku" -> youku
        "youtube" -> youtube
        "netease" -> netease
        "baidu" -> baidu
        "onepassword" -> onepassword
        "wps" -> wps
        else -> null
    }

    private fun brandVector(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = "subs_brand_$name",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun PathBuilder.addOval(cx: Float, cy: Float, rx: Float, ry: Float) {
        val kx = rx * 0.5522848f
        val ky = ry * 0.5522848f
        moveTo(cx, cy - ry)
        curveTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy)
        curveTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry)
        curveTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy)
        curveTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry)
        close()
    }
}
