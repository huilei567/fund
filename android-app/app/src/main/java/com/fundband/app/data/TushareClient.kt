package com.fundband.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class TushareException(val code: Int, val apiName: String, message: String) : Exception(message)

/** Tushare 统一返回结构：{ code, msg, data: { fields, items } }。 */
data class TushareTable(
  val fields: List<String>,
  val rows: List<List<String?>>,
) {
  fun column(field: String): List<String?> {
    val index = fields.indexOf(field)
    if (index < 0) return emptyList()
    return rows.map { it.getOrNull(index) }
  }

  fun cell(row: List<String?>, field: String): String? {
    val index = fields.indexOf(field)
    return if (index < 0) null else row.getOrNull(index)
  }
}

object TushareWire {
  private val json = Json { ignoreUnknownKeys = true }

  fun parseResponse(body: String, apiName: String): TushareTable {
    val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
      ?: throw TushareException(-1, apiName, "响应不是合法 JSON")
    val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
    if (code != 0) {
      val message = root["msg"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "接口返回错误"
      throw TushareException(code, apiName, message)
    }
    val data = root["data"]?.takeIf { it is JsonObject }?.jsonObject
    if (data == null) return TushareTable(emptyList(), emptyList())
    val fields = data["fields"]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() } ?: emptyList()
    val rows =
      data["items"]?.jsonArray?.map { row ->
        row.jsonArray.map { cell -> cell.jsonPrimitive.contentOrNull }
      } ?: emptyList()
    return TushareTable(fields, rows)
  }

  fun navRows(table: TushareTable): List<NavRow> =
    table.rows.mapNotNull { row ->
      val navDate = FundFormat.parseNavDate(table.cell(row, "nav_date")) ?: return@mapNotNull null
      NavRow(
        navDate = navDate,
        annDate = FundFormat.parseNavDate(table.cell(row, "ann_date")),
        unitNav = table.cell(row, "unit_nav")?.toDoubleOrNull(),
        adjNav = table.cell(row, "adj_nav")?.toDoubleOrNull(),
      )
    }

  fun calendarDays(table: TushareTable): Map<LocalDate, Boolean> =
    table.rows.mapNotNull { row ->
      val date = FundFormat.parseNavDate(table.cell(row, "cal_date")) ?: return@mapNotNull null
      date to (table.cell(row, "is_open")?.trim() == "1")
    }.toMap()

  fun fundBasic(table: TushareTable): FundBasicRow? =
    table.rows.firstOrNull()?.let { row ->
      val code = table.cell(row, "ts_code")?.trim().orEmpty()
      val name = table.cell(row, "name")?.trim().orEmpty()
      if (code.isEmpty() || name.isEmpty()) null
      else FundBasicRow(code = code, name = name, market = table.cell(row, "market")?.trim().orEmpty())
    }
}

class TushareClient(
  private val httpClient: OkHttpClient = defaultHttpClient(),
  private val endpoint: String = "https://api.tushare.pro",
) {
  suspend fun query(
    apiName: String,
    token: String,
    params: Map<String, String>,
    fields: String,
  ): TushareTable = withContext(Dispatchers.IO) {
    val payload =
      buildJsonObject {
        put("api_name", apiName)
        put("token", token)
        put("fields", fields)
        put(
          "params",
          JsonObject(params.mapValues { (_, value) -> JsonPrimitive(value) }),
        )
      }
    val request =
      Request.Builder()
        .url(endpoint)
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()
    httpClient.newCall(request).execute().use { response ->
      val body = response.body.string()
      if (!response.isSuccessful && body.isBlank()) {
        throw TushareException(response.code, apiName, "网络错误 HTTP ${response.code}")
      }
      TushareWire.parseResponse(body, apiName)
    }
  }

  suspend fun fundNav(token: String, code: String, startDate: LocalDate, endDate: LocalDate): List<NavRow> =
    navRows(
      query(
        apiName = "fund_nav",
        token = token,
        params = mapOf(
          "ts_code" to code,
          "start_date" to startDate.format(CompactDate),
          "end_date" to endDate.format(CompactDate),
        ),
        fields = "ts_code,nav_date,ann_date,unit_nav,adj_nav",
      ),
    )

  suspend fun fundBasic(token: String, code: String, kind: FundKind): FundBasicRow? =
    TushareWire.fundBasic(
      query(
        apiName = "fund_basic",
        token = token,
        params =
          mapOf(
            "ts_code" to code,
            "market" to if (kind == FundKind.Etf) "E" else "O",
            "status" to "L",
          ),
        fields = "ts_code,name,market",
      ),
    )

  suspend fun etfQuote(token: String, code: String): List<EtfRow> {
    val table =
      query(
        apiName = "rt_etf_k",
        token = token,
        params = mapOf("ts_code" to code),
        fields = "ts_code,pre_close,close,trade_time",
      )
    return table.rows.mapNotNull { row ->
      val close = table.cell(row, "close")?.toDoubleOrNull() ?: return@mapNotNull null
      EtfRow(
        close = close,
        preClose = table.cell(row, "pre_close")?.toDoubleOrNull(),
        tradeTime = table.cell(row, "trade_time"),
      )
    }
  }

  suspend fun tradeCalendar(token: String, startDate: LocalDate, endDate: LocalDate): Map<LocalDate, Boolean> =
    TushareWire.calendarDays(
      query(
        apiName = "trade_cal",
        token = token,
        params = mapOf(
          "exchange" to "SSE",
          "start_date" to startDate.format(CompactDate),
          "end_date" to endDate.format(CompactDate),
        ),
        fields = "cal_date,is_open",
      ),
    )

  private fun navRows(table: TushareTable): List<NavRow> = TushareWire.navRows(table)

  companion object {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val CompactDate = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")

    fun defaultHttpClient(): OkHttpClient =
      OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()
  }
}

data class EtfRow(val close: Double, val preClose: Double?, val tradeTime: String?)

data class FundBasicRow(val code: String, val name: String, val market: String)
