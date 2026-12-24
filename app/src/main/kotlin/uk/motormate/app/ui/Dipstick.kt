package uk.motormate.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import uk.motormate.app.domain.CarView
import kotlin.math.roundToInt

private const val LOWEST = -30
private const val HIGHEST = 130

/** Drag anywhere on it. 0 is the minimum mark and 100 the maximum; the oil can sit outside both. */
@Composable
fun Dipstick(level: Int?, onLevel: (Int) -> Unit) {
    val p = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.titleMedium.copy(color = p.ink)
    val change by rememberUpdatedState(onLevel)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(
            Modifier.width(170.dp).height(290.dp)
                .semantics {
                    contentDescription = "Dipstick"
                    stateDescription = level?.let(CarView::oilLevelText) ?: "Not set"
                    progressBarRangeInfo = ProgressBarRangeInfo((level ?: 50).toFloat(), LOWEST.toFloat()..HIGHEST.toFloat())
                    setProgress { change(it.roundToInt().coerceIn(LOWEST, HIGHEST)); true }
                }
                .pointerInput(Unit) {
                    fun at(y: Float) = (HIGHEST - (y / size.height) * (HIGHEST - LOWEST)).roundToInt().coerceIn(LOWEST, HIGHEST)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        change(at(down.position.y))
                        // Consuming the movement stops the page scrolling underneath.
                        drag(down.id) { it.consume(); change(at(it.position.y)) }
                    }
                },
        ) {
            fun y(percent: Int) = size.height * (HIGHEST - percent) / (HIGHEST - LOWEST)
            val blade = 26.dp.toPx()
            val left = 24.dp.toPx()
            val round = CornerRadius(blade / 2)
            drawRoundRect(p.raised, Offset(left, 0f), Size(blade, size.height), round)
            if (level != null) drawRoundRect(p.needle, Offset(left, y(level)), Size(blade, size.height - y(level)), round)
            listOf(100 to "MAX", 0 to "MIN").forEach { (percent, name) ->
                drawLine(p.ink, Offset(left - 8.dp.toPx(), y(percent)), Offset(left + blade + 8.dp.toPx(), y(percent)), 3.dp.toPx())
                val text = measurer.measure(name, label)
                drawText(text, topLeft = Offset(left + blade + 18.dp.toPx(), y(percent) - text.size.height / 2f))
            }
            val grip = y(level ?: 50)
            drawLine(p.ink, Offset(left - 14.dp.toPx(), grip), Offset(left + blade + 14.dp.toPx(), grip), 5.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(p.ink, 11.dp.toPx(), Offset(left + blade / 2, grip))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(level?.let(CarView::oilLevelText) ?: "Drag to where the oil sits", style = MaterialTheme.typography.titleLarge)
            Faded("Check on level ground with the engine off, after it has had a few minutes to drain down. Your handbook has the exact steps.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
