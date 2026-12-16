package com.huilei567.fundband.data

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

@Serializable
data class HoldingRecord(val date: String, val shares: String, val cash: String = "0")

@Serializable
data class ProfitPrice(val date: String, val value: Double, val perTenThousand: Boolean = false)

@Serializable
data class ProfitHistory(val from: String, val prices: List<ProfitPrice>, val checkedAtMs: Long)

data class ProfitAmount(val date: LocalDate, val amount: BigDecimal, val percent: BigDecimal? = null)

enum class ProfitPeriod(val label: String) {
  Year("年"), Month("月"), Week("周"), Day("日");

  fun start(date: LocalDate): LocalDate = when (this) {
    Year -> date.withDayOfYear(1)
    Month -> date.withDayOfMonth(1)
    Week -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    Day -> date
  }
}

private val firstMarketDate = LocalDate.of(1990, 12, 19)
private val sharePattern = Regex("""\d{1,12}(?:\.\d{1,6})?""")
private val cashPattern = Regex("""[+-]?\d{1,12}(?:\.\d{1,2})?""")

fun validateHolding(date: String, shares: String, cash: String, today: LocalDate): String? {
  val effectiveDate = FundFormat.parseDate(date.trim())
  return when {
    effectiveDate == null || effectiveDate !in firstMarketDate..today -> "请输入有效生效日期（YYYY-MM-DD）"
    !sharePattern.matches(shares.trim()) -> "请输入非负份额，最多 6 位小数"
    cash.isNotBlank() && !cashPattern.matches(cash.trim()) -> "现金调整限 2 位小数，费用用负数"
    else -> null
  }
}

fun FundAppState.dailyProfit(fund: SelectedFund): List<ProfitAmount> =
  dailyProfit(
    holdings[fund.code].orEmpty(),
    profitHistory[fund.code]?.prices.orEmpty(),
    tradingCalendar.takeIf { fund.kind == FundKind.OpenEnd && fund.isQdii == true },
  )

/** 价差按净值日的份额计算。场外 QDII 以次交易日估算披露日，现金调整仍按录入日计入。 */
fun dailyProfit(
  holdings: List<HoldingRecord>,
  prices: List<ProfitPrice>,
  qdiiCalendar: TradingCalendar? = null,
): List<ProfitAmount> {
  val positions = holdings.sortedBy { it.date }
  val amounts = mutableMapOf<LocalDate, BigDecimal>()
  // 收益率 = 当日净值涨跌 / 前一日净值；万份收益和现金调整算不出，留空
  val percents = mutableMapOf<LocalDate, BigDecimal>()
  var position = 0
  var shares = BigDecimal.ZERO
  val sortedPrices = prices.filter { it.value.isFinite() && (it.perTenThousand || it.value > 0) }
    .associateBy { it.date }.values.sortedBy { it.date }
  for ((index, current) in sortedPrices.withIndex()) {
    val navDate = FundFormat.parseDate(current.date) ?: continue
    while (position < positions.size && positions[position].date <= current.date) {
      shares = positions[position++].shares.toBigDecimalOrNull() ?: BigDecimal.ZERO
    }
    if (shares.signum() == 0) continue
    val day = qdiiCalendar?.nextTradingDay(navDate) ?: navDate
    val value = BigDecimal.valueOf(current.value)
    val difference: BigDecimal
    if (current.perTenThousand) {
      difference = value.movePointLeft(4)
    } else {
      val previous = sortedPrices.getOrNull(index - 1)?.takeUnless { it.perTenThousand } ?: continue
      val previousValue = BigDecimal.valueOf(previous.value)
      difference = value - previousValue
      if (day in amounts) {
        percents.remove(day)
      } else if (previousValue.signum() > 0) {
        percents[day] = difference.divide(previousValue, 8, RoundingMode.HALF_UP).movePointRight(2)
      }
    }
    amounts.merge(day, difference * shares, BigDecimal::add)
  }
  for (holding in positions) {
    val cash = holding.cash.toBigDecimalOrNull() ?: continue
    val day = FundFormat.parseDate(holding.date) ?: continue
    if (cash.signum() != 0) {
      amounts.merge(day, cash, BigDecimal::add)
      percents.remove(day)
    }
  }
  return amounts.entries.sortedByDescending { it.key }
    .map { (date, amount) -> ProfitAmount(date, amount, percents[date]) }
}

// 每只基金的每日收益先四舍五入到分再合计，收益率仍用原始金额计算。
private fun List<ProfitAmount>.sumDisplayedAmounts(): BigDecimal =
  sumOf { it.amount.setScale(2, RoundingMode.HALF_UP) }

fun groupProfit(daily: List<ProfitAmount>, period: ProfitPeriod): List<ProfitAmount> =
  daily.groupBy { period.start(it.date) }.entries.sortedByDescending { it.key }.map { (date, rows) ->
    ProfitAmount(
      date,
      rows.sumDisplayedAmounts(),
      // 只有单日区间才谈得上收益率，跨日聚合后置空
      rows.singleOrNull()?.percent,
    )
  }

fun formatProfit(amount: BigDecimal): String {
  val rounded = amount.setScale(2, RoundingMode.HALF_UP)
  val prefix = if (rounded.signum() > 0) "+" else ""
  return "$prefix${rounded.toPlainString()} 元"
}

/**
 * 多只基金合并成一条按日序列。收益率按 Σ收益 / Σ前一日市值 加权，
 * 单只基金的前一日市值由 `收益 ÷ 收益率` 反推；任一只有收益的基金算不出收益率就整格置空。
 */
fun combineDaily(perFund: Map<String, List<ProfitAmount>>): List<ProfitAmount> {
  val byDate = mutableMapOf<LocalDate, MutableList<ProfitAmount>>()
  perFund.values.flatten().forEach { byDate.getOrPut(it.date) { mutableListOf() }.add(it) }
  return byDate.entries.sortedByDescending { it.key }.map { (date, rows) ->
    var amount = BigDecimal.ZERO
    var base = BigDecimal.ZERO
    var complete = true
    for (row in rows) {
      amount += row.amount
      val percent = row.percent
      if (percent == null || percent.signum() == 0) {
        if (row.amount.signum() != 0) complete = false
        continue
      }
      base += row.amount.divide(percent.movePointLeft(2), 8, RoundingMode.HALF_UP)
    }
    val percent =
      if (complete && base.signum() > 0) {
        amount.divide(base, 8, RoundingMode.HALF_UP).movePointRight(2)
      } else {
        null
      }
    ProfitAmount(date, rows.sumDisplayedAmounts(), percent)
  }
}

