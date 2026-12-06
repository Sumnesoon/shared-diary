package com.ShareDiary.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 连续曲率圆角（squircle）：用超椭圆曲线代替四分之一圆，
 * 视觉上比 `RoundedCornerShape` 更接近 iOS 的连续圆角。
 *
 * 999.dp 等超大半径自动退化为正圆 / 胶囊，避免头像变成方形。
 */
fun SquircleShape(radius: Dp): Shape = ContinuousCornerShape(radius)

private data class ContinuousCornerShape(val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val minSide = min(size.width, size.height)
        if (minSide <= 0f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))

        val r = min(radius.value * density.density, minSide / 2f)
        if (r <= 0.5f) {
            return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
        }
        // 胶囊 / 圆形按钮：保持真正的圆，不用超椭圆拉方。
        if (r >= minSide / 2f) {
            return RoundedCornerShape(percent = 50).createOutline(size, layoutDirection, density)
        }

        val path = Path()
        val right = size.width - r
        val bottom = size.height - r
        val n = 4.0
        val exponent = 2.0 / n
        val steps = 16

        path.moveTo(r, 0f)
        path.lineTo(right, 0f)
        // 右上
        for (i in 1..steps) {
            val t = (PI / 2.0) * i / steps
            path.lineTo(
                size.width - r + r * sin(t).pow(exponent).toFloat(),
                r - r * cos(t).pow(exponent).toFloat()
            )
        }
        path.lineTo(size.width, bottom)
        // 右下
        for (i in 1..steps) {
            val t = (PI / 2.0) * i / steps
            path.lineTo(
                size.width - r + r * cos(t).pow(exponent).toFloat(),
                size.height - r + r * sin(t).pow(exponent).toFloat()
            )
        }
        path.lineTo(r, size.height)
        // 左下
        for (i in 1..steps) {
            val t = (PI / 2.0) * i / steps
            path.lineTo(
                r - r * sin(t).pow(exponent).toFloat(),
                size.height - r + r * cos(t).pow(exponent).toFloat()
            )
        }
        path.lineTo(0f, r)
        // 左上
        for (i in 1..steps) {
            val t = (PI / 2.0) * i / steps
            path.lineTo(
                r - r * cos(t).pow(exponent).toFloat(),
                r - r * sin(t).pow(exponent).toFloat()
            )
        }
        path.close()
        return Outline.Generic(path)
    }
}
