package com.fundband.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToLong

val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
private const val SHANGHAI_OFFSET_HOURS = 8

private val NAV_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd")
private val TRADE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

data class NavRow(
  val navDate: LocalDate,
  val annDate: LocalDate?,
  val unitNav: Double?,
  val adjNav: Double?,
)

/**
 * 正式净值的展示计算。同一净值日期有多条公告时取最近公告；
 * 涨跌使用最近两个不同净值日期的复权单位净值。
 */
object NavCalculator {
  fun dedupeByDate(rows: List<NavRow>): List<NavRow> =
    rows.groupBy { it.navDate }
      .map { (_, sameDate) -> sameDate.maxByOrNull { it.annDate ?: LocalDate.MIN }!! }
      .sortedByDescending { it.navDate }

  fun latest(rows: List<NavRow>): NavRow? = dedupeByDate(rows).firstOrNull()

  fun changePct(rows: List<NavRow>): Double? {
    val distinct = dedupeByDate(rows)
    if (distinct.size < 2) return null
    val current = distinct[0].adjNav
    val previous = distinct[1].adjNav
    if (current == null || previous == null || previous <= 0.0) return null
    return (current / previous - 1.0) * 100.0
  }

  /**
   * @param expectedDate 这一档检查期望看到的净值日期；为空时不判定「待公布」。
   */
  fun record(rows: List<NavRow>, expectedDate: LocalDate?, checkedAtMs: Long): QuoteRecord {
    val latest = latest(rows)
      ?: return QuoteRecord(
        value = null,
        changePct = null,
        asOf = null,
        lastCheckedAtMs = checkedAtMs,
        status = QuoteStatus.Pending,
      )
    val pending = expectedDate != null && latest.navDate != expectedDate
    return QuoteRecord(
      value = latest.unitNav,
      changePct = changePct(rows),
      asOf = latest.navDate.toString(),
      lastCheckedAtMs = checkedAtMs,
      status = if (pending) QuoteStatus.Pending else QuoteStatus.Ok,
    )
  }
}

/** ETF 场内行情计算：close 与 pre_close 都是元。 */
object EtfCalculator {
  fun changePct(close: Double?, preClose: Double?): Double? {
    if (close == null || preClose == null || preClose <= 0.0) return null
    return (close / preClose - 1.0) * 100.0
  }

  /** `trade_time` 形如 `2026-12-05 15:00:00`，转换为带 +08:00 偏移的 ISO 8601。 */
  fun asOfIso(tradeTime: String?, referenceDate: LocalDate = LocalDate.now(SHANGHAI_ZONE)): String? {
    val raw = tradeTime?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val offset = ZoneOffset.ofHours(SHANGHAI_OFFSET_HOURS)
    val parsed =
      runCatching { LocalDateTime.parse(raw, TRADE_TIME_FORMAT) }.getOrNull()
        ?: runCatching { LocalTime.parse(raw) }.getOrNull()?.let { referenceDate.atTime(it) }
    if (parsed != null) {
      return parsed.atOffset(offset).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }
    return raw.takeIf { runCatching { OffsetDateTime.parse(it) }.isSuccess }
  }

  fun record(close: Double?, preClose: Double?, tradeTime: String?, checkedAtMs: Long): QuoteRecord {
    val asOf = asOfIso(tradeTime)
    if (close == null) {
      return QuoteRecord(
        value = null,
        changePct = null,
        asOf = asOf,
        lastCheckedAtMs = checkedAtMs,
        status = QuoteStatus.Error,
      )
    }
    return QuoteRecord(
      value = close,
      changePct = changePct(close, preClose),
      asOf = asOf,
      lastCheckedAtMs = checkedAtMs,
      status = QuoteStatus.Ok,
    )
  }
}

/** 行情时间比较：净值按日期，场内价格按时间。无法解析时返回 null。 */
fun QuoteRecord.asOfInstantOrNull(): Instant? {
  val raw = asOf ?: return null
  return runCatching {
    if (raw.length == 10) LocalDate.parse(raw).atStartOfDay(SHANGHAI_ZONE).toInstant()
    else OffsetDateTime.parse(raw).toInstant()
  }.getOrNull()
}

/** 迟到响应不得覆盖更新的行情；同一时间点允许修正数值（例如净值公告更正）。 */
fun QuoteRecord.isNotOlderThan(other: QuoteRecord?): Boolean {
  val current = other?.asOfInstantOrNull() ?: return true
  val incoming = asOfInstantOrNull() ?: return false
  return !incoming.isBefore(current)
}

object FundFormat {
  fun changePct(value: Double?): String {
    if (value == null || value.isNaN() || value.isInfinite()) return "--"
    val rounded = (value * 100).roundToLong() / 100.0
    if (abs(rounded) < 0.005) return "0.00%"
    val sign = if (rounded > 0) "+" else "−"
    return "$sign${String.format(java.util.Locale.US, "%.2f", abs(rounded))}%"
  }

  fun navValue(value: Double?): String =
    value?.let { String.format(java.util.Locale.US, "%.4f", it) } ?: "--"

  fun etfValue(value: Double?): String =
    value?.let { String.format(java.util.Locale.US, "%.3f", it) } ?: "--"

  fun navDateShort(asOf: String?): String {
    val date = asOf?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return "--"
    return "%02d-%02d".format(date.monthValue, date.dayOfMonth)
  }

  fun tradeTimeShort(asOf: String?): String {
    val offset = asOf?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() } ?: return "--:--"
    val local = offset.atZoneSameInstant(SHANGHAI_ZONE).toLocalTime()
    return "%02d:%02d".format(local.hour, local.minute)
  }

  fun clock(epochMs: Long): String {
    val time = Instant.ofEpochMilli(epochMs).atZone(SHANGHAI_ZONE).toLocalTime()
    return "%02d:%02d".format(time.hour, time.minute)
  }

  fun elapsed(nowMs: Long, thenMs: Long?): String {
    if (thenMs == null) return "--"
    val minutes = ((nowMs - thenMs).coerceAtLeast(0) / 60_000L)
    return when {
      minutes < 1 -> "刚刚"
      minutes < 60 -> "${minutes}分前"
      minutes < 24 * 60 -> "${minutes / 60}小时前"
      else -> "${minutes / (24 * 60)}天前"
    }
  }

  fun parseDate(raw: String?): LocalDate? =
    raw?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

  fun parseNavDate(raw: String?): LocalDate? =
    raw?.trim()?.takeIf { it.length == 8 }?.let { runCatching { LocalDate.parse(it, NAV_DATE_FORMAT) }.getOrNull() }

  fun navDateWire(date: LocalDate): String = date.toString()

  val navSlotTime: LocalTime = LocalTime.of(21, 0)
}
