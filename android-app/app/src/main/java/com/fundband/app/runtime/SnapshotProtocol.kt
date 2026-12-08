package com.fundband.app.runtime

import com.fundband.app.data.FundAppState
import com.fundband.app.data.FUND_CODE_PATTERN
import com.fundband.app.data.ProfitPeriod
import com.fundband.app.data.QuoteRecord
import com.fundband.app.data.dailyProfit
import com.fundband.app.data.groupProfit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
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

data class BandProfitQuery(val period: ProfitPeriod, val code: String?, val page: Int = 0)

data class BandRequest(val nonce: String, val refresh: Boolean, val profit: BandProfitQuery? = null)

/**
 * 旧手环收到版本 1 行情快照。带收益查询的请求收到版本 2 快照及聚合结果。
 */
object FundSnapshotProtocol {
  const val VERSION = 1
  const val REQUEST_TYPE = "fund_request"
  const val SNAPSHOT_TYPE = "fund_snapshot"
  private const val MAX_NONCE_LENGTH = 64
  private const val MAX_ITEMS = 5
  private const val MAX_PROFIT_ROWS = 8

  private val json = Json { ignoreUnknownKeys = true }

  fun parseRequest(raw: String): BandRequest? {
    val root =
      runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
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
      BandProfitQuery(period, code, page)
    } else null
    return BandRequest(nonce = nonce, refresh = refresh, profit = profit)
  }

  fun build(state: FundAppState, nonce: String, refreshing: Boolean, profit: BandProfitQuery? = null): String =
    buildJsonObject {
      put("type", JsonPrimitive(SNAPSHOT_TYPE))
      put("version", JsonPrimitive(if (profit == null) VERSION else 2))
      put("nonce", JsonPrimitive(nonce))
      put("refreshing", JsonPrimitive(refreshing))
      put("mode", JsonPrimitive(state.mode.wire))
      if (profit != null) put("profit", profitJson(state, profit))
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

  private fun profitJson(state: FundAppState, query: BandProfitQuery) = buildJsonObject {
    val available = state.entries.take(MAX_ITEMS).map { it.fund.code }.filter { !state.holdings[it].isNullOrEmpty() }
    val codes = available.filter { query.code == null || query.code == it }
    val rows = groupProfit(codes.flatMap { code ->
      dailyProfit(state.holdings[code].orEmpty(), state.profitHistory[code]?.prices.orEmpty())
    }, query.period)
    val lastPage = rows.lastIndex.coerceAtLeast(0) / MAX_PROFIT_ROWS
    val page = query.page.coerceIn(0, lastPage)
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
    put("codes", buildJsonArray { available.forEach { add(JsonPrimitive(it)) } })
    put("rows", buildJsonArray {
      rows.drop(page * MAX_PROFIT_ROWS).take(MAX_PROFIT_ROWS).forEach { row ->
        add(buildJsonObject {
          put("date", JsonPrimitive(row.date.toString()))
          put("amount", JsonPrimitive(row.amount.setScale(2, RoundingMode.HALF_UP).toPlainString()))
        })
      }
    })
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
