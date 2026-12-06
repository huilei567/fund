package com.fundband.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FundCalculationsTest {
  private val day1 = LocalDate.of(2026, 12, 2)
  private val day2 = LocalDate.of(2026, 12, 3)
  private val day3 = LocalDate.of(2026, 12, 4)

  @Test
  fun `same nav date keeps the latest announcement`() {
    val rows =
      listOf(
        NavRow(day3, day3, 1.10, 1.20),
        NavRow(day3, day3.plusDays(1), 1.12, 1.22),
      )
    val latest = NavCalculator.latest(rows)
    assertEquals(1.12, latest?.unitNav ?: 0.0, 0.000001)
  }

  @Test
  fun `change uses the two most recent distinct nav dates`() {
    val rows =
      listOf(
        NavRow(day2, day2, 1.0, 1.0),
        NavRow(day3, day3, 1.1, 1.1),
        NavRow(day1, day1, 0.9, 0.9),
      )
    val pct = NavCalculator.changePct(rows)
    assertEquals(10.0, pct ?: 0.0, 0.0001)
  }

  @Test
  fun `change is null when the previous adj nav is missing`() {
    val rows =
      listOf(
        NavRow(day2, day2, 1.0, null),
        NavRow(day3, day3, 1.1, 1.1),
      )
    assertNull(NavCalculator.changePct(rows))
  }

  @Test
  fun `record is pending when the target nav date has not been published`() {
    val rows = listOf(NavRow(day2, day2, 1.0, 1.0), NavRow(day1, day1, 0.99, 0.99))
    val record = NavCalculator.record(rows, expectedDate = day3, checkedAtMs = 1000L)
    assertEquals(QuoteStatus.Pending, record.status)
    assertEquals(day2.toString(), record.asOf)
    assertEquals(1.0, record.value ?: 0.0, 0.000001)
  }

  @Test
  fun `record is ok when the expected nav date is present`() {
    val rows = listOf(NavRow(day3, day3, 1.1, 1.1), NavRow(day2, day2, 1.0, 1.0))
    val record = NavCalculator.record(rows, expectedDate = day3, checkedAtMs = 1000L)
    assertEquals(QuoteStatus.Ok, record.status)
    assertEquals(10.0, record.changePct ?: 0.0, 0.0001)
  }

  @Test
  fun `etf change percent uses close over pre close`() {
    assertEquals(1.26, EtfCalculator.changePct(4.213, 4.1605) ?: 0.0, 0.01)
    assertNull(EtfCalculator.changePct(4.213, 0.0))
    assertNull(EtfCalculator.changePct(null, 4.0))
  }

  @Test
  fun `trade time becomes iso with shanghai offset`() {
    assertEquals("2026-12-04T15:00:00+08:00", EtfCalculator.asOfIso("2026-12-04 15:00:00"))
    assertNull(EtfCalculator.asOfIso(""))
    assertNull(EtfCalculator.asOfIso("not a time"))
  }

  @Test
  fun `etf record keeps value when pre close is unusable`() {
    val record = EtfCalculator.record(4.213, null, "2026-12-04 15:00:00", 2000L)
    assertEquals(QuoteStatus.Ok, record.status)
    assertEquals(4.213, record.value ?: 0.0, 0.000001)
    assertNull(record.changePct)
  }

  @Test
  fun `late response does not replace a newer quote`() {
    val newer = QuoteRecord(1.0, 1.0, "2026-12-04T15:00:00+08:00", 1L, QuoteStatus.Ok)
    val older = QuoteRecord(0.9, 0.5, "2026-12-04T14:00:00+08:00", 2L, QuoteStatus.Ok)
    assertTrue(!older.isNotOlderThan(newer))
    assertTrue(newer.isNotOlderThan(null))
  }

  @Test
  fun `percent formatting uses signed chinese conventions`() {
    assertEquals("+1.26%", FundFormat.changePct(1.261))
    assertEquals("−0.48%", FundFormat.changePct(-0.481))
    assertEquals("0.00%", FundFormat.changePct(0.0))
    assertEquals("--", FundFormat.changePct(null))
  }

  @Test
  fun `fund code validation accepts bare codes and adds the right suffix`() {
    assertNull(validateFundInput("510300.SH", "沪深300ETF"))
    assertNull(validateFundInput("240022", "", FundKind.OpenEnd))
    assertNull(validateFundInput("510300", "", FundKind.Etf))
    assertNull(validateFundInput("159915", "", FundKind.Etf))
    assertEquals("240022.OF", normalizeFundCode("240022", FundKind.OpenEnd))
    assertEquals("510300.SH", normalizeFundCode("510300", FundKind.Etf))
    assertEquals("159915.SZ", normalizeFundCode("159915", FundKind.Etf))
    assertEquals(FundKind.OpenEnd, inferFundKind("240022"))
    assertEquals(FundKind.Etf, inferFundKind("510300"))
    assertEquals("无法识别交易所，请补全 .SH 或 .SZ 后缀", validateFundInput("240022", "", FundKind.Etf))
  }
}
