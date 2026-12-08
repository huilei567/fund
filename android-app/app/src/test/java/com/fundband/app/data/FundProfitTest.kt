package com.fundband.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class FundProfitTest {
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
