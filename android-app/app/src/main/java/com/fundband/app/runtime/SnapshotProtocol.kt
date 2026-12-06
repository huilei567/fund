package com.fundband.app.runtime

import com.fundband.app.data.FundAppState
import com.fundband.app.data.QuoteRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

data class BandRequest(val nonce: String, val refresh: Boolean)

/**
 * 手机与手环之间的基金快照协议（version 1）。
 * 字段严格按 docs/FUND_BAND_IMPLEMENTATION_PLAN.md 定义，不携带提示词、账号或 Token。
 */
object FundSnapshotProtocol {
  const val VERSION = 1
  const val REQUEST_TYPE = "fund_request"
  const val SNAPSHOT_TYPE = "fund_snapshot"
  private const val MAX_NONCE_LENGTH = 64
  private const val MAX_ITEMS = 5

  private val json = Json { ignoreUnknownKeys = true }

  fun parseRequest(raw: String): BandRequest? {
    val root =
      runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
    if (content(root["type"]) != REQUEST_TYPE) return null
    if (content(root["version"]) != VERSION.toString()) return null
    val nonce = content(root["nonce"]) ?: return null
    if (nonce.isBlank() || nonce.length > MAX_NONCE_LENGTH) return null
    val refresh = content(root["refresh"]) == "true"
    return BandRequest(nonce = nonce, refresh = refresh)
  }

  fun build(state: FundAppState, nonce: String, refreshing: Boolean): String =
    buildJsonObject {
      put("type", JsonPrimitive(SNAPSHOT_TYPE))
      put("version", JsonPrimitive(VERSION))
      put("nonce", JsonPrimitive(nonce))
      put("refreshing", JsonPrimitive(refreshing))
      put("mode", JsonPrimitive(state.mode.wire))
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
