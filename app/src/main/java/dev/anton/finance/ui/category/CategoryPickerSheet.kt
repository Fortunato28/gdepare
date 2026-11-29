package dev.anton.finance.ui.category

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryPickerSheet(
    title: String,
    subtitle: String?,
    categories: List<CategoryChoice>,
    selectedId: Long?,
    onPick: (CategoryChoice) -> Unit,
    onDismiss: () -> Unit,
    /** Shown as an "✨ Auto" button: let automatic categorisation decide. */
    onAuto: (() -> Unit)? = null,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 4.dp))
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
            onAuto?.let {
                androidx.compose.material3.FilledTonalButton(onClick = it, modifier = Modifier.padding(top = 8.dp)) {
                    Text(androidx.compose.ui.res.stringResource(dev.anton.finance.R.string.auto_button))
                }
            }
            CategoryPicker(
                categories, selectedId, onPick, Modifier.padding(top = 8.dp), rows = 3,
                // "+": create a category on the spot and pick it, like choosing an existing one.
                onCreate = rememberCategoryCreator(onPick),
                selectOnOpen = false,
            )
        }
    }
}
