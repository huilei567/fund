package com.fundband.app.data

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

data class ProfitAmount(val date: LocalDate, val amount: BigDecimal)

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

/** 每日价差按当日生效的份额计算，现金调整按录入日期计入。 */
fun dailyProfit(holdings: List<HoldingRecord>, prices: List<ProfitPrice>): List<ProfitAmount> {
  val positions = holdings.sortedBy { it.date }
  val amounts = mutableMapOf<LocalDate, BigDecimal>()
  var position = 0
  var shares = BigDecimal.ZERO
  val sortedPrices = prices.filter { it.value.isFinite() && (it.perTenThousand || it.value > 0) }
    .associateBy { it.date }.values.sortedBy { it.date }
  for ((index, current) in sortedPrices.withIndex()) {
    val day = FundFormat.parseDate(current.date) ?: continue
    while (position < positions.size && positions[position].date <= current.date) {
      shares = positions[position++].shares.toBigDecimalOrNull() ?: BigDecimal.ZERO
    }
    if (shares.signum() == 0) continue
    val value = BigDecimal.valueOf(current.value)
    val difference = if (current.perTenThousand) {
      value.movePointLeft(4)
    } else {
      val previous = sortedPrices.getOrNull(index - 1)?.takeUnless { it.perTenThousand } ?: continue
      value - BigDecimal.valueOf(previous.value)
    }
    amounts[day] = difference * shares
  }
  for (holding in positions) {
    val cash = holding.cash.toBigDecimalOrNull() ?: continue
    val day = FundFormat.parseDate(holding.date) ?: continue
    if (cash.signum() != 0) amounts.merge(day, cash, BigDecimal::add)
  }
  return amounts.entries.sortedByDescending { it.key }.map { (date, amount) -> ProfitAmount(date, amount) }
}

fun groupProfit(daily: List<ProfitAmount>, period: ProfitPeriod): List<ProfitAmount> =
  daily.groupBy { period.start(it.date) }.entries.sortedByDescending { it.key }.map { (date, rows) ->
    ProfitAmount(date, rows.fold(BigDecimal.ZERO) { sum, row -> sum + row.amount })
  }

fun formatProfit(amount: BigDecimal): String {
  val rounded = amount.setScale(2, RoundingMode.HALF_UP)
  val prefix = if (rounded.signum() > 0) "+" else ""
  return "$prefix${rounded.toPlainString()} 元"
}
