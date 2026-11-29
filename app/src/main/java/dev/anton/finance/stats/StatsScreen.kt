package dev.anton.finance.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anton.finance.R
import dev.anton.finance.ui.PrivacyButton
import dev.anton.finance.ui.category.CategoryIcon
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.util.Money
import dev.anton.finance.util.Time
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    viewModel: StatsViewModel,
    onOpenReceipt: (Long) -> Unit,
    onOpenCategory: (Long) -> Unit,
    onOpenMonth: (String) -> Unit,
    onOpenUncategorized: () -> Unit,
    onOpenRecurring: () -> Unit,
) {
    val q by viewModel.query.collectAsStateWithLifecycle()
    val s by viewModel.stats.collectAsStateWithLifecycle()
    var pickRange by remember { mutableStateOf(false) }
    fun money(v: Long) = Money.format(v, s?.currency ?: "RSD")

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.statistics)) }, actions = { PrivacyButton(); dev.anton.finance.ui.SettingsButton() }) }) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---- Period ----
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val kinds = PeriodKind.entries
                    kinds.forEachIndexed { i, k ->
                        SegmentedButton(
                            selected = q.period.kind == k,
                            onClick = { if (k == PeriodKind.CUSTOM) pickRange = true else viewModel.setKind(k) },
                            shape = SegmentedButtonDefaults.itemShape(i, kinds.size),
                        ) {
                            Text(
                                stringResource(
                                    when (k) {
                                        PeriodKind.WEEK -> R.string.period_week
                                        PeriodKind.MONTH -> R.string.period_month
                                        PeriodKind.YEAR -> R.string.period_year
                                        PeriodKind.CUSTOM -> R.string.period_custom
                                    },
                                ),
                            )
                        }
                    }
                }
            }

            val st = s ?: return@LazyColumn

            // ---- Hero: total, comparison, pace ----
            item {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = viewModel::previous) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.previous_period))
                            }
                            Text(
                                periodLabel(st.period),
                                style = MaterialTheme.typography.titleMedium,
                                // Tap the dates to choose any range (switches to "Dates").
                                modifier = Modifier.weight(1f).clickable { pickRange = true },
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                            IconButton(onClick = viewModel::next, enabled = st.period.to < Time.today()) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.next_period))
                            }
                        }
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Text(
                                money(st.total),
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.privateAmount(),
                            )
                            val faint = LocalContentColor.current.copy(alpha = 0.75f)
                            if (st.previousTotal > 0) {
                                val pct = ((st.total - st.previousTotal) * 100 / st.previousTotal).toInt()
                                Text(
                                    when {
                                        pct > 0 -> stringResource(R.string.vs_previous_more, pct)
                                        pct < 0 -> stringResource(R.string.vs_previous_less, -pct)
                                        else -> stringResource(R.string.vs_previous_same)
                                    } + " (" + money(st.previousTotal) + ")",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = faint,
                                    modifier = Modifier.privateAmount(),
                                )
                            }
                            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                MiniStat(stringResource(R.string.per_day), money(st.dailyAverage))
                                MiniStat(stringResource(R.string.receipts), st.receipts.toString(), private = false)
                                st.forecast?.let { MiniStat(stringResource(R.string.on_pace), money(it)) }
                            }
                            if (st.incomplete) {
                                Text(stringResource(R.string.rates_missing), style = MaterialTheme.typography.bodySmall, color = faint)
                            }
                            if (st.period.kind == PeriodKind.MONTH) {
                                TextButton(
                                    onClick = { onOpenMonth(java.time.YearMonth.from(st.period.from).toString()) },
                                    contentPadding = PaddingValues(0.dp),
                                ) { Text(stringResource(R.string.see_expenses)) }
                            }
                        }
                    }
                }
            }

            if (st.receipts == 0) {
                item {
                    Text(
                        stringResource(R.string.no_expenses_period),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                return@LazyColumn
            }

            // ---- Over time ----
            item {
                Block(stringResource(R.string.over_time)) {
                    val fmt = if (st.buckets.size <= 12 && st.period.kind != PeriodKind.WEEK) {
                        DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault())
                    } else {
                        DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())
                    }
                    ColumnChart(
                        labels = st.buckets.map { it.label },
                        values = st.buckets.map { it.amount.coerceAtLeast(0) },
                        format = ::money,
                        describe = { i -> fmt.format(st.buckets[i].from) },
                        labelEvery = if (st.buckets.size > 12) 5 else 1,
                    )
                }
            }

            // ---- Categories ----
            item {
                Block(stringResource(R.string.by_category)) {
                    if (q.drill != null) {
                        TextButton(onClick = { viewModel.drill(null) }, contentPadding = PaddingValues(0.dp)) {
                            Text("‹ " + stringResource(R.string.all_categories))
                        }
                    }
                    val sum = st.categories.sumOf { it.amount }.coerceAtLeast(1)
                    st.categories.forEach { c ->
                        ShareRow(
                            icon = c.icon ?: if (c.key == null) "❔" else null,
                            color = c.color,
                            name = c.name.ifEmpty { stringResource(R.string.uncategorized) },
                            value = money(c.amount),
                            fraction = c.amount.toFloat() / sum,
                            suffix = if (c.hasChildren) "›" else null,
                            onClick = {
                                when {
                                    c.hasChildren && q.drill == null -> viewModel.drill(c.key)
                                    c.key != null -> onOpenCategory(c.key)
                                    else -> onOpenUncategorized()
                                }
                            },
                        )
                    }
                }
            }

            // ---- What you buy ----
            if (st.topByCount.isNotEmpty()) {
                item {
                    var byAmount by rememberSaveable { mutableStateOf(false) }
                    Block(stringResource(R.string.what_you_buy)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!byAmount, { byAmount = false }, { Text(stringResource(R.string.most_often)) })
                            FilterChip(byAmount, { byAmount = true }, { Text(stringResource(R.string.most_spent)) })
                        }
                        (if (byAmount) st.topByAmount else st.topByCount).forEachIndexed { i, t ->
                            if (i > 0) {
                                androidx.compose.material3.HorizontalDivider(
                                    Modifier.padding(start = 46.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                )
                            }
                            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                CategoryIcon(t.icon ?: "❔", t.color, size = 34.dp)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOfNotNull(
                                            stringResource(R.string.times_n, t.count),
                                            t.priceChangePct?.takeIf { it != 0 }?.let {
                                                if (it > 0) stringResource(R.string.price_up, it) else stringResource(R.string.price_down, -it)
                                            },
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(money(t.amount), modifier = Modifier.privateAmount())
                            }
                        }
                    }
                }
            }

            // ---- Shops ----
            if (st.shops.isNotEmpty()) {
                item {
                    Block(stringResource(R.string.shops)) {
                        st.shops.forEach { sh ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(sh.name)
                                    Text(
                                        stringResource(R.string.visits_avg, sh.visits, money(sh.average)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.privateAmount(),
                                    )
                                }
                                Text(money(sh.amount), modifier = Modifier.privateAmount())
                            }
                        }
                    }
                }
            }

            // ---- Accounts, cash vs card ----
            item {
                Block(stringResource(R.string.by_account)) {
                    val sum = st.accounts.sumOf { it.amount }.coerceAtLeast(1)
                    st.accounts.forEach { a ->
                        ShareRow(a.icon, a.color, a.name.ifEmpty { stringResource(R.string.no_account) }, money(a.amount), a.amount.toFloat() / sum)
                    }
                    if (st.cashVsCard.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            st.cashVsCard.joinToString("   ") { (k, v) ->
                                (when (k) { "CASH" -> "💵"; "CARD" -> "💳"; else -> "•" }) + " " + money(v)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.privateAmount(),
                        )
                    }
                }
            }

            // ---- Weekdays ----
            item {
                Block(stringResource(R.string.by_weekday)) {
                    val names = java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT_STANDALONE, Locale.getDefault()) }
                    ColumnChart(
                        labels = names,
                        values = st.weekdays.map { it.coerceAtLeast(0) },
                        format = ::money,
                        describe = { names[it] },
                    )
                }
            }
            item {
                Block(stringResource(R.string.when_you_spend)) {
                    WeekHourHeatmap(st.weekHours, format = ::money)
                }
            }

            // ---- Small facts ----
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Fact(Modifier.weight(1f), "🔁", stringResource(R.string.subscriptions_month), money(st.subscriptionsMonthly),
                        stringResource(R.string.per_year_value, money(st.subscriptionsMonthly * 12)), onClick = onOpenRecurring)
                    Fact(Modifier.weight(1f), "🧾", stringResource(R.string.vat_paid), money(st.vat), null)
                }
            }
            if (st.uncategorizedAmount > 0) {
                item {
                    Surface(
                        onClick = onOpenUncategorized,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("❔", Modifier.width(32.dp))
                            Text(
                                stringResource(R.string.uncategorized_share, (st.uncategorizedAmount * 100 / st.total.coerceAtLeast(1)).toInt()),
                                modifier = Modifier.weight(1f),
                            )
                            Text("›", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            // ---- Biggest purchases ----
            item {
                Block(stringResource(R.string.biggest)) {
                    st.biggest.forEach { b ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpenReceipt(b.receiptId) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(b.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    Time.formatDayShort(Time.localDate(b.at)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(money(b.amount), fontWeight = FontWeight.SemiBold, modifier = Modifier.privateAmount())
                        }
                    }
                }
            }
        }
    }

    if (pickRange) {
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = Time.dateToDatePickerMillis(q.period.from),
            initialSelectedEndDateMillis = Time.dateToDatePickerMillis(q.period.to),
        )
        DatePickerDialog(
            onDismissRequest = { pickRange = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val a = state.selectedStartDateMillis
                        val b = state.selectedEndDateMillis
                        if (a != null) viewModel.setCustom(Time.datePickerMillisToDate(a), Time.datePickerMillisToDate(b ?: a))
                        pickRange = false
                    },
                ) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickRange = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DateRangePicker(state = state, modifier = Modifier.height(480.dp)) }
    }
}

private fun periodLabel(p: Period): String {
    val en = Locale.getDefault()
    return when (p.kind) {
        PeriodKind.MONTH -> dev.anton.finance.util.Time.monthYear(java.time.YearMonth.from(p.from))
        PeriodKind.YEAR -> p.from.year.toString()
        else -> {
            val f = DateTimeFormatter.ofPattern("d MMM", en)
            val y = if (p.to.year != LocalDate.now().year) " " + p.to.year else ""
            "${f.format(p.from)} – ${f.format(p.to)}$y"
        }
    }
}

@Composable
private fun Block(title: String, content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, private: Boolean = true) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.75f))
        Text(value, style = MaterialTheme.typography.titleSmall, modifier = if (private) Modifier.privateAmount() else Modifier)
    }
}

@Composable
private fun Fact(modifier: Modifier, emoji: String, label: String, value: String, sub: String?, onClick: (() -> Unit)? = null) {
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = modifier,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("$emoji  $label", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.privateAmount())
            sub?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.privateAmount())
            }
        }
    }
}

/** Icon, name, amount and a share bar (one hue): magnitude by length, identity by icon and name. */
@Composable
private fun ShareRow(
    icon: String?,
    color: Long?,
    name: String,
    value: String,
    fraction: Float,
    suffix: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIcon(icon, color, size = 34.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(value, modifier = Modifier.privateAmount())
                Text(
                    "  " + "%d%%".format((fraction * 100).toInt()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                suffix?.let { Text("  $it", color = MaterialTheme.colorScheme.primary) }
            }
            ShareBar(fraction, Modifier.padding(top = 6.dp))
        }
    }
}

/**
 * Day of week × hour heatmap. One hue (sequential, light → strong), 5 steps so they stay tellable;
 * empty hours are the plain card colour. Tap a cell for its amount; a legend explains the steps.
 */
@Composable
private fun WeekHourHeatmap(grid: List<List<Long>>, format: (Long) -> String) {
    val max = grid.maxOf { row -> row.maxOrNull() ?: 0L }
    if (max <= 0L) {
        Text(stringResource(R.string.no_expenses_period), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val names = java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT_STANDALONE, Locale.getDefault()) }
    val hue = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val steps = listOf(0.25f, 0.45f, 0.65f, 0.82f, 1f)
    fun step(v: Long): Int = if (v <= 0) -1 else ((v * steps.size - 1) / max).toInt().coerceIn(0, steps.size - 1)
    fun color(v: Long) = step(v).let { if (it < 0) empty else hue.copy(alpha = steps[it]) }
    var picked by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        grid.forEachIndexed { d, row ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(names[d], style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                row.forEachIndexed { h, v ->
                    androidx.compose.foundation.layout.Box(
                        Modifier.weight(1f).padding(horizontal = 1.dp).height(16.dp)
                            .background(color(v), androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                            .then(
                                if (picked == d to h) Modifier.border(1.5.dp, MaterialTheme.colorScheme.onSurface, androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                                else Modifier,
                            )
                            .clickable { picked = if (picked == d to h) null else d to h },
                    )
                }
            }
        }
        // Hour axis: 0, 6, 12, 18.
        Row(Modifier.padding(start = 32.dp)) {
            listOf("0", "6", "12", "18").forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            }
        }
        val p = picked
        if (p != null) {
            Text(
                "${names[p.first]} ${p.second}:00–${p.second + 1}:00 · " + format(grid[p.first][p.second]),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.privateAmount(),
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.heat_less), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                (listOf(empty) + steps.map { hue.copy(alpha = it) }).forEach {
                    androidx.compose.foundation.layout.Box(Modifier.width(14.dp).height(14.dp).background(it, androidx.compose.foundation.shape.RoundedCornerShape(3.dp)))
                }
                Text(stringResource(R.string.heat_more), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("  " + stringResource(R.string.heat_tap), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
