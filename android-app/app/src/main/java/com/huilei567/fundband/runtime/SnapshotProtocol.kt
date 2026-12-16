package com.huilei567.fundband.runtime

import com.huilei567.fundband.data.FundAppState
import com.huilei567.fundband.data.FUND_CODE_PATTERN
import com.huilei567.fundband.data.ProfitPeriod
import com.huilei567.fundband.data.QuoteRecord
import com.huilei567.fundband.data.combineDaily
import com.huilei567.fundband.data.dailyProfit
import com.huilei567.fundband.data.groupProfit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

data class BandProfitQuery(
  val period: ProfitPeriod,
  val code: String?,
  val page: Int = 0,
  val calendar: Boolean = false,
  val codes: Set<String> = setOfNotNull(code),
)

data class BandRequest(val nonce: String, val refresh: Boolean, val profit: BandProfitQuery? = null, val parts: Boolean = false)

/**
 * 旧手环收到版本 1 行情快照。带收益查询的请求收到版本 2 快照及聚合结果。
 */
object FundSnapshotProtocol {
  const val VERSION = 1
  const val PROFIT_VERSION = 4
  const val REQUEST_TYPE = "fund_request"
  const val SNAPSHOT_TYPE = "fund_snapshot"
  private const val MAX_NONCE_LENGTH = 64
  private const val MAX_ITEMS = 5
  private const val MAX_PROFIT_ROWS = 8
  /** 日历序列最多回传多少天，控制在手环链路能承受的体积内 */
  private const val MAX_CALENDAR_DAYS = 400

  private val json = Json { ignoreUnknownKeys = true }

  fun parseRequest(raw: String): BandRequest? = runCatching { parseRequest(json.parseToJsonElement(raw).jsonObject) }.getOrNull()

  fun parseRequest(root: JsonObject): BandRequest? {
    if (content(root["type"]) != REQUEST_TYPE) return null
    if (content(root["version"]) != VERSION.toString()) return null
    val nonce = content(root["nonce"]) ?: return null
    if (nonce.isBlank() || nonce.length > MAX_NONCE_LENGTH) return null
    val refresh = content(root["refresh"]) == "true"
    val profit = if ("profitPeriod" in root) {
      val period = ProfitPeriod.entries.firstOrNull { it.name.lowercase() == content(root["profitPeriod"]) } ?: return null
      val codeField = root["profitCode"]
      if (codeField != null && codeField !== JsonNull && (codeField !is JsonPrimitive || !codeField.isString)) return null
      val code = content(codeField)
      if (code != null && !FUND_CODE_PATTERN.matches(code)) return null
      val page = if ("profitPage" in root) content(root["profitPage"])?.toIntOrNull()?.takeIf { it >= 0 } ?: return null else 0
      val calendar = content(root["profitCalendar"]) == "true"
      val codes = if ("profitCodes" in root) {
        val list = root["profitCodes"] as? JsonArray ?: return null
        if (code != null || list.size !in 2..MAX_ITEMS) return null
        val selected = list.map { content(it) ?: return null }.toSet()
        if (selected.size != list.size || selected.any { !FUND_CODE_PATTERN.matches(it) }) return null
        selected
      } else setOfNotNull(code)
      BandProfitQuery(period, code, page, calendar, codes)
    } else null
    return BandRequest(nonce, refresh, profit, content(root["parts"]) == "true")
  }

  fun build(state: FundAppState, nonce: String, refreshing: Boolean, profit: BandProfitQuery? = null, compact: Boolean = false): String =
    buildJsonObject {
      put("type", JsonPrimitive(SNAPSHOT_TYPE))
      put("version", JsonPrimitive(if (profit == null) VERSION else PROFIT_VERSION))
      put("nonce", JsonPrimitive(nonce))
      put("refreshing", JsonPrimitive(refreshing))
      put("mode", JsonPrimitive(state.mode.wire))
      if (profit != null) put("profit", profitJson(state, profit, compact))
      put(
        "items",
        buildJsonArray {
          state.entries.take(MAX_ITEMS).forEach { entry ->
            add(
              buildJsonObject {
                put("code", JsonPrimitive(entry.fund.code))
                put("name", JsonPrimitive(entry.fund.name))
                put("kind", JsonPrimitive(entry.fund.kind.wire))
                put("nav", recordJson(entry.nav))
                put("quote", recordJson(entry.quote))
              },
            )
          }
        },
      )
    }.toString()

  // 新手环声明支持分片后才启用紧凑日历。按 UTF-8 编码后的实际大小限制每条消息，含 JSON 转义和包头。
  fun packets(state: FundAppState, request: BandRequest): List<ByteArray> {
    val refreshing = request.refresh || (request.profit == null && state.refreshing)
    val raw = build(state, request.nonce, refreshing, request.profit, compact = request.parts)
    val bytes = raw.toByteArray()
    if (!request.parts || bytes.size <= 3072) return listOf(bytes)
    val chunks = mutableListOf<String>()
    var start = 0
    while (start < raw.length) {
      var end = minOf(raw.length, start + 1750)
      while (true) {
        if (raw[end - 1].isHighSurrogate()) end--
        val chunk = raw.substring(start, end)
        if (JsonPrimitive(chunk).toString().toByteArray().size <= 2550) {
          chunks.add(chunk)
          start = end
          break
        }
        end = (start + end) / 2
      }
    }
    require(chunks.size <= 96)
    return chunks.mapIndexed { index, chunk ->
      buildJsonObject {
        put("type", JsonPrimitive("fund_part"))
        put("nonce", JsonPrimitive(request.nonce))
        put("index", JsonPrimitive(index))
        put("count", JsonPrimitive(chunks.size))
        put("data", JsonPrimitive(chunk))
      }.toString().toByteArray().also { require(it.size <= 3072) }
    }
  }

  private fun profitJson(state: FundAppState, query: BandProfitQuery, compact: Boolean) = buildJsonObject {
    val available = state.entries.take(MAX_ITEMS).map { it.fund }.filter { !state.holdings[it.code].isNullOrEmpty() }
    val dailyPerCode = available.filter { query.codes.isEmpty() || it.code in query.codes }
      .associate { it.code to state.dailyProfit(it) }
    val codes = dailyPerCode.keys
    val perFund = dailyPerCode.mapValues { (_, daily) -> groupProfit(daily, query.period) }
    val rows = groupProfit(dailyPerCode.values.flatten(), query.period)
    val lastPage = rows.lastIndex.coerceAtLeast(0) / MAX_PROFIT_ROWS
    val page = query.page.coerceIn(0, lastPage)
    val pageRows = rows.drop(page * MAX_PROFIT_ROWS).take(MAX_PROFIT_ROWS)
    val status = when {
      codes.any { it in state.profitLoading || (it !in state.profitHistory && it !in state.profitErrors) } -> "loading"
      codes.any { it in state.profitErrors } -> "partial"
      rows.isEmpty() -> "empty"
      else -> "ready"
    }
    put("period", JsonPrimitive(query.period.name.lowercase()))
    put("code", query.code?.let(::JsonPrimitive) ?: JsonNull)
    put("page", JsonPrimitive(page))
    put("lastPage", JsonPrimitive(lastPage))
    put("status", JsonPrimitive(status))
    put("codes", buildJsonArray { available.forEach { add(JsonPrimitive(it.code)) } })
    put("rows", buildJsonArray {
      pageRows.forEach { row ->
        add(buildJsonObject {
          put("date", JsonPrimitive(row.date.toString()))
          put("amount", JsonPrimitive(row.amount.setScale(2, RoundingMode.HALF_UP).toPlainString()))
        })
      }
    })
    // 每一行带上各基金的盈亏，手环点柱子就能看明细。
    put("detail", buildJsonArray {
      pageRows.forEach { row ->
        add(buildJsonObject {
          put("date", JsonPrimitive(row.date.toString()))
          put("funds", buildJsonArray {
            for (code in codes) {
              val amount = perFund[code]?.firstOrNull { it.date == row.date }?.amount ?: continue
              add(buildJsonObject {
                put("code", JsonPrimitive(code))
                put("amount", JsonPrimitive(amount.setScale(2, RoundingMode.HALF_UP).toPlainString()))
              })
            }
          })
        })
      }
    })
    // 日历按日给全，手环自己聚合成 日/周/月/年；只在手环明确要的时候才回传，避免每分钟重发大包。
    if (query.calendar) {
      val byDate = dailyPerCode.mapValues { (_, items) -> items.associateBy { it.date } }
      put("calendar", buildJsonArray {
        combineDaily(dailyPerCode).take(MAX_CALENDAR_DAYS).forEach { row ->
          if (compact) {
            // 份额收益与上面的 codes 一一对应，未持有的基金留空。
            add(buildJsonArray {
              add(JsonPrimitive(row.date.toString()))
              add(JsonPrimitive(row.amount.setScale(2, RoundingMode.HALF_UP).toPlainString()))
              add(row.percent?.let { JsonPrimitive(it.setScale(2, RoundingMode.HALF_UP).toPlainString()) } ?: JsonNull)
              for (fund in available) {
                val amount = byDate[fund.code]?.get(row.date)?.amount
                add(amount?.let { JsonPrimitive(it.setScale(2, RoundingMode.HALF_UP).toPlainString()) } ?: JsonNull)
              }
            })
            return@forEach
          }
          add(buildJsonObject {
            put("date", JsonPrimitive(row.date.toString()))
            put("amount", JsonPrimitive(row.amount.setScale(2, RoundingMode.HALF_UP).toPlainString()))
            put("percent", row.percent?.let { JsonPrimitive(it.setScale(2, RoundingMode.HALF_UP).toPlainString()) } ?: JsonNull)
            put("funds", buildJsonArray {
              for (code in codes) {
                val amount = byDate[code]?.get(row.date)?.amount ?: continue
                add(buildJsonObject {
                  put("code", JsonPrimitive(code))
                  put("amount", JsonPrimitive(amount.setScale(2, RoundingMode.HALF_UP).toPlainString()))
                })
              }
            })
          })
        }
      })
    }
  }

  private fun recordJson(record: QuoteRecord?) =
    if (record == null) {
      JsonNull
    } else {
      buildJsonObject {
        put("value", record.value?.let(::JsonPrimitive) ?: JsonNull)
        put("changePct", rounded(record.changePct)?.let(::JsonPrimitive) ?: JsonNull)
        put("asOf", record.asOf?.let(::JsonPrimitive) ?: JsonNull)
        put("lastCheckedAt", record.lastCheckedAtMs?.let { JsonPrimitive(isoTimestamp(it)) } ?: JsonNull)
        put("status", JsonPrimitive(record.status.wire))
      }
    }

  private fun rounded(value: Double?): Double? =
    if (value == null || value.isNaN() || value.isInfinite()) null
    else (value * 100).roundToLong() / 100.0

  private fun isoTimestamp(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs)
      .truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
      .atOffset(ZoneOffset.ofHours(8))
      .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

  private fun content(element: kotlinx.serialization.json.JsonElement?): String? =
    (element as? JsonPrimitive)?.contentOrNull
}
