package com.huilei567.fundband.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal data class EtfQuote(val close: Double, val preClose: Double?, val tradeTime: String)
internal data class FundInfo(val name: String?, val isQdii: Boolean?)

class PublicFundClient(
  private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build(),
) {
  internal suspend fun fundNav(code: String, start: LocalDate, end: LocalDate): List<NavRow> {
    val url = "https://api.fund.eastmoney.com/f10/lsjz".toHttpUrl().newBuilder()
      .addQueryParameter("fundCode", code.substringBefore('.'))
      .addQueryParameter("pageIndex", "1")
      .addQueryParameter("pageSize", "40")
      .addQueryParameter("startDate", start.toString())
      .addQueryParameter("endDate", end.toString())
      .build()
    return PublicFundWire.navRows(get(url, referer = "https://fund.eastmoney.com/"), start, end)
  }

  internal suspend fun fundInfo(code: String): FundInfo? {
    val number = code.substringBefore('.')
    val url = "https://fundsuggest.eastmoney.com/FundSearch/api/FundSearchAPI.ashx".toHttpUrl().newBuilder()
      .addQueryParameter("m", "1")
      .addQueryParameter("key", number)
      .build()
    return PublicFundWire.fundInfo(get(url), number)
  }

  internal suspend fun etfQuote(code: String): EtfQuote? {
    val symbol = code.substringAfter('.').lowercase() + code.substringBefore('.')
    val url = "https://web.ifzq.gtimg.cn/appstock/app/minute/query".toHttpUrl().newBuilder()
      .addQueryParameter("code", symbol)
      .build()
    return PublicFundWire.etfQuote(get(url), symbol)
  }

  internal suspend fun tradeCalendar(start: LocalDate, end: LocalDate): Map<LocalDate, Boolean> =
    SinaTradingCalendar.days(get("https://finance.sina.com.cn/realstock/company/klc_td_sh.txt".toHttpUrl()), start, end)

  internal suspend fun profitPrices(fund: SelectedFund, start: LocalDate, end: LocalDate): List<ProfitPrice> {
    if (start > end) return emptyList()
    if (fund.kind == FundKind.OpenEnd) {
      val url = "https://fund.eastmoney.com/pingzhongdata/${fund.code.substringBefore('.')}.js".toHttpUrl()
      return PublicFundWire.fundProfitPrices(get(url), start, end)
    }
    val symbol = fund.code.substringAfter('.').lowercase() + fund.code.substringBefore('.')
    val prices = mutableListOf<ProfitPrice>()
    var from = start
    while (from <= end) {
      val through = minOf(from.plusYears(3).minusDays(1), end)
      val url = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get".toHttpUrl().newBuilder()
        .addQueryParameter("param", "$symbol,day,$from,$through,1000,")
        .build()
      prices += PublicFundWire.etfProfitPrices(get(url), symbol, from, through)
      from = through.plusDays(1)
    }
    return prices
  }

  private suspend fun get(url: HttpUrl, referer: String? = null): String = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0")
    if (referer != null) request.header("Referer", referer)
    http.newCall(request.build()).execute().use { response ->
      if (!response.isSuccessful) throw IOException("数据源请求失败（HTTP ${response.code}）")
      response.body.string()
    }
  }
}

internal object PublicFundWire {
  private val navTrend = Regex("""\bvar\s+Data_netWorthTrend\s*=\s*""")
  private val moneyTrend = Regex("""\bvar\s+Data_millionCopiesIncome\s*=\s*""")

  fun navRows(body: String, start: LocalDate, end: LocalDate): List<NavRow> {
    val result = parse(body, "ErrCode", "基金净值")
    val rows = (result["Data"] as? JsonObject)?.get("LSJZList") as? JsonArray
    return rows.orEmpty().mapNotNull { item ->
      val row = item as? JsonObject ?: return@mapNotNull null
      val date = FundFormat.parseDate(row.text("FSRQ")) ?: return@mapNotNull null
      val value = row.text("DWJZ").number()?.takeIf { it > 0 } ?: return@mapNotNull null
      if (date !in start..end) return@mapNotNull null
      NavRow(date, value, row.text("JZZZL").number())
    }
  }

  fun fundInfo(body: String, number: String): FundInfo? {
    val rows = parse(body, "ErrCode", "基金信息")["Datas"] as? JsonArray ?: return null
    val row = rows.filterIsInstance<JsonObject>().firstOrNull {
      val base = it["FundBaseInfo"] as? JsonObject
      it.text("CODE") == number && when (it.text("CATEGORY")) {
        "700" -> true
        null -> base?.text("FCODE") == number
        else -> false
      }
    } ?: return null
    val base = row["FundBaseInfo"] as? JsonObject
    if (base?.text("FCODE")?.let { it != number } == true) return null
    val name = row.text("NAME")?.trim()?.takeIf { it.isNotEmpty() }
    val type = base?.text("FUNDTYPE")?.trim()
    // 天天基金的 007 包括简称中没有 QDII 字样的境外 ETF。
    val isQdii = when {
      type == "007" -> true
      base?.text("FTYPE")?.contains("QDII", ignoreCase = true) == true -> true
      name?.contains("QDII", ignoreCase = true) == true -> true
      !type.isNullOrBlank() -> false
      else -> null
    }
    return FundInfo(name, isQdii)
  }

  fun etfQuote(body: String, symbol: String): EtfQuote? {
    val result = parse(body, "code", "ETF 行情")
    val market = (result["data"] as? JsonObject)?.get(symbol) as? JsonObject ?: return null
    val minutes = market["data"] as? JsonObject ?: return null
    val day = minutes.text("date") ?: return null
    val date = runCatching { LocalDate.parse(day, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() ?: return null
    val last = (minutes["data"] as? JsonArray)?.lastOrNull()?.text()?.split(' ') ?: return null
    val time = last.first().takeIf { it.length == 4 }?.let {
      runCatching { LocalTime.of(it.take(2).toInt(), it.takeLast(2).toInt()) }.getOrNull()
    } ?: return null
    val close = last.getOrNull(1).number()?.takeIf { it > 0 } ?: return null
    val quote = (market["qt"] as? JsonObject)?.get(symbol) as? JsonArray
    val previousClose = quote?.takeIf { it.getOrNull(30)?.text()?.startsWith(day) == true }
      ?.getOrNull(4)?.text().number()?.takeIf { it > 0 }
    val tradeTime = date.atTime(time).atZone(SHANGHAI_ZONE).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    return EtfQuote(close, previousClose, tradeTime)
  }

  fun fundProfitPrices(body: String, start: LocalDate, end: LocalDate): List<ProfitPrice> {
    val nav = navTrend.find(body)
    val offset = (nav ?: moneyTrend.find(body))?.range?.last?.plus(1) ?: throw IOException("暂无净值历史")
    val last = body.indexOf("];", offset)
    if (last < 0) throw IOException("净值历史格式异常")
    val rows = runCatching { Json.parseToJsonElement(body.substring(offset, last + 1)) as? JsonArray }.getOrNull()
      ?: throw IOException("净值历史格式异常")
    return rows.mapNotNull { item ->
      val timestamp = if (nav == null) (item as? JsonArray)?.getOrNull(0)?.text() else (item as? JsonObject)?.text("x")
      val time = timestamp?.toLongOrNull() ?: return@mapNotNull null
      val date = Instant.ofEpochMilli(time).atZone(SHANGHAI_ZONE).toLocalDate()
      val amount = if (nav == null) (item as? JsonArray)?.getOrNull(1)?.text() else (item as? JsonObject)?.text("y")
      val value = amount.number()?.takeIf { nav == null || it > 0 } ?: return@mapNotNull null
      if (date in start..end) ProfitPrice(date.toString(), value, perTenThousand = nav == null) else null
    }
  }

  fun etfProfitPrices(body: String, symbol: String, start: LocalDate, end: LocalDate): List<ProfitPrice> {
    val result = parse(body, "code", "ETF 日线")
    val market = (result["data"] as? JsonObject)?.get(symbol) as? JsonObject
    return (market?.get("day") as? JsonArray).orEmpty().mapNotNull { item ->
      val row = item as? JsonArray ?: return@mapNotNull null
      val date = FundFormat.parseDate(row.firstOrNull()?.text()) ?: return@mapNotNull null
      val close = row.getOrNull(2)?.text().number()?.takeIf { it > 0 } ?: return@mapNotNull null
      if (date in start..end) ProfitPrice(date.toString(), close) else null
    }
  }

  private fun parse(body: String, status: String, label: String): JsonObject {
    val result = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
    if (result?.text(status) != "0") throw IOException("$label 数据源响应异常")
    return result
  }

  private fun JsonElement.text(): String? = (this as? JsonPrimitive)?.contentOrNull

  private fun JsonObject.text(key: String): String? = get(key)?.text()

  private fun String?.number(): Double? = this?.toDoubleOrNull()?.takeIf { it.isFinite() }
}
