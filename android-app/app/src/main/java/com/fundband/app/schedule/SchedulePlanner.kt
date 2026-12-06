package com.fundband.app.schedule

import com.fundband.app.data.FundEntry
import com.fundband.app.data.FundKind
import com.fundband.app.data.SelectedFund
import com.fundband.app.data.TradingCalendar
import com.fundband.app.data.UpdateMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

enum class QuoteKind { Nav, Etf }

/**
 * 一次到期检查。`slotKey` 用于按日期 + 行情类型 + 时点去重；
 * `targetNavDate` 是这一档期望看到的净值日期。
 */
data class RefreshTarget(
  val code: String,
  val kind: QuoteKind,
  val slotKey: String,
  val slotAtMs: Long,
  val targetNavDate: LocalDate?,
  val manual: Boolean = false,
)

/**
 * 到期时点判断。所有时间都用 Asia/Shanghai。
 *
 * 正式净值：交易日 21:00 首查；目标净值日期缺失时 23:00 与次日 09:00 补查。
 * ETF 场内：交易时段 10:30 / 11:30 / 14:00 / 15:00 检查；收盘后只补 15:00 档。
 * 当天交易日历未知时暂停自动 ETF 盘中请求；净值在未知日历时按工作日兜底。
 */
object SchedulePlanner {
  val ETF_SLOTS: List<LocalTime> = listOf(LocalTime.of(10, 30), LocalTime.of(11, 30), LocalTime.of(14, 0), LocalTime.of(15, 0))
  val NAV_FIRST_SLOT: LocalTime = LocalTime.of(21, 0)
  val NAV_RETRY_SLOT: LocalTime = LocalTime.of(23, 0)
  val NAV_MORNING_RETRY_SLOT: LocalTime = LocalTime.of(9, 0)
  private const val LOOKBACK_DAYS = 2L

  fun plan(
    now: ZonedDateTime,
    mode: UpdateMode,
    funds: List<SelectedFund>,
    entries: Map<String, FundEntry>,
    calendar: TradingCalendar,
    manual: Boolean = false,
    onlyCodes: Set<String> = emptySet(),
  ): List<RefreshTarget> {
    val scoped = funds.filter { onlyCodes.isEmpty() || it.code in onlyCodes }
    return scoped.flatMap { fund ->
      val entry = entries[fund.code]
      val targets = mutableListOf<RefreshTarget>()
      navTarget(now, fund, entry, calendar, manual)?.let(targets::add)
      etfTarget(now, mode, fund, entry, calendar, manual)?.let(targets::add)
      targets
    }
  }

  private fun navTarget(
    now: ZonedDateTime,
    fund: SelectedFund,
    entry: FundEntry?,
    calendar: TradingCalendar,
    manual: Boolean,
  ): RefreshTarget? {
    if (manual) {
      val expected = expectedNavDate(now, calendar)
      return RefreshTarget(
        code = fund.code,
        kind = QuoteKind.Nav,
        slotKey = "nav:manual:${now.toLocalDate()}@${now.toLocalTime().withSecond(0).withNano(0)}",
        slotAtMs = now.toInstant().toEpochMilli(),
        targetNavDate = expected,
        manual = true,
      )
    }
    val today = now.toLocalDate()
    val candidates = mutableListOf<NavCandidate>()
    for (offset in LOOKBACK_DAYS downTo 0L) {
      val date = today.minusDays(offset)
      if (!isTradingDay(calendar, date)) continue
      candidates +=
        NavCandidate(slotKey("nav", date, NAV_FIRST_SLOT), date.atTime(NAV_FIRST_SLOT).atZone(now.zone), date)
      if (navMissingFor(entry, date)) {
        candidates +=
          NavCandidate(slotKey("nav", date, NAV_RETRY_SLOT), date.atTime(NAV_RETRY_SLOT).atZone(now.zone), date)
        candidates +=
          NavCandidate(
            slotKey("nav", date.plusDays(1), NAV_MORNING_RETRY_SLOT),
            date.plusDays(1).atTime(NAV_MORNING_RETRY_SLOT).atZone(now.zone),
            date,
          )
      }
    }
    val due =
      candidates
        .filter { !it.at.isAfter(now) }
        .maxByOrNull { it.at }
        ?: return null
    if (entry?.navAttemptSlot == due.key) return null
    return RefreshTarget(
      code = fund.code,
      kind = QuoteKind.Nav,
      slotKey = due.key,
      slotAtMs = due.at.toInstant().toEpochMilli(),
      targetNavDate = due.targetNavDate,
    )
  }

  private fun etfTarget(
    now: ZonedDateTime,
    mode: UpdateMode,
    fund: SelectedFund,
    entry: FundEntry?,
    calendar: TradingCalendar,
    manual: Boolean,
  ): RefreshTarget? {
    if (mode != UpdateMode.EtfHourly || fund.kind != FundKind.Etf) return null
    val today = now.toLocalDate()
    if (manual) {
      return RefreshTarget(
        code = fund.code,
        kind = QuoteKind.Etf,
        slotKey = "etf:manual:${today}@${now.toLocalTime().withSecond(0).withNano(0)}",
        slotAtMs = now.toInstant().toEpochMilli(),
        targetNavDate = expectedNavDate(now, calendar),
        manual = true,
      )
    }
    // 当天日历未知时暂停自动 ETF 盘中请求，只保留手动检查。
    val open = calendar.days[today.toString()] ?: return null
    if (!open) return null
    val slots = ETF_SLOTS.map { today.atTime(it).atZone(now.zone) }
    val due = slots.filter { !it.isAfter(now) }.maxOrNull() ?: return null
    val key = slotKey("etf", today, due.toLocalTime())
    if (entry?.quoteAttemptSlot == key) return null
    return RefreshTarget(
      code = fund.code,
      kind = QuoteKind.Etf,
      slotKey = key,
      slotAtMs = due.toInstant().toEpochMilli(),
      targetNavDate = expectedNavDate(now, calendar),
    )
  }

  /** 最近一次应该已经公布的净值日期；未知日历时按工作日兜底。 */
  fun expectedNavDate(now: ZonedDateTime, calendar: TradingCalendar): LocalDate? {
    var date = now.toLocalDate()
    if (now.toLocalTime() < NAV_FIRST_SLOT) date = date.minusDays(1)
    repeat(15) {
      if (isTradingDay(calendar, date)) return date
      date = date.minusDays(1)
    }
    return null
  }

  private fun isTradingDay(calendar: TradingCalendar, date: LocalDate): Boolean =
    calendar.days[date.toString()] ?: (date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY)

  private fun navMissingFor(entry: FundEntry?, date: LocalDate): Boolean =
    entry?.nav?.asOf != date.toString()

  private fun slotKey(kind: String, date: LocalDate, time: LocalTime): String =
    "$kind:$date@" + String.format(java.util.Locale.US, "%02d:%02d", time.hour, time.minute)
}

private data class NavCandidate(val key: String, val at: ZonedDateTime, val targetNavDate: LocalDate)
