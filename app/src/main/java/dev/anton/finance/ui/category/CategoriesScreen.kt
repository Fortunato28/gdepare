package dev.anton.finance.ui.category

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.anton.finance.R
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.data.db.CategoryWithUsage
import dev.anton.finance.data.db.RuleWithCategory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CategoriesViewModel(private val repository: CategoryRepository) : ViewModel() {
    val categories: StateFlow<List<CategoryWithUsage>> = repository.observeAllForSettings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val rules: StateFlow<List<RuleWithCategory>> = repository.observeRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(id: Long?, name: String, parentId: Long?, icon: String?, color: Long?, archived: Boolean) =
        viewModelScope.launch {
            if (id == null) {
                repository.add(name, parentId, icon, color)
            } else {
                repository.update(id, name, parentId, icon, color, archived)
            }
        }

    suspend fun itemCount(id: Long): Int = repository.itemCount(id)

    fun delete(id: Long, moveTo: Long) = viewModelScope.launch { repository.delete(id, moveTo) }

    fun deleteRule(id: Long) = viewModelScope.launch { repository.deleteRule(id) }
}

private data class EditTarget(
    val id: Long?,
    val name: String,
    val parentId: Long?,
    val icon: String?,
    val color: Long?,
    val archived: Boolean,
)

/** Top-level categories, each followed by its subcategories (only for parents in [expanded], if given). */
private fun tree(all: List<CategoryWithUsage>, expanded: Set<Long>? = null): List<CategoryWithUsage> {
    val children = all.filter { it.parentId != null }.groupBy { it.parentId }
    return all.filter { it.parentId == null }.flatMap { parent ->
        val kids = if (expanded == null || parent.id in expanded) children[parent.id].orEmpty() else emptyList()
        listOf(parent) + kids
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(viewModel: CategoriesViewModel, onBack: () -> Unit, onOpenReceipts: (Long) -> Unit) {
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var deleting by remember { mutableStateOf<CategoryWithUsage?>(null) }
    // Subcategories are folded by default; the arrow opens/closes them.
    var expanded by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    val childCounts = categories.filter { it.parentId != null }.groupingBy { it.parentId!! }.eachCount()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.categories)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editing = EditTarget(null, "", null, CategoryEmoji.first(), CategoryColors.first(), false) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.add_category)) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            items(tree(categories, expanded.toSet()), key = { it.id }) { c ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { editing = EditTarget(c.id, c.name, c.parentId, c.icon, c.color, c.archived) }
                        .padding(start = if (c.parentId != null) 48.dp else 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CategoryIcon(c.icon, c.color)
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(
                            c.name,
                            color = if (c.archived) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (c.usage > 0) {
                                Text(
                                    pluralStringResource(R.plurals.receipt_count, c.usage, c.usage) + " ›",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onOpenReceipts(c.id) }
                                        .padding(vertical = 4.dp, horizontal = 2.dp),
                                )
                            }
                            if (c.archived) {
                                Text(
                                    (if (c.usage > 0) " · " else "") + stringResource(R.string.archived),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    val kids = childCounts[c.id] ?: 0
                    if (c.parentId == null && kids > 0) {
                        val open = c.id in expanded
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { expanded = if (open) expanded - c.id else expanded + c.id }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                kids.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                contentDescription = stringResource(if (open) R.string.collapse else R.string.expand),
                            )
                        }
                    }
                }
            }
        }
    }

    editing?.let { target ->
        CategoryEditDialog(
            target = target,
            parents = categories.filter { it.parentId == null && it.id != target.id },
            hasChildren = target.id != null && categories.any { it.parentId == target.id },
            onSave = { name, parentId, icon, color, archived ->
                viewModel.save(target.id, name, parentId, icon, color, archived)
                editing = null
            },
            onDelete = {
                deleting = categories.firstOrNull { it.id == target.id }
                editing = null
            },
            onDismiss = { editing = null },
        )
    }

    deleting?.let { c ->
        DeleteCategoryDialog(
            category = c,
            all = categories,
            hasChildren = categories.any { it.parentId == c.id },
            itemCount = { viewModel.itemCount(c.id) },
            onDelete = { moveTo ->
                viewModel.delete(c.id, moveTo)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun DeleteCategoryDialog(
    category: CategoryWithUsage,
    all: List<CategoryWithUsage>,
    hasChildren: Boolean,
    itemCount: suspend () -> Int,
    onDelete: (moveTo: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val count by androidx.compose.runtime.produceState(0, category.id) { value = itemCount() }
    val targets = tree(all.filter { it.id != category.id && !it.archived })
    val default = category.parentId ?: all.firstOrNull { it.name in dev.anton.finance.data.StarterNames.allNames("other") && it.parentId == null }?.id
    var moveTo by remember { mutableStateOf(default ?: targets.firstOrNull()?.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_category_title, category.name)) },
        text = {
            if (hasChildren) {
                Text(stringResource(R.string.delete_category_has_children))
            } else {
                Column {
                    Text(stringResource(R.string.delete_category_move, count))
                    LazyColumn(Modifier.heightIn(max = 320.dp).padding(top = 8.dp)) {
                        items(targets, key = { it.id }) { t ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (t.id == moveTo) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                    .clickable { moveTo = t.id }
                                    .padding(start = if (t.parentId != null) 32.dp else 8.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CategoryIcon(t.icon, t.color, size = 28.dp)
                                Text(t.name, Modifier.padding(start = 10.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!hasChildren) {
                TextButton(onClick = { moveTo?.let(onDelete) }, enabled = moveTo != null) {
                    Text(stringResource(R.string.delete))
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun CategoryEditDialog(
    target: EditTarget,
    parents: List<CategoryWithUsage>,
    hasChildren: Boolean,
    onSave: (String, Long?, String?, Long?, Boolean) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(target.name) }
    var parentId by remember { mutableStateOf(target.parentId) }
    var parentMenu by remember { mutableStateOf(false) }
    var icon by remember { mutableStateOf(target.icon) }
    var color by remember { mutableStateOf(target.color) }
    var archived by remember { mutableStateOf(target.archived) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (target.id == null) R.string.add_category else R.string.edit_category)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CategoryIcon(icon, color, size = 48.dp)
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.name)) },
                        singleLine = true,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                if (!hasChildren) {
                    Box {
                        val parentName = parents.firstOrNull { it.id == parentId }?.let { "${it.icon.orEmpty()} ${it.name}" }
                        OutlinedTextField(
                            value = parentName ?: stringResource(R.string.no_parent),
                            onValueChange = {},
                            readOnly = true,
                            enabled = false,
                            label = { Text(stringResource(R.string.parent_category)) },
                            modifier = Modifier.fillMaxWidth().clickable { parentMenu = true },
                        )
                        DropdownMenu(expanded = parentMenu, onDismissRequest = { parentMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.no_parent)) },
                                onClick = { parentId = null; parentMenu = false },
                            )
                            parents.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.icon.orEmpty()} ${p.name}") },
                                    onClick = { parentId = p.id; parentMenu = false },
                                )
                            }
                        }
                    }
                }
                Text(stringResource(R.string.icon), style = MaterialTheme.typography.labelLarge)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(44.dp),
                    modifier = Modifier.heightIn(max = 220.dp),
                ) {
                    items(CategoryEmoji) { e ->
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (e == icon) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable { icon = e },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 22.sp) }
                    }
                }
                Text(stringResource(R.string.color), style = MaterialTheme.typography.labelLarge)
                LazyVerticalGrid(columns = GridCells.Adaptive(36.dp), modifier = Modifier.heightIn(max = 90.dp)) {
                    items(CategoryColors) { c ->
                        Box(
                            Modifier
                                .padding(4.dp)
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(c.toInt()))
                                .then(if (c == color) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                                .clickable { color = c },
                        )
                    }
                }
                if (target.id != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.archive_category), Modifier.weight(1f))
                        Switch(checked = archived, onCheckedChange = { archived = it })
                    }
                    TextButton(onClick = onDelete) {
                        Text(stringResource(R.string.delete_category), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, parentId, icon, color, archived) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(viewModel: CategoriesViewModel, onBack: () -> Unit) {
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.rules)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding)) {
            item {
                Text(
                    stringResource(R.string.rules_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            if (rules.isEmpty()) {
                item { Text(stringResource(R.string.no_rules), Modifier.padding(16.dp)) }
            }
            items(rules, key = { it.id }) { r ->
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(r.pattern)
                        Text(
                            "→ ${r.categoryIcon.orEmpty()} ${r.categoryName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { viewModel.deleteRule(r.id) }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.delete),
                        )
                    }
                }
            }
        }
    }
}
