package com.qingmengye.doctor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * A lightweight, fixed-row Rhythm Doctor-inspired playfield.
 * It visualizes pulse progression; judgement is deliberately handled elsewhere.
 */
@androidx.compose.runtime.Composable
fun RhythmPlayfield(
    beats: List<ChartBeat>,
    playheadMs: Long,
    modifier: Modifier = Modifier
) {
    val rows = beats.map { it.row }.distinct().sorted().take(4)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height((rows.size.coerceAtLeast(1) * 88).dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF111820))
    ) {
        val rowCount = rows.size.coerceAtLeast(1)
        val rowHeight = size.height / rowCount
        rows.forEachIndexed { index, row ->
            val top = index * rowHeight
            val centerY = top + rowHeight * 0.52f
            drawRoundRect(
                color = Color(0xFF1B2831),
                topLeft = Offset(10.dp.toPx(), top + 5.dp.toPx()),
                size = Size(size.width - 20.dp.toPx(), rowHeight - 10.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx())
            )
            drawLine(
                color = Color(0xFF58717B),
                start = Offset(size.width * 0.12f, centerY),
                end = Offset(size.width * 0.88f, centerY),
                strokeWidth = 2.dp.toPx()
            )

            val rowBeats = beats.filter { it.row == row }
            val active = rowBeats.minByOrNull { abs(it.timeMs - playheadMs) }
            val pulseTimes = active?.pulseTimesMs.orEmpty()
            val activePulse = pulseTimes.indexOfLast { it <= playheadMs }.coerceIn(0, 6)
            val left = size.width * 0.16f
            val right = size.width * 0.84f
            val spacing = (right - left) / 6f

            for (pulse in 0..6) {
                val x = left + spacing * pulse
                val isCurrent = active != null && pulse == activePulse
                val isFinal = pulse == 6
                val radius = when {
                    isCurrent -> 9.dp.toPx()
                    isFinal -> 7.dp.toPx()
                    else -> 5.dp.toPx()
                }
                val color = when {
                    isCurrent -> Color(0xFF72E7D2)
                    isFinal -> Color(0xFFFFD166)
                    else -> Color(0xFF78909C)
                }
                drawCircle(color = color.copy(alpha = if (isCurrent) 1f else 0.72f), radius = radius, center = Offset(x, centerY))
                if (isCurrent) {
                    drawCircle(
                        color = color.copy(alpha = 0.35f),
                        radius = radius * 1.9f,
                        center = Offset(x, centerY),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }

            // A small heart-like monitor marker at the end of the row.
            val heartX = size.width * 0.92f
            drawCircle(Color(0xFFEF6B78), radius = 7.dp.toPx(), center = Offset(heartX - 3.dp.toPx(), centerY - 2.dp.toPx()))
            drawCircle(Color(0xFFEF6B78), radius = 7.dp.toPx(), center = Offset(heartX + 3.dp.toPx(), centerY - 2.dp.toPx()))
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(heartX - 9.dp.toPx(), centerY)
                lineTo(heartX, centerY + 10.dp.toPx())
                lineTo(heartX + 9.dp.toPx(), centerY)
                close()
            }
            drawPath(path, Color(0xFFEF6B78))
        }
    }
}
