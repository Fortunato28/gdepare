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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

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
    /** Shows a "+" tile: a new top-level category, or a new subcategory inside an open category. */
    onCreate: ((name: String, parentId: Long?, icon: String?, color: Long?) -> Unit)? = null,
    /**
     * Opening a category also picks it (its subcategories are an optional refinement). Off where
     * a pick closes the picker (bottom sheets): there "All …" picks the category itself.
     */
    selectOnOpen: Boolean = true,
    /** Shows "✨ Auto" first: GdePare picks the category by the name. [autoSelected] highlights it. */
    onAuto: (() -> Unit)? = null,
    autoSelected: Boolean = false,
) {
    val byId = categories.associateBy { it.id }
    val selectedParent = selectedId?.let { byId[it]?.parentId }
    var openParent by rememberSaveable { mutableStateOf<Long?>(null) }
    val parent = openParent?.let { byId[it] }
    // null = closed; otherwise the parent of the category being created (0 = top level).
    var creatingIn by rememberSaveable { mutableStateOf<Long?>(null) }
    val newTile = CategoryChoice(
        NEW_CATEGORY_ID,
        androidx.compose.ui.res.stringResource(if (parent == null) dev.anton.finance.R.string.new_category else dev.anton.finance.R.string.new_subcategory),
        "＋", null,
    )
    fun plus(list: List<CategoryChoice>) = if (onCreate != null) list + newTile else list
    val autoTile = CategoryChoice(AUTO_CATEGORY_ID, androidx.compose.ui.res.stringResource(dev.anton.finance.R.string.auto_tile), "✨", null)
    Column(modifier) {
        if (parent == null) {
            val topLevel = categories.filter { it.parentId == null }
            CategoryGrid(
                categories = plus(if (onAuto != null) listOf(autoTile) + topLevel else topLevel),
                selectedId = if (autoSelected) AUTO_CATEGORY_ID else selectedParent ?: selectedId,
                onSelect = { c ->
                    when {
                        c.id == AUTO_CATEGORY_ID -> onAuto?.invoke()
                        c.id == NEW_CATEGORY_ID -> creatingIn = 0L
                        // Every category opens when subcategories can be added ("All …" + "＋"), like one that has them.
                        onCreate != null || categories.any { it.parentId == c.id } -> {
                            openParent = c.id
                            if (selectOnOpen) onSelect(c)
                        }
                        else -> onSelect(c)
                    }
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
                categories = plus(listOf(all) + categories.filter { it.parentId == parent.id }),
                selectedId = selectedId,
                onSelect = { c ->
                    if (c.id == NEW_CATEGORY_ID) creatingIn = parent.id else onSelect(if (c.id == parent.id) parent else c)
                },
                rows = rows,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    creatingIn?.let { inId ->
        val p = byId[inId]
        NewCategoryDialog(
            parent = p,
            parents = categories.filter { it.parentId == null },
            onCreate = { name, parentId, icon, color ->
                creatingIn = null
                onCreate?.invoke(name, parentId, icon, color)
            },
            onDismiss = { creatingIn = null },
        )
    }
}

/**
 * For pickers that have no view model of their own (receipt items, Uncategorized, recurring):
 * creates the category in the database, then hands it to [onCreated] as if it was picked.
 */
@Composable
fun rememberCategoryCreator(onCreated: (CategoryChoice) -> Unit): (String, Long?, String?, Long?) -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val latest by androidx.compose.runtime.rememberUpdatedState(onCreated)
    return { name, parentId, icon, color ->
        scope.launch {
            val repo = (context.applicationContext as dev.anton.finance.FinanceApp).container.categoryRepository
            val id = repo.add(name, parentId, icon, color)
            latest(CategoryChoice(id, name.trim(), icon, color, parentId))
        }
    }
}

/** Id of the "+" tile in the picker (never a real category id). */
const val NEW_CATEGORY_ID = -1L

/** Id of the "✨ Auto" tile. */
const val AUTO_CATEGORY_ID = -2L

/**
 * Quick "new category" without leaving the screen: a name, an icon and a colour (the parent's by
 * default for a subcategory). Full editing stays in Settings → Categories.
 */
@Composable
fun NewCategoryDialog(
    parent: CategoryChoice?,
    /** Top-level categories: from the top level the new one can still be put inside any of them. */
    parents: List<CategoryChoice>,
    onCreate: (name: String, parentId: Long?, icon: String?, color: Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var inside by rememberSaveable { mutableStateOf(parent?.id) }
    var icon by rememberSaveable { mutableStateOf(parent?.icon ?: "⭐") }
    var color by rememberSaveable { mutableStateOf(parent?.color ?: CategoryColors.first()) }
    val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (parent == null) androidx.compose.ui.res.stringResource(dev.anton.finance.R.string.new_category)
                else androidx.compose.ui.res.stringResource(dev.anton.finance.R.string.new_subcategory_in, parent.name),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CategoryIcon(icon, color, size = 48.dp)
                    androidx.compose.material3.OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(androidx.compose.ui.res.stringResource(dev.anton.finance.R.string.name)) },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences,
                            imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onDone = { if (name.isNotBlank()) onCreate(name.trim(), inside, icon, color) },
                        ),
                        modifier = Modifier.padding(start = 12.dp).focusRequester(focus),
                    )
                }
                if (parent == null && parents.isNotEmpty()) {
                    // Where to put it: top level, or inside a category (makes it a subcategory).
                    Text(
                        androidx.compose.ui.res.stringResource(dev.anton.finance.R.string.parent_category),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            androidx.compose.material3.FilterChip(
                                selected = inside == null, onClick = { inside = null },
                                label = { Text(androidx.compose.ui.res.stringResource(dev.anton.finance.R.string.no_parent)) },
                            )
                        }
                        items(parents.size) { i ->
                            val c = parents[i]
                            androidx.compose.material3.FilterChip(
                                selected = inside == c.id, onClick = { inside = c.id },
                                label = { Text("${c.icon.orEmpty()} ${c.name}") },
                            )
                        }
                    }
                }
                // Icons in a scrollable grid (several rows), colours below in wrapping rows.
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(44.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 232.dp),
                ) {
                    items(CategoryEmoji.size) { i ->
                        val e = CategoryEmoji[i]
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (e == icon) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable { icon = e },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 22.sp) }
                    }
                }
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CategoryColors.forEach { c ->
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(Color(c.toInt()))
                                .then(if (c == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                .clickable { color = c },
                        )
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { onCreate(name.trim(), inside, icon, color) }, enabled = name.isNotBlank()) {
                Text(androidx.compose.ui.res.stringResource(dev.anton.finance.R.string.create))
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(androidx.compose.ui.res.stringResource(dev.anton.finance.R.string.cancel))
            }
        },
    )
}

/** Emoji available as category icons. */
val CategoryEmoji: List<String> = listOf(
    // food
    "🛒", "🍎", "🍌", "🍇", "🍓", "🍋", "🥑", "🥦", "🥕", "🌽", "🍄", "🥔", "🧅", "🧄", "🥖", "🥐", "🥯", "🧇",
    "🥩", "🍗", "🥓", "🌭", "🐟", "🦐", "🧀", "🥚", "🥛", "🧈", "🍫", "🍬", "🍪", "🍰", "🧁", "🍦", "🍯", "🥜",
    "🍝", "🍚", "🥫", "🧂", "🫒", "🌶️", "🧊", "💪",
    // eating out & drinks
    "🍽️", "🍕", "🍔", "🍟", "🌮", "🌯", "🥙", "🍜", "🍣", "🍱", "🥟", "🥗", "🍲", "🥪", "🛵",
    "☕", "🍵", "🧋", "🥤", "🧃", "🍺", "🍻", "🍷", "🥂", "🍸", "🍹", "🥃", "🍾",
    // home & household
    "🏠", "🏡", "🔑", "🛋️", "🛏️", "🚿", "🛁", "🧴", "🧹", "🧺", "🧻", "🧽", "🧯", "🔧", "🔨", "🪛", "🪚", "🧰",
    "🪴", "🌱", "💡", "🔌", "⚡", "🔥", "💧", "♻️", "📦", "🪑", "🖼️", "🕯️",
    // transport & travel
    "🚌", "🚇", "🚆", "🚊", "🚕", "🚗", "🏍️", "⛽", "🅿️", "🚲", "🛴", "🛞", "🚢", "✈️", "🏨", "🧳", "🗺️", "🏖️",
    "⛰️", "🏕️", "🎿", "🛂",
    // health & body
    "💊", "💉", "🩺", "🩹", "🦷", "👓", "🧠", "❤️‍🩹", "💇", "💅", "💄", "🧼", "🪒", "🧖", "💆",
    // sport
    "🏋️", "🧘", "🏃", "🚴", "🏊", "⚽", "🏀", "🎾", "🏸", "🥊", "⛳", "🧗",
    // shopping & things
    "👕", "👖", "👗", "🧥", "👟", "👠", "👜", "🎒", "🕶️", "💍", "⌚", "🎁", "🛍️",
    "💻", "🖥️", "📱", "🎧", "📷", "🎮", "🖨️", "📚", "📖", "✏️", "🖊️", "📎",
    // fun & life
    "🎬", "🎵", "🎸", "🎨", "🎭", "🎟️", "🎉", "🎂", "🎲", "🧩", "🎳", "🎤", "📺", "🍿",
    "🐾", "🐶", "🐱", "👶", "🧸", "🎓", "🏫", "💼", "🌍", "⭐", "💋", "❤️", "🙏", "⛪",
    // money & services
    "🧾", "💳", "🏦", "💰", "💵", "💶", "📈", "🪙", "🛜", "📡", "🌐", "📮", "⚖️", "🛡️", "🏛️", "🧾", "📝", "❓",
).distinct()

/** Colours available for categories (ARGB). */
val CategoryColors: List<Long> = listOf(
    0xFF66BB6A, 0xFF26A69A, 0xFF26C6DA, 0xFF29B6F6, 0xFF42A5F5, 0xFF5C6BC0, 0xFF7E57C2, 0xFFAB47BC,
    0xFFEC407A, 0xFFEF5350, 0xFFFF7043, 0xFFFFA726, 0xFFD4E157, 0xFF8D6E63, 0xFF78909C, 0xFF9E9E9E,
)
