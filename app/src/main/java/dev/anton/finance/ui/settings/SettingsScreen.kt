package dev.anton.finance.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anton.finance.R

/** Settings: a plain menu; every item opens its own screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenWallet: () -> Unit,
    onOpenCurrencies: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenAutoCategories: () -> Unit = {},
    onOpenFeedback: () -> Unit = {},
    onOpenNews: () -> Unit = {},
    onOpenExport: () -> Unit = {},
    startOnCamera: Boolean = false,
    onStartOnCamera: (Boolean) -> Unit = {},
    uiScale: Float = 1f,
    onUiScale: (Float) -> Unit = {},
    themeMode: dev.anton.finance.ui.theme.ThemeMode = dev.anton.finance.ui.theme.ThemeMode.SYSTEM,
    onThemeMode: (dev.anton.finance.ui.theme.ThemeMode) -> Unit = {},
    showAddButtons: Boolean = true,
    onShowAddButtons: (Boolean) -> Unit = {},
    showGalleryButton: Boolean = true,
    onShowGalleryButton: (Boolean) -> Unit = {},
    language: String = "",
    onLanguage: (String) -> Unit = {},
) {
    var themeDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var languageDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val systemDefault = stringResource(R.string.as_on_phone)
    val themeNames = mapOf(
        dev.anton.finance.ui.theme.ThemeMode.SYSTEM to systemDefault,
        dev.anton.finance.ui.theme.ThemeMode.DARK to stringResource(R.string.theme_dark),
        dev.anton.finance.ui.theme.ThemeMode.LIGHT to stringResource(R.string.theme_light),
    )
    val languageNames = listOf("" to systemDefault) + dev.anton.finance.util.AppLanguage.choices
    var sizeDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var startDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var buttonsDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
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
                Group {
                    MenuRow(
                        "🚀", 0xFF5C6BC0, stringResource(R.string.start_screen),
                        stringResource(if (startOnCamera) R.string.start_camera else R.string.start_expenses),
                    ) { startDialog = true }
                    MenuRow(
                        "➕", 0xFF8D6E63, stringResource(R.string.manual_addition),
                        stringResource(
                            when {
                                showAddButtons && showGalleryButton -> R.string.manual_addition_both
                                showAddButtons -> R.string.manual_addition_plus
                                showGalleryButton -> R.string.manual_addition_gallery
                                else -> R.string.manual_addition_none
                            },
                        ),
                    ) { buttonsDialog = true }
                    MenuRow("🌐", 0xFF26A69A, stringResource(R.string.language),
                        languageNames.firstOrNull { it.first == language }?.second ?: language) { languageDialog = true }
                    MenuRow("🌗", 0xFF78909C, stringResource(R.string.theme), themeNames[themeMode]) { themeDialog = true }
                    MenuRow(
                        "🔍", 0xFF29B6F6, stringResource(R.string.display_size),
                        if (kotlin.math.abs(uiScale - 1f) < 0.005f) stringResource(R.string.size_default) else sizeLabel(uiScale),
                    ) { sizeDialog = true }
                }
                Group {
                    MenuRow("🏷️", 0xFF66BB6A, stringResource(R.string.categories), stringResource(R.string.categories_sub), onOpenCategories)
                    MenuRow("📐", 0xFF26A69A, stringResource(R.string.rules), stringResource(R.string.rules_sub), onOpenRules)
                    MenuRow("✨", 0xFFAB47BC, stringResource(R.string.auto_categories), stringResource(R.string.auto_categories_sub), onOpenAutoCategories)
                }
                Group {
                    MenuRow("💱", 0xFF42A5F5, stringResource(R.string.currencies), stringResource(R.string.currencies_sub), onOpenCurrencies)
                    MenuRow("📲", 0xFF7E57C2, stringResource(R.string.payment_sources), stringResource(R.string.payment_sources_sub), onOpenWallet)
                    MenuRow("🔔", 0xFFFFA726, stringResource(R.string.notifications), stringResource(R.string.notifications_sub), onOpenNotifications)
                    MenuRow("💾", 0xFF8D6E63, stringResource(R.string.storage), stringResource(R.string.storage_sub), onOpenStorage)
                    MenuRow("📦", 0xFF5C6BC0, stringResource(R.string.export), stringResource(R.string.export_sub), onOpenExport)
                }
                Group {
                    MenuRow("📣", 0xFFFFA726, stringResource(R.string.news), stringResource(R.string.news_sub), onOpenNews)
                    MenuRow("💬", 0xFFEC407A, stringResource(R.string.feedback), stringResource(R.string.feedback_sub), onOpenFeedback)
                    MenuRow("ℹ️", 0xFF78909C, stringResource(R.string.about), null, onOpenAbout)
                }
            }
        }
    }
    if (themeDialog) {
        ChoiceDialog(
            stringResource(R.string.theme), themeNames.toList(), themeMode,
            onPick = { onThemeMode(it); themeDialog = false }, onDismiss = { themeDialog = false },
        )
    }
    if (languageDialog) {
        ChoiceDialog(
            stringResource(R.string.language), languageNames, language,
            onPick = { languageDialog = false; onLanguage(it) }, onDismiss = { languageDialog = false },
        )
    }
    if (sizeDialog) {
        DisplaySizeDialog(uiScale, onPick = onUiScale, onDismiss = { sizeDialog = false })
    }
    if (buttonsDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { buttonsDialog = false },
            title = { Text(stringResource(R.string.manual_addition)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.manual_addition_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    SwitchRow("➕", 0xFF8D6E63, stringResource(R.string.button_manual), stringResource(R.string.button_manual_sub), showAddButtons, onShowAddButtons, inset = 0.dp)
                    SwitchRow("🖼️", 0xFF26C6DA, stringResource(R.string.button_gallery), stringResource(R.string.button_gallery_sub), showGalleryButton, onShowGalleryButton, inset = 0.dp)
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { buttonsDialog = false }) { Text(stringResource(R.string.done)) } },
        )
    }
    if (startDialog) {
        StartScreenDialog(startOnCamera, onPick = { onStartOnCamera(it); startDialog = false }, onDismiss = { startDialog = false })
    }
}

private const val MIN_SCALE = 0.75f
private const val MAX_SCALE = 1.4f

private fun sizeLabel(scale: Float) = "${Math.round(scale * 100)}%"

/**
 * A slider from 75% to 140%. The size is applied when the finger is lifted (applying it while dragging
 * would resize the slider under the finger); while dragging, the sample text shows the new size.
 */
@Composable
private fun DisplaySizeDialog(current: Float, onPick: (Float) -> Unit, onDismiss: () -> Unit) {
    var value by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(current) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.display_size) + " · " + sizeLabel(value)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.display_size_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Sample in the size being chosen, relative to the size in use now.
                val sample = MaterialTheme.typography.bodyLarge
                Text(
                    stringResource(R.string.display_size_sample),
                    style = sample.copy(fontSize = sample.fontSize * (value / current)),
                    modifier = Modifier.padding(vertical = 12.dp).height(56.dp),
                )
                androidx.compose.material3.Slider(
                    value = value,
                    onValueChange = { value = (Math.round(it * 100) / 100f) },
                    onValueChangeFinished = { onPick(value) },
                    valueRange = MIN_SCALE..MAX_SCALE,
                )
                Row(Modifier.fillMaxWidth()) {
                    Text("A", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    androidx.compose.material3.TextButton(onClick = { value = 1f; onPick(1f) }) {
                        Text(stringResource(R.string.size_reset))
                    }
                    Text("A", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
private fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, current: T, onPick: (T) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(value) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = value == current, onClick = { onPick(value) })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun StartScreenDialog(current: Boolean, onPick: (Boolean) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.start_screen)) },
        text = {
            Column {
                listOf(false to R.string.start_expenses, true to R.string.start_camera).forEach { (camera, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(camera) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = current == camera, onClick = { onPick(camera) })
                        Column {
                            Text(stringResource(label))
                            Text(
                                stringResource(if (camera) R.string.start_camera_hint else R.string.start_expenses_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) { Column { content() } }
}

@Composable
private fun SwitchRow(
    emoji: String, color: Long, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit,
    inset: androidx.compose.ui.unit.Dp = 16.dp,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = inset, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dev.anton.finance.ui.category.CategoryIcon(emoji, color, size = 40.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun MenuRow(emoji: String, color: Long, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dev.anton.finance.ui.category.CategoryIcon(emoji, color, size = 40.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleLarge)
    }
}
