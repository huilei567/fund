package com.huilei567.fundband.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huilei567.fundband.data.FundAppState
import com.huilei567.fundband.data.HoldingRecord
import com.huilei567.fundband.data.ProfitAmount
import com.huilei567.fundband.data.ProfitPeriod
import com.huilei567.fundband.data.SelectedFund
import com.huilei567.fundband.data.combineDaily
import com.huilei567.fundband.data.dailyProfit
import com.huilei567.fundband.data.formatProfit
import com.huilei567.fundband.data.groupProfit
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

private val CALENDAR_WEEKDAYS = listOf("日", "一", "二", "三", "四", "五", "六")

/** 支付宝的顺序是 日 → 周 → 月 → 年，跟 enum 的声明顺序相反 */
private val PERIOD_ORDER = listOf(ProfitPeriod.Day, ProfitPeriod.Week, ProfitPeriod.Month, ProfitPeriod.Year)

@Composable
fun ProfitScreen(state: FundAppState, onRefresh: (Set<String>) -> Unit, onSettings: () -> Unit, onOpenDetail: (String) -> Unit) {
  var period by rememberSaveable { mutableStateOf(ProfitPeriod.Day) }
  var selectedCodes by rememberSaveable { mutableStateOf(emptyList<String>()) }
  var anchorKey by rememberSaveable { mutableStateOf("") }
  var bucketKey by rememberSaveable { mutableStateOf<String?>(null) }
  var chartMode by rememberSaveable { mutableStateOf(false) }
  var percentMode by rememberSaveable { mutableStateOf(false) }
  var sortAsc by rememberSaveable { mutableStateOf(true) }
  val today = remember { LocalDate.now() }
  val muted = MaterialTheme.colorScheme.onSurfaceVariant
  val funds = state.entries.map { it.fund }.filter { state.holdings[it.code].orEmpty().isNotEmpty() }
  val selected = funds.filter { it.code in selectedCodes }
  val activeFunds = selected.ifEmpty { funds }
  val daily = remember(activeFunds, state.holdings, state.profitHistory, state.tradingCalendar) {
    activeFunds.associate { fund -> fund.code to state.dailyProfit(fund) }
  }
  val rows = remember(daily, period) {
    if (period == ProfitPeriod.Day) combineDaily(daily) else groupProfit(daily.values.flatten(), period)
  }
  val perFund = remember(daily, period) { daily.mapValues { (_, items) -> groupProfit(items, period) } }
  val bucketTotals = remember(rows) { rows.associate { it.date to it.amount } }
  val perFundBucket = remember(perFund) {
    perFund.mapValues { (_, items) -> items.associate { it.date to it.amount } }
  }
  val bucketPercents = remember(rows) { rows.associate { it.date to it.percent } }
  val lifetimeTotal = remember(perFund) {
    perFund.values.flatten().fold(BigDecimal.ZERO) { sum, item -> sum + item.amount }
  }
  val anchor = remember(anchorKey) {
    anchorKey.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
  }
  val calendar = remember(period, anchor, today, bucketTotals, bucketPercents) {
    buildCalendarView(period, anchor, today, bucketTotals, bucketPercents)
  }
  val shiftCalendar: (Int) -> Unit = { delta ->
    anchorKey =
      when (period) {
        ProfitPeriod.Day, ProfitPeriod.Week ->
          YearMonth.from(anchor).plusMonths(delta.toLong()).atDay(1).toString()
        ProfitPeriod.Month ->
          LocalDate.of(anchor.year + delta, 1, 1).toString()
        ProfitPeriod.Year ->
          LocalDate.of(anchor.year + delta * YEAR_WINDOW, 1, 1).toString()
      }
  }
  // 切换周期时把选中区间归一到当前粒度的起点（日→当天，周→周一，月→1 号，年→1 月 1 日）
  val selectedKey = bucketKey
    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    ?.let { period.start(it) }
  val percentActive = percentMode && period == ProfitPeriod.Day
  // 没点选时默认落在最近一个有数据的区间，跟支付宝一致
  val detailKey = selectedKey ?: calendar.buckets.lastOrNull { it.enabled && it.amount != null }?.key
  val detailRows = remember(detailKey, perFundBucket, sortAsc, activeFunds) {
    if (detailKey == null) {
      emptyList()
    } else {
      val list = activeFunds.mapNotNull { fund ->
        perFundBucket[fund.code]?.get(detailKey)?.let { fund.name to it }
      }
      if (sortAsc) list.sortedBy { it.second } else list.sortedByDescending { it.second }
    }
  }
  val loading = activeFunds.any { it.code in state.profitLoading }
  val errors = activeFunds.any { it.code in state.profitErrors }
  val incomplete = activeFunds.any { state.profitHistory[it.code] == null }

  Column(Modifier.fillMaxWidth()) {
    HomeHeader("收益明细", { onRefresh(activeFunds.map { it.code }.toSet()) }, onSettings, refreshEnabled = funds.isNotEmpty() && !loading)
    if (funds.isEmpty()) {
      Text("在基金详情录入持有份额和生效日期后，即可查看收益。", color = muted)
      return
    }
    ProfitFundFilter(
      funds = funds,
      selected = selected,
      onSelect = { selectedCodes = it },
      onOpenDetail = onOpenDetail,
      status = when {
        errors -> "部分行情获取失败，已保留可用数据"
        loading -> "正在更新历史行情"
        incomplete -> "部分历史行情尚未加载"
        else -> null
      },
    )
    Spacer(Modifier.height(10.dp))

    LazyColumn(contentPadding = PaddingValues(bottom = 92.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      item(key = "profit_panel") {
        GlassCard(Modifier.fillMaxWidth()) {
          Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
              Text("收益日历", fontSize = FundTokens.Type.SectionTitle, fontWeight = FontWeight.SemiBold)
              Spacer(Modifier.weight(1f))
              if (period != ProfitPeriod.Year) {
                Text(
                  plainAmount(calendar.total),
                  fontSize = FundTokens.Type.Supporting,
                  fontWeight = FontWeight.SemiBold,
                  color = changeColor(calendar.total.toDouble()),
                )
              }
            }

            Spacer(Modifier.height(10.dp))
            Row(
              Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              CalendarViewToggle(chartMode) { chartMode = it }
              SegmentedControl(
                options = PERIOD_ORDER.map { it.label },
                selectedIndex = PERIOD_ORDER.indexOf(period),
                onSelect = { period = PERIOD_ORDER[it] },
              )
              SegmentedControl(
                options = listOf("¥", "%"),
                selectedIndex = if (percentActive) 1 else 0,
                onSelect = { percentMode = it == 1 },
                // 收益率只在日视图有意义，其余粒度整体置灰
                enabled = period == ProfitPeriod.Day,
              )
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
              CalendarShiftButton(forward = false, enabled = true) { shiftCalendar(-1) }
              Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (period == ProfitPeriod.Year) {
                  YearCapsule(lifetimeTotal)
                } else {
                  Text(calendar.title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
              }
              CalendarShiftButton(forward = true, enabled = calendar.canGoNext) { shiftCalendar(1) }
            }

            Spacer(Modifier.height(12.dp))
            if (chartMode) {
              if (rows.isEmpty()) {
                Text("暂无可计算的收益", color = muted)
              } else {
                ProfitChartBody(rows, period, activeFunds.map { it.code })
              }
            } else {
              ProfitGrid(
                buckets = calendar.buckets,
                columns = calendar.columns,
                selected = detailKey,
                percentMode = percentActive,
                onSelect = { key -> bucketKey = key.toString() },
                weekdayHeader = calendar.weekdayHeader,
              )
              if (period == ProfitPeriod.Year) {
                Spacer(Modifier.height(10.dp))
                Text(
                  "年视图按自然年统计，加和可能不等于账户累计收益",
                  Modifier.fillMaxWidth(),
                  fontSize = FundTokens.Type.Caption,
                  color = muted,
                  textAlign = TextAlign.Center,
                )
              }
            }
          }
        }
      }

      item(key = "profit_detail") {
        ProfitDetailCard(
          title = detailTitle(period),
          range = detailKey?.let { detailRange(period, it) }.orEmpty(),
          rows = detailRows,
          sortAsc = sortAsc,
          onToggleSort = { sortAsc = !sortAsc },
        )
      }
    }
  }
}

@Composable
private fun ProfitFundFilter(
  funds: List<SelectedFund>,
  selected: List<SelectedFund>,
  onSelect: (List<String>) -> Unit,
  onOpenDetail: (String) -> Unit,
  status: String?,
) {
  var expanded by remember { mutableStateOf(false) }
  BackHandler(enabled = expanded) { expanded = false }
  val single = selected.singleOrNull()
  val label = when {
    single != null -> single.name
    selected.isEmpty() || selected.size == funds.size -> "自选合计"
    else -> "已选 ${selected.size} 只基金"
  }
  val primary = MaterialTheme.colorScheme.primary
  GlassCard(Modifier.fillMaxWidth()) {
    Column {
      Row(
        Modifier.fillMaxWidth().clickable { expanded = !expanded }.height(44.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
          Text(
            label, Modifier.weight(1f, fill = false), color = primary, fontSize = FundTokens.Type.Body,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
          )
          Icon(
            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            if (expanded) "收起基金" else "展开基金", Modifier.size(19.dp), tint = primary,
          )
        }
        if (single != null && status == null) {
          TextButton(onClick = { onOpenDetail(single.code) }) { Text("管理份额记录", fontSize = FundTokens.Type.Supporting) }
        } else {
          Text(
            status ?: if (expanded) "点按基金可多选" else "按生效份额和现金调整计算",
            fontSize = FundTokens.Type.Supporting, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
          )
        }
      }
      if (expanded) {
        val codes = selected.map { it.code }
        FlowRow(
          Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FundChip(codes.isEmpty(), { onSelect(emptyList()) }, "全部")
          for (fund in funds) {
            val checked = fund.code in codes
            FundChip(
              selected = checked,
              onClick = { onSelect(if (checked) codes - fund.code else codes + fund.code) },
              label = fund.name,
            )
          }
        }
      }
    }
  }
}

/** 年视图顶部的累计胶囊：投资以来 + 总额，底色按盈亏取红/绿 */
@Composable
private fun YearCapsule(total: BigDecimal) {
  val tone =
    when (total.signum()) {
      1 -> fundUpColor()
      -1 -> fundDownColor()
      else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
  Column(
    Modifier
      .clip(RoundedCornerShape(10.dp))
      .background(tone)
      .padding(horizontal = 28.dp, vertical = 6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Text("投资以来", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Text(plainAmount(total), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
  }
}

@Composable
private fun ProfitDetailCard(
  title: String,
  range: String,
  rows: List<Pair<String, BigDecimal>>,
  sortAsc: Boolean,
  onToggleSort: () -> Unit,
) {
  val muted = MaterialTheme.colorScheme.onSurfaceVariant
  GlassCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = FundTokens.Type.SectionTitle, fontWeight = FontWeight.SemiBold)
        if (range.isNotEmpty()) {
          Spacer(Modifier.width(6.dp))
          Text(range, fontSize = FundTokens.Type.Supporting, color = muted)
        }
        Spacer(Modifier.weight(1f))
        Row(
          Modifier.clickable { onToggleSort() }.padding(vertical = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("盈亏排序", fontSize = FundTokens.Type.Supporting, color = muted)
          Icon(
            Icons.Filled.KeyboardArrowDown,
            contentDescription = if (sortAsc) "升序" else "降序",
            tint = muted,
            modifier = Modifier.size(15.dp),
          )
        }
      }
      if (rows.isEmpty()) {
        Text(
          "该区间无收益记录（非交易日或未持有）",
          Modifier.padding(vertical = 12.dp),
          fontSize = FundTokens.Type.Body,
          color = muted,
        )
      } else {
        rows.forEachIndexed { index, (name, amount) ->
          if (index > 0) ThinDivider()
          Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("基金", fontSize = FundTokens.Type.Body)
            Spacer(Modifier.width(6.dp))
            Box(Modifier.width(1.dp).height(12.dp).background(muted.copy(alpha = .45f)))
            Spacer(Modifier.width(6.dp))
            Text(
              name,
              Modifier.weight(1f),
              fontSize = FundTokens.Type.Body,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              plainAmount(amount),
              fontSize = FundTokens.Type.Body,
              fontWeight = FontWeight.SemiBold,
              color = changeColor(amount.toDouble()),
            )
          }
        }
      }
      Spacer(Modifier.height(4.dp))
      Text(
        "没有更多了~",
        Modifier.fillMaxWidth(),
        fontSize = FundTokens.Type.Supporting,
        color = muted,
        textAlign = TextAlign.Center,
      )
    }
  }
}

@Composable
internal fun HoldingCard(
  holdings: List<HoldingRecord>,
  latest: ProfitAmount?,
  today: String,
  loading: Boolean,
  failed: Boolean,
  onSave: (String, String, String) -> String?,
  onDelete: (String) -> Unit,
) {
  var editDate by rememberSaveable { mutableStateOf<String?>(null) }
  val current = holdings.lastOrNull()
  GlassCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(14.dp)) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
          current?.let { "持有 ${it.shares} 份" } ?: "持有份额",
          Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
        )
        TextButton(onClick = { editDate = "" }) { Text(if (current == null) "录入" else "调整份额") }
      }
      if (latest != null) {
        ProfitLine("${latest.date} 收益", latest)
      }
      if (latest == null || loading || failed) {
        Text(
          when {
            loading -> "正在获取历史行情"
            failed -> "行情获取失败，可在收益页重试"
            current == null -> "按生效日期记录份额，查看每日收益"
            else -> "暂无可计算的收益"
          },
          fontSize = FundTokens.Type.Supporting,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (holdings.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text("份额记录", fontSize = FundTokens.Type.Supporting, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (record in holdings.asReversed()) {
          Row(
            Modifier.fillMaxWidth().clickable { editDate = record.date }.padding(vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(record.date, Modifier.weight(1f), fontSize = FundTokens.Type.Body)
            val adjustment = record.cash.toBigDecimalOrNull()?.takeIf { it.signum() != 0 }
            Text(
              if (adjustment == null) "${record.shares} 份" else "${record.shares} 份 · ${formatProfit(adjustment)}",
              fontSize = FundTokens.Type.Body,
            )
          }
        }
      }
    }
  }

  editDate?.let { initialDate ->
    val existing = holdings.firstOrNull { it.date == initialDate }
    var date by rememberSaveable(initialDate) { mutableStateOf(initialDate.ifEmpty { today }) }
    var shares by rememberSaveable(initialDate) { mutableStateOf(existing?.shares ?: current?.shares.orEmpty()) }
    var cash by rememberSaveable(initialDate) { mutableStateOf(existing?.cash?.takeUnless { it == "0" }.orEmpty()) }
    var error by rememberSaveable(initialDate) { mutableStateOf<String?>(null) }
    AlertDialog(
      onDismissRequest = { editDate = null },
      title = { Text(if (existing == null) "录入持有份额" else "编辑份额记录") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = date,
            onValueChange = {
              date = it
              error = null
            },
            label = { Text("生效日期（YYYY-MM-DD）") }, readOnly = existing != null, singleLine = true,
          )
          OutlinedTextField(
            value = shares,
            onValueChange = {
              shares = it
              error = null
            },
            label = { Text("生效后的持有份额") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          )
          OutlinedTextField(
            value = cash,
            onValueChange = {
              cash = it
              error = null
            },
            label = { Text("现金调整（选填，元）") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          )
          Text("填写开始按该份额计收益的日期。分红填正数，费用填负数。", fontSize = FundTokens.Type.Supporting)
          error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
          if (existing != null) {
            TextButton(onClick = {
              onDelete(existing.date)
              editDate = null
            }) { Text("删除记录") }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = {
          error = if (existing == null && holdings.any { it.date == date.trim() }) {
            "该日期已有记录，请点击原记录编辑"
          } else onSave(date, shares, cash)
          if (error == null) editDate = null
        }) { Text("保存") }
      },
      dismissButton = { TextButton(onClick = { editDate = null }) { Text("取消") } },
    )
  }
}

@Composable
private fun ProfitLine(label: String, profit: ProfitAmount, modifier: Modifier = Modifier) {
  Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), fontSize = FundTokens.Type.Body)
    Text(formatProfit(profit.amount), fontWeight = FontWeight.SemiBold, color = changeColor(profit.amount.toDouble()))
  }
}

private const val YEAR_WINDOW = 9

/** 日历当前的显示方案：标题、合计、格子、列数、翻页能力都由周期决定 */
private data class CalendarView(
  val title: String,
  val total: BigDecimal,
  val buckets: List<CalendarBucket>,
  val columns: Int,
  val canGoNext: Boolean,
  val weekdayHeader: List<String>?,
)

private fun sumBuckets(buckets: List<CalendarBucket>): BigDecimal =
  buckets.fold(BigDecimal.ZERO) { sum, bucket -> sum + (bucket.amount ?: BigDecimal.ZERO) }

private fun buildCalendarView(
  period: ProfitPeriod,
  anchor: LocalDate,
  today: LocalDate,
  totals: Map<LocalDate, BigDecimal>,
  percents: Map<LocalDate, BigDecimal?>,
): CalendarView {
  val thisMonth = YearMonth.from(today)
  val month = YearMonth.from(anchor)

  return when (period) {
    ProfitPeriod.Day -> {
      // 画满整月（跟支付宝一致），未来日期置灰不可点，不显示数值
      val leading = month.atDay(1).dayOfWeek.value % 7
      val buckets = buildList {
        repeat(leading) { add(CalendarBucket(month.atDay(1), "", null, enabled = false)) }
        for (day in 1..month.lengthOfMonth()) {
          val date = month.atDay(day)
          val future = date.isAfter(today)
          add(
            CalendarBucket(
              key = date,
              label = if (date == today) "今" else day.toString(),
              amount = if (future) null else totals[date],
              percent = percents[date],
              enabled = !future,
              isToday = date == today,
              isFuture = future,
            ),
          )
        }
      }
      CalendarView(
        title = "${month.year}年${month.monthValue}月",
        total = sumBuckets(buckets),
        buckets = buckets,
        columns = 7,
        canGoNext = month.isBefore(thisMonth),
        weekdayHeader = CALENDAR_WEEKDAYS,
      )
    }

    ProfitPeriod.Week -> {
      val end = month.atDay(month.lengthOfMonth())
      val currentWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
      val buckets = mutableListOf<CalendarBucket>()
      var monday = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
      while (!monday.isAfter(end)) {
        val sunday = monday.plusDays(6)
        val future = monday.isAfter(today)
        buckets += CalendarBucket(
          key = monday,
          label =
            if (monday == currentWeek) {
              "本周"
            } else {
              "${monday.monthValue}.${two(monday.dayOfMonth)}-${sunday.monthValue}.${two(sunday.dayOfMonth)}"
            },
          amount = if (future) null else totals[monday],
          enabled = !future,
          isToday = monday == currentWeek,
          isFuture = future,
        )
        monday = monday.plusWeeks(1)
      }
      CalendarView(
        title = "${month.year}年${month.monthValue}月",
        total = sumBuckets(buckets),
        buckets = buckets,
        columns = 3,
        canGoNext = month.isBefore(thisMonth),
        weekdayHeader = null,
      )
    }

    ProfitPeriod.Month -> {
      val year = anchor.year
      val buckets = (1..12).map { m ->
        val date = LocalDate.of(year, m, 1)
        val current = date == thisMonth.atDay(1)
        CalendarBucket(date, if (current) "本月" else "${m}月", totals[date], isToday = current)
      }
      CalendarView(
        title = "${year}年",
        total = sumBuckets(buckets),
        buckets = buckets,
        columns = 4,
        canGoNext = year < today.year,
        weekdayHeader = null,
      )
    }

    ProfitPeriod.Year -> {
      val endYear = minOf(anchor.year, today.year)
      val startYear = endYear - (YEAR_WINDOW - 1)
      val buckets = (startYear..endYear).map { y ->
        val date = LocalDate.of(y, 1, 1)
        val current = y == today.year
        CalendarBucket(date, if (current) "本年" else "${y}年", totals[date], isToday = current)
      }
      CalendarView(
        title = "$startYear-$endYear",
        total = sumBuckets(buckets),
        buckets = buckets,
        columns = 3,
        canGoNext = endYear < today.year,
        weekdayHeader = null,
      )
    }
  }
}

private fun detailTitle(period: ProfitPeriod): String = when (period) {
  ProfitPeriod.Day -> "当日收益明细"
  ProfitPeriod.Week -> "当周收益明细"
  ProfitPeriod.Month -> "当月收益明细"
  ProfitPeriod.Year -> "收益明细"
}

private fun detailRange(period: ProfitPeriod, key: LocalDate): String = when (period) {
  ProfitPeriod.Day -> "${key.year}.${two(key.monthValue)}.${two(key.dayOfMonth)}"
  ProfitPeriod.Week -> {
    val sunday = key.plusDays(6)
    "${two(key.monthValue)}.${two(key.dayOfMonth)}-${two(sunday.monthValue)}.${two(sunday.dayOfMonth)}"
  }
  ProfitPeriod.Month -> "${key.year}.${two(key.monthValue)}"
  ProfitPeriod.Year -> "投资以来"
}

private fun plainAmount(amount: BigDecimal): String {
  val rounded = amount.setScale(2, RoundingMode.HALF_UP)
  return (if (rounded.signum() > 0) "+" else "") + rounded.toPlainString()
}

private fun two(value: Int): String = value.toString().padStart(2, '0')
