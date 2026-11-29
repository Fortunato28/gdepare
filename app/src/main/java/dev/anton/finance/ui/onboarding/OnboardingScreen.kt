package dev.anton.finance.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anton.finance.R
import dev.anton.finance.ui.AppIcon
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/** One tip: a picture (emoji on a coloured disc, or the app icon), a title, one or two lines. */
private data class Tip(val emoji: String?, val color: Long, val title: Int, val text: Int)

private val TIPS = listOf(
    Tip(null, 0xFFFF8A6B, R.string.intro_welcome_title, R.string.intro_welcome_text),
    Tip("📷", 0xFF4DB6AC, R.string.intro_scan_title, R.string.intro_scan_text),
    Tip("✍️", 0xFF7986CB, R.string.intro_manual_title, R.string.intro_manual_text),
    Tip("🏷️", 0xFF81C784, R.string.intro_categories_title, R.string.intro_categories_text),
    Tip("👁️", 0xFFFFB74D, R.string.intro_privacy_title, R.string.intro_privacy_text),
)

/**
 * First-run introduction: five short swipeable tips, skippable at any time.
 * Shown once (AppSettings.introShown); Settings → About → "Show the tips again" brings it back.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val pager = rememberPagerState { TIPS.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == TIPS.lastIndex
    BackHandler(enabled = pager.currentPage > 0) { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }
    val accent by animateColorAsState(Color(TIPS[pager.currentPage].color), label = "accent")

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(accent.copy(alpha = 0.22f), MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background)),
        ),
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDone, modifier = Modifier.graphicsLayer { alpha = if (last) 0f else 1f }, enabled = !last) {
                    Text(stringResource(R.string.intro_skip))
                }
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page ->
                // Slight fade and shrink of the neighbours while swiping.
                val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                TipPage(
                    TIPS[page],
                    Modifier.graphicsLayer {
                        alpha = 1f - offset * 0.6f
                        val s = 1f - offset * 0.08f
                        scaleX = s; scaleY = s
                    },
                )
            }
            Dots(count = TIPS.size, current = pager.currentPage, color = accent)
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp).height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(
                    stringResource(if (last) R.string.intro_start else R.string.intro_next),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TipPage(tip: Tip, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (tip.emoji == null) {
            AppIcon(168.dp)
        } else {
            val c = Color(tip.color)
            Box(
                Modifier.size(168.dp).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(c.copy(alpha = 0.55f), c.copy(alpha = 0.18f)))),
                contentAlignment = Alignment.Center,
            ) {
                Text(tip.emoji, fontSize = 76.sp)
            }
        }
        Spacer(Modifier.height(36.dp))
        Text(
            stringResource(tip.title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(tip.text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 340.dp),
        )
    }
}

@Composable
private fun Dots(count: Int, current: Int, color: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        repeat(count) { i ->
            val width by animateDpAsState(if (i == current) 22.dp else 8.dp, label = "dot")
            Surface(
                color = if (i == current) color else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape,
                modifier = Modifier.padding(horizontal = 4.dp).height(8.dp).width(width),
            ) {}
        }
    }
}
