package dev.anton.finance.ui.category

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What the icon grid needs to show a category. */
data class CategoryChoice(
    val id: Long,
    val name: String,
    val icon: String?,
    val color: Long?,
    val parentId: Long? = null,
)

fun dev.anton.finance.data.db.CategoryWithUsage.toChoice() = CategoryChoice(id, name, icon, color, parentId)

fun categoryColor(color: Long?, fallback: Color): Color = color?.let { Color(it.toInt()) } ?: fallback

/** Round emoji badge tinted with the category colour. */
@Composable
fun CategoryIcon(icon: String?, color: Long?, size: Dp = 40.dp, selected: Boolean = false) {
    val tint = categoryColor(color, MaterialTheme.colorScheme.outline)
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.28f))
            .then(if (selected) Modifier.border(2.dp, tint, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(icon ?: "•", fontSize = (size.value * 0.5f).sp)
    }
}

/**
 * Category quick pick: icons with a label below, in the given order (most used first).
 * When they don't fit on one page, the rest is a swipe away.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CategoryGrid(
    categories: List<CategoryChoice>,
    selectedId: Long?,
    onSelect: (CategoryChoice) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 4,
    rows: Int = 2,
) {
    val perPage = columns * rows
    val pages = categories.chunked(perPage).ifEmpty { listOf(emptyList()) }
    val pagerState = rememberPagerState { pages.size }
    Column(modifier) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pages[page].chunked(columns).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth()) {
                        rowItems.forEach { c ->
                            CategoryCell(c, c.id == selectedId, Modifier.weight(1f)) { onSelect(c) }
                        }
                        repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (pages.size > 1) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                repeat(pages.size) { i ->
                    Box(
                        Modifier
                            .padding(horizontal = 3.dp)
                            .size(if (i == pagerState.currentPage) 8.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (i == pagerState.currentPage) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline,
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryCell(c: CategoryChoice, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CategoryIcon(c.icon, c.color, size = 48.dp, selected = selected)
        Spacer(Modifier.height(4.dp))
        Text(
            c.name,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(80.dp),
        )
    }
}

/**
 * Two-level category pick: top-level categories (most used first); a category with subcategories
 * opens them, with the category itself as the first choice ("All …").
 */
@Composable
fun CategoryPicker(
    categories: List<CategoryChoice>,
    selectedId: Long?,
    onSelect: (CategoryChoice) -> Unit,
    modifier: Modifier = Modifier,
    rows: Int = 2,
) {
    val byId = categories.associateBy { it.id }
    val selectedParent = selectedId?.let { byId[it]?.parentId }
    var openParent by rememberSaveable { mutableStateOf<Long?>(null) }
    val parent = openParent?.let { byId[it] }
    Column(modifier) {
        if (parent == null) {
            val topLevel = categories.filter { it.parentId == null }
            CategoryGrid(
                categories = topLevel,
                selectedId = selectedParent ?: selectedId,
                onSelect = { c ->
                    if (categories.any { it.parentId == c.id }) openParent = c.id else onSelect(c)
                },
                rows = rows,
            )
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { openParent = null }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("‹", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(end = 8.dp))
                CategoryIcon(parent.icon, parent.color, size = 28.dp)
                Text(parent.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 8.dp))
            }
            val all = parent.copy(name = androidx.compose.ui.res.stringResource(dev.anton.finance.R.string.all_of, parent.name))
            CategoryGrid(
                categories = listOf(all) + categories.filter { it.parentId == parent.id },
                selectedId = selectedId,
                onSelect = { c -> onSelect(if (c.id == parent.id) parent else c) },
                rows = rows,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** Emoji available as category icons. */
val CategoryEmoji: List<String> = listOf(
    // food & drink
    "🛒", "🍎", "🥦", "🥖", "🥩", "🐟", "🧀", "🥛", "🍫", "🍝", "🥫", "🧂", "🧊", "💪", "🍽️", "☕",
    "🍕", "🍔", "🍣", "🍺", "🍷", "🍸", "🥤", "🛵",
    // home & household
    "🏠", "🔑", "🛋️", "🧴", "🧹", "🧺", "🧻", "🔧", "🔨", "🪴", "💡", "⚡", "🔥", "💧", "📦",
    // transport & travel
    "🚌", "🚇", "🚕", "🚗", "⛽", "🅿️", "🚲", "🛴", "✈️", "🏨", "🧳", "🗺️",
    // health & body
    "💊", "🩺", "🦷", "👓", "💇", "💅", "💄", "🧼", "🏋️", "🧘", "⚽", "🏊", "🎾", "💋",
    // shopping
    "👕", "👟", "👜", "💍", "🎁", "💻", "📱", "🎧", "📷", "🎮", "📚", "✏️",
    // fun & life
    "🎬", "🎵", "🎭", "🎟️", "🎉", "🐾", "👶", "🎓", "💼", "🌍", "❤️", "⭐",
    // money & services
    "🧾", "💳", "🏦", "💰", "📈", "🛜", "📺", "📡", "🌐", "📮", "⚖️", "🛡️", "❓",
)

/** Colours available for categories (ARGB). */
val CategoryColors: List<Long> = listOf(
    0xFF66BB6A, 0xFF26A69A, 0xFF26C6DA, 0xFF29B6F6, 0xFF42A5F5, 0xFF5C6BC0, 0xFF7E57C2, 0xFFAB47BC,
    0xFFEC407A, 0xFFEF5350, 0xFFFF7043, 0xFFFFA726, 0xFFD4E157, 0xFF8D6E63, 0xFF78909C, 0xFF9E9E9E,
)
