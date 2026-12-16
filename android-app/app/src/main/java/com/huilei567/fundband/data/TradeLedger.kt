package com.huilei567.fundband.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/**
 * 一笔交易流水。分批买入、卖出、分红和费用都记成流水，
 * 持仓份额由流水累加得出，不再需要手工维护「某天起持有多少份」。
 *
 * `shares` 为空时按 `amount / nav` 折算；`nav` 为空时取该日（或之前最近一日）的净值。
 */
@Serializable
data class TradeRecord(
  val id: String,
  val date: String,
  val kind: TradeKind = TradeKind.Buy,
  val amount: String = "0",
  val shares: String = "",
  val nav: String = "",
)

@Serializable
enum class TradeKind {
  @SerialName("buy") Buy,
  @SerialName("sell") Sell,
  @SerialName("dividend") Dividend,
  @SerialName("fee") Fee;

  val label: String
    get() = when (this) {
      Buy -> "买入"
      Sell -> "卖出"
      Dividend -> "分红"
      Fee -> "费用"
    }

  val isShareChanging: Boolean get() = this == Buy || this == Sell
}

/** 定投计划：按周或按月自动生成买入流水，份额同样按当日净值折算。 */
@Serializable
data class DcaPlan(
  val id: String,
  val amount: String,
  val freq: DcaFreq = DcaFreq.Monthly,
  val dayOfMonth: Int = 1,
  val dayOfWeek: Int = 1,
  val startDate: String,
  val endDate: String? = null,
  val enabled: Boolean = true,
) {
  val summary: String
    get() = when (freq) {
      DcaFreq.Weekly -> "每周${weekdayLabel(dayOfWeek)} 投 $amount 元"
      DcaFreq.Monthly -> "每月 $dayOfMonth 日投 $amount 元"
    }
}

@Serializable
enum class DcaFreq {
  @SerialName("weekly") Weekly,
  @SerialName("monthly") Monthly;

  val label: String get() = if (this == Weekly) "每周" else "每月"
}

fun weekdayLabel(day: Int): String =
  when (day) {
    1 -> "一"
    2 -> "二"
    3 -> "三"
    4 -> "四"
    5 -> "五"
    6 -> "六"
    else -> "日"
  }

private val amountPattern = Regex("""\d{1,12}(?:\.\d{1,2})?""")
private val sharesPattern = Regex("""\d{1,12}(?:\.\d{1,6})?""")
private val navPattern = Regex("""\d{1,6}(?:\.\d{1,6})?""")
private val firstMarketDate = LocalDate.of(1990, 12, 19)

fun validateTrade(
  date: String,
  kind: TradeKind,
  amount: String,
  shares: String,
  nav: String,
  today: LocalDate,
): String? {
  val effective = FundFormat.parseDate(date.trim())
  val amountValue = amount.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
  val sharesValue = shares.trim().takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()
  return when {
    effective == null || effective !in firstMarketDate..today -> "请输入有效成交日期（YYYY-MM-DD）"
    amount.trim().isNotEmpty() && !amountPattern.matches(amount.trim()) -> "金额最多 2 位小数"
    shares.trim().isNotEmpty() && !sharesPattern.matches(shares.trim()) -> "份额最多 6 位小数"
    nav.trim().isNotEmpty() && !navPattern.matches(nav.trim()) -> "净值最多 6 位小数"
    kind.isShareChanging && amountValue.signum() <= 0 && (sharesValue == null || sharesValue.signum() <= 0) ->
      "买入/卖出请填写金额或份额"
    kind == TradeKind.Dividend && amountValue.signum() <= 0 -> "请填写分红金额"
    kind == TradeKind.Fee && amountValue.signum() <= 0 -> "请填写费用金额"
    else -> null
  }
}

fun validateDcaPlan(amount: String, startDate: String, endDate: String, today: LocalDate): String? {
  val start = FundFormat.parseDate(startDate.trim())
  val end = endDate.trim().takeIf { it.isNotEmpty() }?.let(FundFormat::parseDate)
  return when {
    !amountPattern.matches(amount.trim()) || (amount.trim().toBigDecimalOrNull()?.signum() ?: 0) <= 0 ->
      "请填写每期金额，最多 2 位小数"
    start == null || start !in firstMarketDate..today -> "请输入有效的开始日期"
    endDate.trim().isNotEmpty() && end == null -> "请输入有效的结束日期（可留空）"
    end != null && end.isBefore(start) -> "结束日期不能早于开始日期"
    else -> null
  }
}

/** 把定投计划展开成从开始日到今天的买入流水，id 固定，重复展开不会产生重复流水。 */
fun expandDca(plan: DcaPlan, today: LocalDate): List<TradeRecord> {
  if (!plan.enabled) return emptyList()
  val start = FundFormat.parseDate(plan.startDate) ?: return emptyList()
  val end = minOf(plan.endDate?.let(FundFormat::parseDate) ?: today, today)
  if (end.isBefore(start)) return emptyList()
  val dates = mutableListOf<LocalDate>()
  when (plan.freq) {
    DcaFreq.Weekly -> {
      var cursor = start.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(plan.dayOfWeek.coerceIn(1, 7))))
      while (!cursor.isAfter(end)) {
        dates += cursor
        cursor = cursor.plusWeeks(1)
      }
    }
    DcaFreq.Monthly -> {
      var month = YearMonth.from(start)
      while (true) {
        val day = plan.dayOfMonth.coerceIn(1, month.lengthOfMonth())
        val cursor = month.atDay(day)
        if (cursor.isAfter(end)) break
        if (!cursor.isBefore(start)) dates += cursor
        month = month.plusMonths(1)
      }
    }
  }
  return dates.map { day ->
    TradeRecord(id = "dca:${plan.id}:$day", date = day.toString(), kind = TradeKind.Buy, amount = plan.amount)
  }
}

/**
 * 流水 → 每日持仓。只输出份额或现金发生变化的日期，`dailyProfit` 会沿用最近一条记录。
 */
fun buildHoldings(trades: List<TradeRecord>, prices: List<ProfitPrice>): List<HoldingRecord> {
  val sortedPrices = prices
    .filter { it.value.isFinite() && (it.perTenThousand || it.value > 0) }
    .sortedBy { it.date }
  fun priceOn(date: String): BigDecimal? =
    sortedPrices.lastOrNull { it.date <= date }?.let { BigDecimal.valueOf(it.value) }

  var shares = BigDecimal.ZERO
  val result = LinkedHashMap<String, HoldingRecord>()
  for (trade in trades.sortedWith(compareBy({ it.date }, { it.id }))) {
    var cash = result[trade.date]?.cash?.toBigDecimal() ?: BigDecimal.ZERO
    val amount = trade.amount.toBigDecimalOrNull() ?: BigDecimal.ZERO
    val explicitShares = trade.shares.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
    val nav = trade.nav.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: priceOn(trade.date)
    val delta = explicitShares
      ?: nav?.takeIf { it.signum() > 0 }?.let { amount.divide(it, 4, RoundingMode.HALF_UP) }
      ?: BigDecimal.ZERO
    when (trade.kind) {
      TradeKind.Buy -> shares += delta
      TradeKind.Sell -> shares = (shares - delta).coerceAtLeast(BigDecimal.ZERO)
      TradeKind.Dividend -> cash += amount
      TradeKind.Fee -> cash -= amount.abs()
    }
    result[trade.date] = HoldingRecord(
      date = trade.date,
      shares = shares.stripTrailingZeros().toPlainString(),
      cash = cash.stripTrailingZeros().toPlainString(),
    )
  }
  return result.values.toList()
}

/** 旧版本的「份额快照」转换成流水，保证升级后历史收益不变。 */
fun migrateHoldingsToTrades(holdings: List<HoldingRecord>): List<TradeRecord> {
  var previous = BigDecimal.ZERO
  return holdings.sortedBy { it.date }.flatMap { record ->
    val list = mutableListOf<TradeRecord>()
    val shares = record.shares.toBigDecimalOrNull() ?: BigDecimal.ZERO
    val delta = shares - previous
    previous = shares
    if (delta.signum() != 0) {
      list += TradeRecord(
        id = "legacy-shares:${record.date}",
        date = record.date,
        kind = if (delta.signum() > 0) TradeKind.Buy else TradeKind.Sell,
        shares = delta.abs().stripTrailingZeros().toPlainString(),
      )
    }
    val cash = record.cash.toBigDecimalOrNull() ?: BigDecimal.ZERO
    if (cash.signum() != 0) {
      list += TradeRecord(
        id = "legacy-cash:${record.date}",
        date = record.date,
        kind = if (cash.signum() > 0) TradeKind.Dividend else TradeKind.Fee,
        amount = cash.abs().stripTrailingZeros().toPlainString(),
      )
    }
    list
  }
}

/** 当前持仓份额与成本参考：份额取最后一条持仓记录，成本按买入金额合计。 */
fun currentShares(holdings: List<HoldingRecord>): BigDecimal =
  holdings.lastOrNull()?.shares?.toBigDecimalOrNull() ?: BigDecimal.ZERO
