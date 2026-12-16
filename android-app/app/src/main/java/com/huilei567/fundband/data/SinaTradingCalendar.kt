package com.huilei567.fundband.data

import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate

internal object SinaTradingCalendar {
  // 新浪日历格式 139。位宽增量及工作日间隔按 AKShare 的 hk_js_decode 解析。
  private const val EPOCH_OFFSET = 7657L
  private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
  private val payload = Regex("""\b(?:datelist|klc_td_sh)\s*=\s*"([A-Za-z0-9+/]+)"""")

  fun days(body: String, start: LocalDate, end: LocalDate): Map<LocalDate, Boolean> {
    val bits = Bits(payload.find(body)?.groupValues?.get(1) ?: invalidCalendar())
    if (bits.take(12) != 139 || bits.take(6) < 62) invalidCalendar()
    val first = LocalDate.ofEpochDay(EPOCH_OFFSET + bits.take(18))
    val last = LocalDate.ofEpochDay(EPOCH_OFFSET + bits.take(18))
    if (last < first || last.year !in 1990..2100) invalidCalendar()
    val result = linkedMapOf<LocalDate, Boolean>()
    var date = first
    var width = 0
    var run = 0
    while (date <= last && date <= end) {
      val weekday = date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY
      var open = false
      if (weekday) {
        open = run > 0
        if (!open) {
          if (bits.take(1) == 1) {
            val direction = if (bits.take(1) == 1) 1 else -1
            do { width += direction } while (bits.take(1) == 1)
          }
          if (width !in 0..10) invalidCalendar()
          run = bits.take(3 * width) + 1
          if (date == first) {
            open = true
            run--
          }
        }
        run--
      }
      if (date >= start) result[date] = open || date == LocalDate.of(1992, 5, 4)
      date = date.plusDays(1)
    }
    return result
  }

  private class Bits(private val encoded: String) {
    private var position = 0

    fun take(count: Int): Int {
      if (position + count > encoded.length * 6) invalidCalendar()
      var number = 0
      repeat(count) { bit ->
        val symbol = ALPHABET.indexOf(encoded[position / 6])
        number = number or (((symbol shr (position % 6)) and 1) shl bit)
        position++
      }
      return number
    }
  }

  private fun invalidCalendar(): Nothing = throw IOException("交易日历数据源响应异常")
}
