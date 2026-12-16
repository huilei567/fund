package com.huilei567.fundband.ui

import com.huilei567.fundband.data.ProfitAmount
import com.huilei567.fundband.data.ProfitPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class ProfitChartTest {
  @Test
  fun `chart pages show newest amounts first and order bars left to right by date`() {
    val latest = LocalDate.parse("2026-12-07")
    val rows = (0L..20L).map { ProfitAmount(latest.minusDays(it), BigDecimal.valueOf(it)) }
    val recent = profitChartPage(rows, 0)
    val earlier = profitChartPage(rows, 1)

    assertEquals(latest.minusDays(9), recent.first().date)
    assertEquals(latest, recent.last().date)
    assertEquals(latest.minusDays(10), earlier.last().date)
    assertEquals(rows.takeLast(1), profitChartPage(rows, 99))
    assertEquals(recent, profitChartPage(rows, -1))
    assertTrue(profitChartPage(emptyList(), 0).isEmpty())
  }

  @Test
  fun `signed amounts use the appropriate side of a shared zero line`() {
    val gain = BigDecimal("24.50")
    val loss = BigDecimal("-12.25")
    val scale = ProfitChartScale(listOf(gain, loss))

    assertEquals(0f, scale.y(gain), 0f)
    assertEquals(.5f, scale.y(BigDecimal.ZERO), 0f)
    assertEquals(.75f, scale.y(loss), 0f)
    assertEquals(1f, ProfitChartScale(listOf(gain)).y(BigDecimal.ZERO), 0f)
    assertEquals(0f, ProfitChartScale(listOf(loss)).y(BigDecimal.ZERO), 0f)
  }

  @Test
  fun `sub cent values display consistently with precise amount labels`() {
    val subCent = BigDecimal("0.004")
    val scale = ProfitChartScale(listOf(subCent, subCent.negate()))

    assertEquals(0, scale.upper.signum())
    assertEquals(0, scale.lower.signum())
    assertEquals(.5f, scale.y(subCent), 0f)
    assertEquals(.5f, scale.y(subCent.negate()), 0f)
  }

  @Test
  fun `chart selection and list show the full date range for a cross year week`() {
    assertEquals("2026-12-28 至 2027-01-03", ProfitPeriod.Week.dateLabel(LocalDate.parse("2026-12-28")))
  }
}
