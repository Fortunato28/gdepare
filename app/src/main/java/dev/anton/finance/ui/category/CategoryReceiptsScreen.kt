package dev.anton.finance.ui.category

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.anton.finance.R
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.ui.home.MonthSection
import dev.anton.finance.ui.home.ReceiptList
import dev.anton.finance.ui.home.buildSections
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class CategoryReceiptsState(
    val category: CategoryChoice? = null,
    val sections: List<MonthSection>? = null,
)

class CategoryReceiptsViewModel(
    receipts: ReceiptRepository,
    categories: CategoryRepository,
    savedState: SavedStateHandle,
) : ViewModel() {
    private val categoryId: Long = checkNotNull(savedState.get<Long>("id"))

    val state: StateFlow<CategoryReceiptsState> = combine(
        receipts.observeCategoryReceipts(categoryId),
        categories.observeAllForSettings(),
    ) { rows, all ->
        CategoryReceiptsState(all.firstOrNull { it.id == categoryId }?.toChoice(), buildSections(rows))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryReceiptsState())
}

/** Receipts that have items in one category (incl. subcategories); amounts are the category's share. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryReceiptsScreen(viewModel: CategoryReceiptsViewModel, onBack: () -> Unit, onOpenReceipt: (Long) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    state.category?.let { c ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CategoryIcon(c.icon, c.color, size = 32.dp)
                            Text(c.name, Modifier.padding(start = 12.dp))
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { dev.anton.finance.ui.PrivacyButton() },
            )
        },
    ) { padding ->
        val sections = state.sections
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                stringResource(R.string.category_share_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            if (sections != null && sections.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.no_receipts), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (sections != null) {
                ReceiptList(sections, emptySet(), onClick = onOpenReceipt, onLongClick = {})
            }
        }
    }
}
