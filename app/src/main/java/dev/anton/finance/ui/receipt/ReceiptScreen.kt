package dev.anton.finance.ui.receipt

import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import dev.anton.finance.util.ShopNames
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anton.finance.R
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.data.db.ItemWithCategory
import dev.anton.finance.ui.category.CategoryIcon
import dev.anton.finance.ui.category.CategoryPickerSheet
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.util.Money
import dev.anton.finance.util.Quantity
import dev.anton.finance.util.Time

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptScreen(
    viewModel: ReceiptViewModel,
    onBack: () -> Unit,
    onAddPhoto: (Long) -> Unit,
    onMakeRecurring: (receiptId: Long) -> Unit,
    onOpenRecurring: (recurringId: Long) -> Unit,
    onEdit: (receiptId: Long) -> Unit,
    onReadText: (receiptId: Long) -> Unit = {},
    /** The text of this receipt is being read right now (or is about to be). */
    reading: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var openPhoto by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickingItem by remember { mutableStateOf<ItemWithCategory?>(null) }
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val converted by viewModel.converted.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val ocr by viewModel.ocr.collectAsStateWithLifecycle()
    var readingRequested by remember { mutableStateOf(false) }
    var pickingAccount by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var itemsOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var photosOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    val receipt = state.receipt

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.receipt)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    dev.anton.finance.ui.PrivacyButton()
                    if (receipt != null && receipt.deletedAt == null) {
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("✏️ " + stringResource(R.string.edit)) },
                                    onClick = { menu = false; onEdit(receipt.id) },
                                )
                                if (receipt.totalAmount != null) {
                                    val rid = receipt.recurringId
                                    DropdownMenuItem(
                                        text = { Text(stringResource(if (rid != null) R.string.is_recurring else R.string.make_recurring)) },
                                        onClick = {
                                            menu = false
                                            if (rid != null) onOpenRecurring(rid) else onMakeRecurring(receipt.id)
                                        },
                                    )
                                }
                                if (receipt.source == ReceiptSource.CAMERA || receipt.source == ReceiptSource.GALLERY) {
                                    DropdownMenuItem(
                                        text = { Text("📷 " + stringResource(R.string.add_photo)) },
                                        onClick = { menu = false; onAddPhoto(receipt.id) },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("ℹ️ " + stringResource(R.string.details)) },
                                    onClick = { menu = false; showDetails = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("🗑️ " + stringResource(R.string.delete)) },
                                    onClick = { menu = false; confirmDelete = true },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (receipt == null) {
            if (!state.loading) {
                Text(stringResource(R.string.receipt_not_found), Modifier.padding(padding).padding(16.dp))
            }
            return@Scaffold
        }
        val canAddPhotos = receipt.deletedAt == null &&
            (receipt.source == ReceiptSource.CAMERA || receipt.source == ReceiptSource.GALLERY)
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (receipt.deletedAt != null) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.in_trash), color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = viewModel::restore) { Text(stringResource(R.string.restore)) }
                    }
                }
            }

            // ---- Header: what, how much, when, from which account ----
            item {
                Card {
                    val store = state.store
                    val title = ShopNames.clean(store?.storeName) ?: receipt.note
                        ?: state.items.firstOrNull()?.categoryName ?: store?.merchantName ?: stringResource(R.string.receipt)
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        receipt.totalAmount?.let { Money.format(it, receipt.currency) } ?: "—",
                        style = MaterialTheme.typography.displaySmall,
                        modifier = Modifier.padding(top = 4.dp).privateAmount(),
                    )
                    if (converted.isNotEmpty()) {
                        Text(
                            converted.joinToString("   ") { "≈ ${it.first}" },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.privateAmount(),
                        )
                    }
                    val time = receipt.issuedAt ?: receipt.createdAt
                    Text(
                        "${Time.formatDay(Time.localDate(time))} · ${Time.formatTime(time)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 10.dp),
                    ) {
                        val account = accounts.firstOrNull { it.account.id == receipt.accountId }?.account
                        // Account: tap to change.
                        Text(
                            (account?.let { "${it.icon.orEmpty()} ${it.name}" } ?: stringResource(R.string.choose_account)) + "  ›",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    (account?.color?.let { androidx.compose.ui.graphics.Color(it.toInt()) }
                                        ?: MaterialTheme.colorScheme.outline).copy(alpha = 0.25f),
                                )
                                .clickable(enabled = receipt.deletedAt == null) { pickingAccount = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                        statusChip(receipt.status)?.let { Chip(it) }
                        when (receipt.source) {
                            ReceiptSource.RECURRING -> Chip(stringResource(R.string.label_recurring))
                            ReceiptSource.WALLET -> Chip(stringResource(R.string.label_no_receipt))
                            ReceiptSource.EMAIL -> Chip(stringResource(R.string.label_email))
                            ReceiptSource.APP -> Chip(stringResource(R.string.label_app))
                            else -> if (receipt.recurringId != null) Chip(stringResource(R.string.label_recurring))
                        }
                    }
                    if (store != null && receipt.note != null && receipt.note != title) {
                        Text(receipt.note, Modifier.padding(top = 8.dp))
                    }
                }
            }

            // ---- Receipt without QR: what was read off the photo ----
            if (receipt.status == ReceiptStatus.RECOGNIZED && receipt.deletedAt == null) {
                item {
                    androidx.compose.material3.Surface(
                        color = androidx.compose.ui.graphics.lerp(
                            MaterialTheme.colorScheme.surfaceContainer, androidx.compose.ui.graphics.Color(0xFFFFA726), 0.18f,
                        ),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.recognized_title), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(R.string.recognized_text),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                androidx.compose.material3.Button(onClick = { onEdit(receipt.id) }) { Text(stringResource(R.string.edit)) }
                                TextButton(onClick = { viewModel.confirmRecognized() }) { Text(stringResource(R.string.looks_right)) }
                                if (!reading) TextButton(onClick = { onReadText(receipt.id) }) { Text(stringResource(R.string.read_again)) }
                            }
                            if (reading) ReadingNow()
                        }
                    }
                }
            }
            if (receipt.status == ReceiptStatus.NO_QR && receipt.deletedAt == null) {
                item {
                    Card {
                        Text(stringResource(R.string.from_photo), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        val o = ocr
                        if (o == null) {
                            if (reading || readingRequested) {
                                ReadingNow()
                            } else {
                                Text(
                                    stringResource(R.string.text_not_read),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!reading && !readingRequested) {
                                OutlinedButton(onClick = { readingRequested = true; onReadText(receipt.id) }) {
                                    Text(stringResource(R.string.read_text))
                                }
                            }
                        } else {
                            val parts = listOfNotNull(
                                o.shop,
                                o.total?.let { Money.format(it, o.currency ?: receipt.currency) },
                                o.date?.let { Time.formatDay(Time.localDate(it)) },
                            )
                            Text(
                                if (parts.isEmpty()) stringResource(R.string.nothing_recognised) else parts.joinToString(" · "),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.privateAmount(),
                            )
                            Text(
                                stringResource(R.string.check_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                androidx.compose.material3.Button(onClick = { onEdit(receipt.id) }) {
                                    Text(stringResource(R.string.check_and_save))
                                }
                                if (!reading) TextButton(onClick = { onReadText(receipt.id) }) { Text(stringResource(R.string.read_again)) }
                            }
                            if (reading) ReadingNow()
                        }
                    }
                }
            }

            // ---- Problems first ----
            if (receipt.status == ReceiptStatus.FAILED || receipt.status == ReceiptStatus.PENDING) {
                state.raw.firstOrNull()?.errorMessage?.let { error ->
                    item {
                        Card {
                            Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                            OutlinedButton(onClick = viewModel::retryDownload) { Text(stringResource(R.string.retry_download)) }
                        }
                    }
                }
            }

            // ---- What was bought ----
            if (state.items.isNotEmpty()) {
                item {
                    FoldHeader(stringResource(R.string.items_count, state.items.size), itemsOpen) { itemsOpen = !itemsOpen }
                }
                if (itemsOpen) item {
                    Card(padding = 0.dp) {
                        state.items.forEachIndexed { i, item ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { pickingItem = item }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CategoryIcon(item.categoryIcon, item.categoryColor, size = 32.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        item.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (item.notMine) MaterialTheme.colorScheme.onSurfaceVariant
                                        else androidx.compose.ui.graphics.Color.Unspecified,
                                    )
                                    if (item.notMine) Text(
                                        stringResource(R.string.not_mine_mark),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.tertiary,
                                    )
                                    Text(
                                        item.categoryName?.let {
                                            // Guessed automatically: tap to correct (that becomes a rule).
                                            if (item.categorySource == dev.anton.finance.data.db.CategorySource.AUTO) {
                                                it + " · " + stringResource(R.string.auto_mark)
                                            } else it
                                        } ?: stringResource(R.string.tap_to_categorize),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (item.categoryName == null) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                // One tap: paid for someone else (left out of statistics); tap again to undo.
                                val notMineLabel = stringResource(if (item.notMine) R.string.mine_after_all else R.string.not_mine_button)
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (item.notMine) MaterialTheme.colorScheme.tertiaryContainer
                                            else androidx.compose.ui.graphics.Color.Transparent,
                                        )
                                        .clickable(onClickLabel = notMineLabel) { viewModel.setNotMine(item.id, !item.notMine) }
                                        .semantics { contentDescription = notMineLabel },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("🫂", Modifier.alpha(if (item.notMine) 1f else 0.35f), fontSize = 18.sp)
                                }
                                Spacer(Modifier.width(4.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(Money.format(item.totalAmount, receipt.currency), Modifier.privateAmount())
                                    if (item.quantity != 1000L) {
                                        Text(
                                            "${Quantity.format(item.quantity)} × ${Money.format(item.unitPrice, receipt.currency)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.privateAmount(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---- Photos at the bottom ----
            if (state.photos.isNotEmpty()) {
                item {
                    FoldHeader(stringResource(R.string.photos_section, state.photos.size), photosOpen) { photosOpen = !photosOpen }
                }
                if (photosOpen) item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.photos, key = { it.id }) { photo ->
                            PhotoThumb(
                                viewModel.photoStore,
                                photo.relativePath,
                                Modifier
                                    .size(width = 120.dp, height = 160.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { openPhoto = photo.relativePath },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDetails && receipt != null) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showDetails = false }) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.details), style = MaterialTheme.typography.titleMedium)
                state.store?.let { st ->
                    Detail(stringResource(R.string.shop), listOfNotNull(st.storeName, st.merchantName).distinct().joinToString("\n"))
                    st.address?.let { Detail(stringResource(R.string.address), it) }
                    st.pib?.let { Detail(stringResource(R.string.tax_id), it) }
                }
                receipt.paymentMethod?.let { Detail(stringResource(R.string.paid_by), paymentName(it)) }
                receipt.pfrNumber?.let { Detail(stringResource(R.string.fiscal_number), it) }
                state.raw.firstOrNull()?.let {
                    when {
                        it.qrUrl.startsWith("booking:") -> Detail(stringResource(R.string.booking_confirmation), it.qrUrl.removePrefix("booking:"))
                        it.qrUrl.startsWith("http") -> Detail(stringResource(R.string.qr_link), it.qrUrl)
                        else -> it.responseBody?.let { body -> Detail(stringResource(R.string.notification_text), body) }
                    }
                }
                Detail(stringResource(R.string.added_on), Time.formatDay(Time.localDate(receipt.createdAt)) + ", " + Time.formatTime(receipt.createdAt))
            }
        }
    }

    if (pickingAccount) {
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { pickingAccount = false }) {
            Column(Modifier.padding(bottom = 32.dp)) {
                Text(
                    stringResource(R.string.account),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                accounts.filter { !it.account.archived }.forEach { a ->
                    dev.anton.finance.accounts.AccountRow(a, onClick = {
                        viewModel.setAccount(a.account.id)
                        pickingAccount = false
                    })
                }
            }
        }
    }

    pickingItem?.let { item ->
        CategoryPickerSheet(
            title = item.name,
            subtitle = if (item.normalizedName != null) stringResource(R.string.rule_will_apply) else null,
            categories = categories,
            selectedId = item.categoryId,
            onPick = {
                viewModel.setItemCategory(item.id, it.id)
                pickingItem = null
            },
            onDismiss = { pickingItem = null },
            onAuto = {
                viewModel.setItemAuto(item.id)
                pickingItem = null
            },
            notMine = item.notMine,
            onNotMine = {
                viewModel.setNotMine(item.id, !item.notMine)
                pickingItem = null
            },
        )
    }

    val autoFound by viewModel.autoMessage.collectAsStateWithLifecycle()
    val autoContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(autoFound) {
        autoFound?.let {
            android.widget.Toast.makeText(
                autoContext,
                if (it) R.string.auto_found else R.string.auto_not_found,
                android.widget.Toast.LENGTH_LONG,
            ).show()
            viewModel.autoMessage.value = null
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_receipt_title)) },
            text = { Text(stringResource(R.string.delete_receipt_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.moveToTrash()
                    onBack()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    openPhoto?.let { path ->
        Dialog(
            onDismissRequest = { openPhoto = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            PhotoViewer(viewModel.photoStore, path, onClose = { openPhoto = null })
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun Card(padding: androidx.compose.ui.unit.Dp = 16.dp, content: @Composable () -> Unit) {
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
    }
}

/** Section title that folds/unfolds its content. */
@Composable
private fun FoldHeader(text: String, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        Icon(
            if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = stringResource(if (open) R.string.collapse else R.string.expand),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun Detail(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = modifier)
}

@Composable
private fun Chip(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Icon, label, value and a chevron if it can be changed. */
@Composable
private fun InfoRow(emoji: String, label: String, value: String, onClick: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(emoji, modifier = Modifier.width(32.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (onClick != null) Text("  ›", color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun statusChip(status: ReceiptStatus): String? = when (status) {
    ReceiptStatus.FETCHED, ReceiptStatus.MANUAL -> null
    else -> stringResource(statusText(status))
}

@Composable
private fun paymentName(method: String): String {
    val card = stringResource(R.string.pay_card)
    val cash = stringResource(R.string.pay_cash)
    return method.split(",").joinToString(", ") {
        when (it) {
            "CARD" -> card
            "CASH" -> cash
            else -> it.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)
        }
    }
}

private fun statusText(status: ReceiptStatus): Int = when (status) {
    ReceiptStatus.PENDING -> R.string.status_pending
    ReceiptStatus.FETCHED -> R.string.status_fetched
    ReceiptStatus.NO_QR -> R.string.status_no_qr
    ReceiptStatus.FAILED -> R.string.status_failed
    ReceiptStatus.MANUAL -> R.string.status_manual
    ReceiptStatus.RECOGNIZED -> R.string.label_recognized
}

/** Shown while the receipt's text is being read (automatically after the photo, or asked again). */
@Composable
private fun ReadingNow() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(R.string.reading_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
