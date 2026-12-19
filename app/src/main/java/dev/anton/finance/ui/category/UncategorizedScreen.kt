package dev.anton.finance.ui.category

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.anton.finance.R
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.data.db.UncategorizedName
import dev.anton.finance.util.Money
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class UncategorizedViewModel(private val repository: CategoryRepository) : ViewModel() {
    val names: StateFlow<List<UncategorizedName>?> = repository.observeUncategorized()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val categories: StateFlow<List<CategoryChoice>> = repository.observeByUsage()
        .map { list -> list.map { it.toChoice() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun categorize(normalizedName: String, categoryId: Long) =
        viewModelScope.launch { repository.categorizeName(normalizedName, categoryId) }

    fun notMine(normalizedName: String) = viewModelScope.launch { repository.notMineByName(normalizedName) }
}

/** Item names without a category, most frequent first. One tap on a category labels every such item. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UncategorizedScreen(viewModel: UncategorizedViewModel, onBack: () -> Unit) {
    val names by viewModel.names.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<UncategorizedName?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.uncategorized)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val list = names
        if (list != null && list.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.all_categorized), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }
        LazyColumn(Modifier.padding(padding)) {
            items(list.orEmpty(), key = { it.normalizedName }) { n ->
                Row(
                    Modifier.fillMaxWidth().clickable { picking = n }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(n.name)
                        Text(
                            pluralStringResource(R.plurals.times_bought, n.count, n.count),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        Money.format(n.total, n.currency),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.privateAmount(),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
            }
        }
    }

    picking?.let { n ->
        CategoryPickerSheet(
            title = n.name,
            subtitle = stringResource(R.string.rule_will_apply),
            categories = categories,
            selectedId = null,
            onPick = {
                viewModel.categorize(n.normalizedName, it.id)
                picking = null
            },
            onDismiss = { picking = null },
            onNotMine = {
                viewModel.notMine(n.normalizedName)
                picking = null
            },
        )
    }
}
