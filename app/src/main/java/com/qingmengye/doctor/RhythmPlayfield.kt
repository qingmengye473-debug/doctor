package com.qingmengye.doctor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Lightweight ECG-inspired fixed-row playfield.
 * This is a custom visual implementation; judgement remains on the audio clock.
 */
@Composable
fun RhythmPlayfield(
    beats: List<ChartBeat>,
    playheadMs: Long,
    modifier: Modifier = Modifier
) {
    val rows = remember(beats) { beats.map { it.row }.distinct().sorted().take(4) }
    val beatsByRow = remember(beats, rows) { rows.associateWith { row -> beats.filter { it.row == row } } }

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
            val left = size.width * 0.10f
            val right = size.width * 0.88f
            val width = right - left

            drawRoundRect(
                color = Color(0xFF1B2831),
                topLeft = Offset(8.dp.toPx(), top + 5.dp.toPx()),
                size = Size(size.width - 16.dp.toPx(), rowHeight - 10.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx())
            )

            val rowBeats = beatsByRow[row].orEmpty()
            val active = rowBeats.minByOrNull { abs(it.timeMs - playheadMs) }
            val pulses = active?.pulseTimesMs.orEmpty().take(7)
            val firstPulse = pulses.firstOrNull() ?: 0L
            val lastPulse = pulses.lastOrNull() ?: firstPulse
            val duration = (lastPulse - firstPulse).coerceAtLeast(1L)
            val activePulse = pulses.indices.minByOrNull { abs(pulses[it] - playheadMs) } ?: 0
            val activeX = if (pulses.isNotEmpty()) {
                left + width * ((pulses[activePulse] - firstPulse).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            } else left

            // ECG baseline and pulse spikes use authored pulse times, not evenly spaced guesses.
            drawLine(
                color = Color(0xFF526A75),
                start = Offset(left, centerY),
                end = Offset(right, centerY),
                strokeWidth = 1.5.dp.toPx()
            )
            if (pulses.isNotEmpty()) {
                val wave = Path()
                wave.moveTo(left, centerY)
                pulses.forEachIndexed { pulseIndex, pulseTime ->
                    val x = left + width * ((pulseTime - firstPulse).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                    val spikeHeight = if (pulseIndex == 6) 20.dp.toPx() else 13.dp.toPx()
                    wave.lineTo(x - 5.dp.toPx(), centerY)
                    wave.lineTo(x - 1.dp.toPx(), centerY - spikeHeight * 0.35f)
                    wave.lineTo(x + 1.dp.toPx(), centerY + spikeHeight)
                    wave.lineTo(x + 4.dp.toPx(), centerY - spikeHeight * 0.55f)
                    wave.lineTo(x + 7.dp.toPx(), centerY)
                }
                wave.lineTo(right, centerY)
                drawPath(
                    path = wave,
                    color = Color(0xFF72DCCB),
                    style = Stroke(width = 2.dp.toPx())
                )

                pulses.forEachIndexed { pulseIndex, pulseTime ->
                    val x = left + width * ((pulseTime - firstPulse).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                    val isCurrent = pulseIndex == activePulse
                    val isTarget = pulseIndex == pulses.lastIndex
                    val color = if (isTarget) Color(0xFFFFD166) else Color(0xFF83A2AD)
                    if (isCurrent) {
                        drawCircle(color.copy(alpha = 0.22f), 12.dp.toPx(), Offset(x, centerY))
                        drawCircle(Color(0xFFB7FFF2), 4.dp.toPx(), Offset(x, centerY))
                    } else {
                        drawCircle(color, if (isTarget) 4.dp.toPx() else 2.5.dp.toPx(), Offset(x, centerY))
                    }
                }
                drawLine(
                    color = Color(0xFFB7FFF2).copy(alpha = 0.8f),
                    start = Offset(activeX, centerY - 25.dp.toPx()),
                    end = Offset(activeX, centerY + 25.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }

            // Small monitor heart; kept deliberately simple for mobile rendering cost.
            val heartX = size.width * 0.93f
            drawCircle(Color(0xFFEF6B78), 5.dp.toPx(), Offset(heartX - 3.dp.toPx(), centerY - 2.dp.toPx()))
            drawCircle(Color(0xFFEF6B78), 5.dp.toPx(), Offset(heartX + 3.dp.toPx(), centerY - 2.dp.toPx()))
            val heart = Path().apply {
                moveTo(heartX - 8.dp.toPx(), centerY)
                lineTo(heartX, centerY + 8.dp.toPx())
                lineTo(heartX + 8.dp.toPx(), centerY)
                close()
            }
            drawPath(heart, Color(0xFFEF6B78))
        }
    }
}
