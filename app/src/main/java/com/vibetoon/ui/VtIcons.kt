package com.vibetoon.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.vibetoon.domain.ui.VectorGlyphs

/** 0.3.3: свои векторные значки (не эмодзи): геометрия - [VectorGlyphs]. */
object VtIcons {
    /** «Калька» (Onion Skin): три листа стопкой - не путается с «Слоями». */
    val OnionSkin: ImageVector by lazy {
        ImageVector.Builder("OnionSkin", 24.dp, 24.dp, VectorGlyphs.VIEWPORT, VectorGlyphs.VIEWPORT).apply {
            for (line in VectorGlyphs.onionSkin) {
                path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                    moveTo(line[0], line[1])
                    var i = 2
                    while (i + 1 < line.size) { lineTo(line[i], line[i + 1]); i += 2 }
                }
            }
        }.build()
    }

    private fun lines(name: String, glyph: List<FloatArray>): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, VectorGlyphs.VIEWPORT, VectorGlyphs.VIEWPORT).apply {
            for (line in glyph) {
                path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                    moveTo(line[0], line[1])
                    var i = 2
                    while (i + 1 < line.size) { lineTo(line[i], line[i + 1]); i += 2 }
                }
            }
        }.build()

    /** 0.4.0: «Стабилизатор» - дрожащий штрих становится плавным. */
    val Stabilizer: ImageVector by lazy { lines("Stabilizer", VectorGlyphs.stabilizer) }
    /** 0.4.0: «Линейка и симметрия». */
    val RulerSymmetry: ImageVector by lazy { lines("RulerSymmetry", VectorGlyphs.rulerSymmetry) }
    /** 0.4.0: «Меню инструментов» рисования поверх холста. */
    val ToolsMenu: ImageVector by lazy { lines("ToolsMenu", VectorGlyphs.toolsMenu) }

    // ---- 0.8.1: значки панели инструментов (сетка 24×24, толщина 1.6 - читается на телефоне 20 dp и на планшете) ----

    /**
     * Ластик: наклонный прямоугольник со скруглёнными углами. Длинная часть залита, короткий «стёртый» конец (касается
     * бумаги) - только контур.
     */
    val Eraser: ImageVector by lazy {
        ImageVector.Builder(name = "VtEraser", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            group(name = "tilt", rotate = -40f, pivotX = 12f, pivotY = 12f) {
                // длинная часть (корпус) - заливка
                path(fill = SolidColor(Color.White), stroke = SolidColor(Color.White), strokeLineWidth = 1.6f, strokeLineJoin = StrokeJoin.Round) {
                    moveTo(9.5f, 7.5f)
                    lineTo(19f, 7.5f)
                    quadTo(21.5f, 7.5f, 21.5f, 10f)
                    lineTo(21.5f, 14f)
                    quadTo(21.5f, 16.5f, 19f, 16.5f)
                    lineTo(9.5f, 16.5f)
                    close()
                }
                // короткий стёртый конец - только контур
                path(fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 1.6f, strokeLineJoin = StrokeJoin.Round, strokeLineCap = StrokeCap.Round) {
                    moveTo(9.5f, 7.5f)
                    lineTo(5f, 7.5f)
                    quadTo(2.5f, 7.5f, 2.5f, 10f)
                    lineTo(2.5f, 14f)
                    quadTo(2.5f, 16.5f, 5f, 16.5f)
                    lineTo(9.5f, 16.5f)
                }
            }
        }.build()
    }

    /** Кисти деформации: круг кисти и четыре стрелки к центру (сжатие). */
    val Deform: ImageVector by lazy {
        ImageVector.Builder(name = "VtDeform", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            path(fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 1.6f) {
                moveTo(3f, 12f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = 21f, y1 = 12f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = 3f, y1 = 12f)
                close()
            }
            path(fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                // сверху и снизу
                moveTo(12f, 5.5f); lineTo(12f, 10f); moveTo(10.3f, 8.3f); lineTo(12f, 10f); lineTo(13.7f, 8.3f)
                moveTo(12f, 18.5f); lineTo(12f, 14f); moveTo(10.3f, 15.7f); lineTo(12f, 14f); lineTo(13.7f, 15.7f)
                // слева и справа
                moveTo(5.5f, 12f); lineTo(10f, 12f); moveTo(8.3f, 10.3f); lineTo(10f, 12f); lineTo(8.3f, 13.7f)
                moveTo(18.5f, 12f); lineTo(14f, 12f); moveTo(15.7f, 10.3f); lineTo(14f, 12f); lineTo(15.7f, 13.7f)
            }
        }.build()
    }
}
