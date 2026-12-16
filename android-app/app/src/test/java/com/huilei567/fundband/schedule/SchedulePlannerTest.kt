package com.huilei567.fundband.schedule

import com.huilei567.fundband.data.FundEntry
import com.huilei567.fundband.data.FundKind
import com.huilei567.fundband.data.QuoteRecord
import com.huilei567.fundband.data.QuoteStatus
import com.huilei567.fundband.data.SelectedFund
import com.huilei567.fundband.data.SHANGHAI_ZONE
import com.huilei567.fundband.data.TradingCalendar
import com.huilei567.fundband.data.UpdateMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class SchedulePlannerTest {
  private val friday = LocalDate.of(2026, 12, 4)
  private val saturday = LocalDate.of(2026, 12, 5)
  private val etf = SelectedFund("510300.SH", "沪深300ETF", FundKind.Etf)
  private val openEnd = SelectedFund("000001.OF", "华夏成长", FundKind.OpenEnd)
  private val calendar =
    TradingCalendar(
      days =
        mapOf(
          LocalDate.of(2026, 12, 3).toString() to true,
          friday.toString() to true,
          saturday.toString() to false,
        ),
    )

  private fun at(date: LocalDate, hour: Int, minute: Int): ZonedDateTime =
    date.atTime(hour, minute).atZone(SHANGHAI_ZONE)

  private fun plan(
    now: ZonedDateTime,
    funds: List<SelectedFund> = listOf(openEnd),
    entries: Map<String, FundEntry> = emptyMap(),
    mode: UpdateMode = UpdateMode.Daily,
    manual: Boolean = false,
    calendar: TradingCalendar = this.calendar,
  ) = SchedulePlanner.plan(now, mode, funds, entries, calendar, manual = manual)

  @Test
  fun `nav first check is due at 21 00 on a trading day`() {
    val targets = plan(at(friday, 21, 5))
    assertEquals(1, targets.size)
    assertEquals(QuoteKind.Nav, targets[0].kind)
    assertEquals("nav:2026-12-04@21:00", targets[0].slotKey)
    assertEquals(friday, targets[0].targetNavDate)
  }

  @Test
  fun `nav is not checked twice for the same slot`() {
    val entry =
      FundEntry(
        fund = openEnd,
        navAttemptSlot = "nav:2026-12-04@21:00",
        nav = QuoteRecord(1.0, 1.0, friday.toString(), 1L, QuoteStatus.Pending),
      )
    assertTrue(plan(at(friday, 21, 40), entries = mapOf(openEnd.code to entry)).isEmpty())
  }

  @Test
  fun `missing nav retries at 23 00 then next morning`() {
    val pending = FundEntry(fund = openEnd, navAttemptSlot = "nav:2026-12-04@21:00")
    val night = plan(at(friday, 23, 10), entries = mapOf(openEnd.code to pending))
    assertEquals("nav:2026-12-04@23:00", night.single().slotKey)
    assertEquals(friday, night.single().targetNavDate)

    val retried = pending.copy(navAttemptSlot = "nav:2026-12-04@23:00")
    val morning = plan(at(saturday, 9, 5), entries = mapOf(openEnd.code to retried))
    assertEquals("nav:2026-12-05@09:00", morning.single().slotKey)
    assertEquals(friday, morning.single().targetNavDate)
  }

  @Test
  fun `published nav clears the retries`() {
    val published =
      FundEntry(
        fund = openEnd,
        navAttemptSlot = "nav:2026-12-04@21:00",
        nav = QuoteRecord(1.0, 1.0, friday.toString(), 1L, QuoteStatus.Ok),
      )
    assertTrue(plan(at(friday, 23, 10), entries = mapOf(openEnd.code to published)).isEmpty())
  }

  @Test
  fun `weekends do not open a new nav slot`() {
    val published =
      FundEntry(
        fund = openEnd,
        navAttemptSlot = "nav:2026-12-04@21:00",
        nav = QuoteRecord(1.0, 1.0, friday.toString(), 1L, QuoteStatus.Ok),
      )
    assertTrue(plan(at(saturday, 21, 5), entries = mapOf(openEnd.code to published)).isEmpty())
  }

  @Test
  fun `etf hourly only runs for etf funds in that mode`() {
    val daily = plan(at(friday, 10, 35), funds = listOf(etf), mode = UpdateMode.Daily)
    assertTrue(daily.none { it.kind == QuoteKind.Etf })
    val hourly = plan(at(friday, 10, 35), funds = listOf(etf), mode = UpdateMode.EtfHourly)
    assertEquals("etf:2026-12-04@10:30", hourly.first { it.kind == QuoteKind.Etf }.slotKey)
  }

  @Test
  fun `etf after close only catches the 15 00 slot`() {
    val targets = plan(at(friday, 16, 10), funds = listOf(etf), mode = UpdateMode.EtfHourly)
    assertEquals("etf:2026-12-04@15:00", targets.first { it.kind == QuoteKind.Etf }.slotKey)
  }

  @Test
  fun `etf is paused when today is unknown in the calendar`() {
    val unknown = TradingCalendar(days = mapOf(friday.minusDays(1).toString() to true))
    val targets = plan(at(friday, 10, 35), funds = listOf(etf), mode = UpdateMode.EtfHourly, calendar = unknown)
    assertTrue(targets.none { it.kind == QuoteKind.Etf })
  }

  @Test
  fun `etf is skipped on a closed day`() {
    val targets = plan(at(saturday, 10, 35), funds = listOf(etf), mode = UpdateMode.EtfHourly)
    assertTrue(targets.none { it.kind == QuoteKind.Etf })
  }

  @Test
  fun `nav still checks on a weekday when the calendar is unknown`() {
    val unknown = TradingCalendar()
    val targets = plan(at(friday, 21, 5), calendar = unknown)
    assertEquals(QuoteKind.Nav, targets.single().kind)
  }

  @Test
  fun `manual check targets nav and etf regardless of slot`() {
    val targets =
      plan(
        at(friday, 10, 40),
        funds = listOf(etf),
        mode = UpdateMode.EtfHourly,
        manual = true,
      )
    assertEquals(listOf(QuoteKind.Nav, QuoteKind.Etf), targets.map { it.kind })
    assertTrue(targets.all { it.manual })
  }

  @Test
  fun `expected nav date before 21 00 is the previous trading day`() {
    assertEquals(friday.minusDays(1), SchedulePlanner.expectedNavDate(at(friday, 10, 0), calendar))
    assertEquals(friday, SchedulePlanner.expectedNavDate(at(saturday, 10, 0), calendar))
    assertEquals(friday, SchedulePlanner.expectedNavDate(at(friday, 21, 0), calendar))
    assertEquals(friday, SchedulePlanner.expectedNavDate(at(saturday, 10, 0), TradingCalendar()))
  }
}
