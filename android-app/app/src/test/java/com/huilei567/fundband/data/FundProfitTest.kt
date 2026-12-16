package com.huilei567.fundband.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class FundProfitTest {
  @Test
  fun `portfolio totals add the displayed cents of each fund on each day`() {
    val date = LocalDate.parse("2026-12-14")
    val rows = listOf("16.134", "20.974", "42.583788").map { ProfitAmount(date, it.toBigDecimal()) }
    val perFund = rows.mapIndexed { index, row -> index.toString() to listOf(row) }.toMap()
    assertEquals("+79.68 元", formatProfit(combineDaily(perFund).single().amount))
    assertEquals("+79.68 元", formatProfit(groupProfit(rows, ProfitPeriod.Day).single().amount))
    val losses = rows.map { ProfitAmount(date.plusDays(1), -it.amount) }
    assertEquals("-79.68 元", formatProfit(groupProfit(losses, ProfitPeriod.Day).single().amount))
    for (period in listOf(ProfitPeriod.Week, ProfitPeriod.Month, ProfitPeriod.Year)) {
      val next = ProfitAmount(date.plusDays(1), "-0.005".toBigDecimal())
      assertEquals("+79.67 元", formatProfit(groupProfit(rows + next, period).single().amount))
    }
  }

  @Test
  fun `subcent gains still contribute to the portfolio return rate`() {
    val date = LocalDate.parse("2026-12-14")
    val tiny = ProfitAmount(date, "0.004".toBigDecimal(), "0.4".toBigDecimal())
    val result = combineDaily(mapOf("fund" to listOf(tiny))).single()
    assertEquals("0.00 元", formatProfit(result.amount))
    assertEquals(0.4, result.percent!!.toDouble(), 0.0001)
  }

  @Test
  fun `only open end QDII shifts price gains across holidays and months using original shares`() {
    val fund = SelectedFund("018044.OF", "我的定投", FundKind.OpenEnd, isQdii = true)
    val prices = listOf(ProfitPrice("2026-09-29", 1.0), ProfitPrice("2026-09-30", 1.1))
    val calendar = TradingCalendar((1..7).associate { "2026-10-0$it" to false })
    val state = FundAppState(
      tradingCalendar = calendar,
      holdings = mapOf(fund.code to listOf(HoldingRecord("2026-09-30", "100", "-1"), HoldingRecord("2026-10-08", "200"))),
      profitHistory = mapOf(fund.code to ProfitHistory("2026-09-29", prices, 0)),
    )
    val daily = state.dailyProfit(fund)
    assertEquals(listOf("2026-10-08", "2026-09-30"), daily.map { it.date.toString() })
    assertEquals(listOf("+10.00 元", "-1.00 元"), daily.map { formatProfit(it.amount) })
    assertEquals(10.0, daily.first().percent!!.toDouble(), 0.0001)
    assertEquals(listOf("2026-10-01", "2026-09-01"), groupProfit(daily, ProfitPeriod.Month).map { it.date.toString() })
    for (other in listOf(fund.copy(isQdii = false), fund.copy(isQdii = null), fund.copy(kind = FundKind.Etf))) {
      val original = state.dailyProfit(other).single()
      assertEquals("2026-09-30", original.date.toString())
      assertEquals("+9.00 元", formatProfit(original.amount))
    }
  }

  @Test
  fun `multiple gains on one publication day combine with cash without dropping amounts`() {
    val prices = listOf(ProfitPrice("2026-12-09", 1.0), ProfitPrice("2026-12-10", 1.1), ProfitPrice("2026-12-11", 1.3))
    val holdings = listOf(HoldingRecord("2026-12-10", "100"), HoldingRecord("2026-12-14", "0", "1"))
    val calendar = TradingCalendar(mapOf("2026-12-11" to false))
    val result = dailyProfit(holdings, prices, calendar).single()
    assertEquals("2026-12-14", result.date.toString())
    assertEquals("+31.00 元", formatProfit(result.amount))
    assertNull(result.percent)
  }

  @Test
  fun `each date uses the shares in effect and clearing a position keeps earlier gains`() {
    val holdings = listOf(
      HoldingRecord("2026-12-02", "100.25"),
      HoldingRecord("2026-12-03", "200", "-1.25"),
      HoldingRecord("2026-12-04", "0"),
    )
    val prices = listOf(
      ProfitPrice("2026-11-30", 0.8),
      ProfitPrice("2026-12-01", 1.0),
      ProfitPrice("2026-12-02", 1.1),
      ProfitPrice("2026-12-03", 1.08),
      ProfitPrice("2026-12-04", 1.20),
    ).reversed()

    val daily = dailyProfit(holdings, prices)
    assertEquals(listOf("2026-12-03", "2026-12-02"), daily.map { it.date.toString() })
    assertEquals(listOf("-5.25 元", "+10.03 元"), daily.map { formatProfit(it.amount) })
    assertEquals("+4.78 元", formatProfit(groupProfit(daily, ProfitPeriod.Month).single().amount))
  }

  @Test
  fun `money fund uses reported income per ten thousand shares on each date`() {
    val holdings = listOf(HoldingRecord("2026-12-05", "15000", "0.16"))
    val prices = listOf(
      ProfitPrice("2026-12-05", 0.2, perTenThousand = true),
      ProfitPrice("2026-12-06", -0.4, perTenThousand = true),
    )
    assertEquals(listOf("-0.60 元", "+0.46 元"), dailyProfit(holdings, prices).map { formatProfit(it.amount) })
  }

  @Test
  fun `cash receipts can be recorded on dates without prices`() {
    val result = dailyProfit(listOf(HoldingRecord("2026-12-06", "0", "18.50")), emptyList()).single()
    assertEquals(LocalDate.parse("2026-12-06"), result.date)
    assertEquals("+18.50 元", formatProfit(result.amount))
  }

  @Test
  fun `calendar buckets sum funds and weeks start on Monday even across a year boundary`() {
    val daily = listOf(
      ProfitAmount(LocalDate.parse("2026-12-30"), "-2.00".toBigDecimal()),
      ProfitAmount(LocalDate.parse("2026-12-30"), "4.00".toBigDecimal()),
      ProfitAmount(LocalDate.parse("2027-01-03"), "3.00".toBigDecimal()),
      ProfitAmount(LocalDate.parse("2027-01-04"), "5.00".toBigDecimal()),
    )
    assertEquals(listOf("2027-01-04", "2026-12-28"), groupProfit(daily, ProfitPeriod.Week).map { it.date.toString() })
    assertEquals(listOf("+5.00 元", "+5.00 元"), groupProfit(daily, ProfitPeriod.Week).map { formatProfit(it.amount) })
    assertEquals(listOf("+8.00 元", "+2.00 元"), groupProfit(daily, ProfitPeriod.Year).map { formatProfit(it.amount) })
    assertEquals(listOf("+8.00 元", "+2.00 元"), groupProfit(daily, ProfitPeriod.Month).map { formatProfit(it.amount) })
    assertEquals(listOf("+5.00 元", "+3.00 元", "+2.00 元"), groupProfit(daily, ProfitPeriod.Day).map { formatProfit(it.amount) })
  }

  @Test
  fun `holding form rejects negative shares invalid dates and non monetary adjustments`() {
    val today = LocalDate.parse("2026-12-07")
    assertNull(validateHolding("2026-12-01", "100.125", "-2.25", today))
    assertNull(validateHolding("2026-12-07", "0", "", today))
    assertNotNull(validateHolding("2026-12-08", "100", "", today))
    assertNotNull(validateHolding("2026-02-30", "100", "", today))
    assertNotNull(validateHolding("2026-12-07", "-1", "", today))
    assertNotNull(validateHolding("2026-12-07", "1.0000001", "", today))
    assertNotNull(validateHolding("2026-12-07", "10", "0.123", today))
    assertNotNull(validateHolding("2026-12-07", "10", "NaN", today))
  }
}
