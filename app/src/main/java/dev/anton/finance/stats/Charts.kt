package dev.anton.finance.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.anton.finance.ui.privateAmount
import kotlin.math.max
import kotlin.math.min

/**
 * Single-series column chart (one hue): columns at most 24dp wide with a 4dp rounded top and a
 * square base on a hairline baseline. Tap a column to see its value above the chart.
 */
@Composable
fun ColumnChart(
    labels: List<String>,
    values: List<Long>,
    format: (Long) -> String,
    describe: (Int) -> String,
    modifier: Modifier = Modifier,
    labelEvery: Int = 1,
) {
    var selected by remember(values) { mutableStateOf<Int?>(null) }
    val bar = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val maxValue = max(values.maxOrNull() ?: 0L, 1L)
    Column(modifier) {
        // Value of the tapped column (or the maximum as a scale hint).
        val idx = selected
        Text(
            if (idx != null) "${describe(idx)} · ${format(values[idx])}" else "max ${format(values.maxOrNull() ?: 0)}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp).privateAmount(),
        )
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(140.dp)
                .pointerInput(values) {
                    detectTapGestures { pos ->
                        val slot = size.width / values.size.coerceAtLeast(1)
                        val i = (pos.x / slot).toInt().coerceIn(0, values.lastIndex)
                        selected = if (selected == i) null else i
                    }
                },
        ) {
            if (values.isEmpty()) return@Canvas
            val slot = size.width / values.size
            val w = min(24.dp.toPx(), slot * 0.7f)
            val r = min(4.dp.toPx(), w / 2)
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            values.forEachIndexed { i, v ->
                if (v <= 0) return@forEachIndexed
                val h = (v.toFloat() / maxValue) * (size.height - 2.dp.toPx())
                val left = i * slot + (slot - w) / 2
                val top = size.height - h
                val path = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left, top, left + w, size.height,
                            topLeftCornerRadius = CornerRadius(r), topRightCornerRadius = CornerRadius(r),
                            bottomLeftCornerRadius = CornerRadius.Zero, bottomRightCornerRadius = CornerRadius.Zero,
                        ),
                    )
                }
                drawPath(path, if (selected == null || selected == i) bar else dim)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            labels.forEachIndexed { i, l ->
                Text(
                    if (i % labelEvery == 0 || i == labels.lastIndex) l else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** A share of the total as a thin horizontal bar (one hue) under a name and an amount. */
@Composable
fun ShareBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(3.dp)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(6.dp)
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp)),
        )
    }
}
