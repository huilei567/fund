package com.huilei567.fundband.runtime

import com.huilei567.fundband.data.FundAppState
import com.huilei567.fundband.data.FundEntry
import com.huilei567.fundband.data.FundKind
import com.huilei567.fundband.data.HoldingRecord
import com.huilei567.fundband.data.ProfitHistory
import com.huilei567.fundband.data.ProfitPeriod
import com.huilei567.fundband.data.ProfitPrice
import com.huilei567.fundband.data.QuoteRecord
import com.huilei567.fundband.data.QuoteStatus
import com.huilei567.fundband.data.SelectedFund
import com.huilei567.fundband.data.UpdateMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SnapshotProtocolTest {
  private val state =
    FundAppState(
      entries =
        listOf(
          FundEntry(
            fund = SelectedFund("510300.SH", "沪深300ETF", FundKind.Etf),
            nav = QuoteRecord(4.2079, 1.2, "2026-12-04", 1_700_000_000_000L, QuoteStatus.Ok),
            quote = QuoteRecord(4.213, 1.261, "2026-12-04T15:00:00+08:00", 1_700_000_000_000L, QuoteStatus.Ok),
          ),
          FundEntry(fund = SelectedFund("000001.OF", "华夏成长", FundKind.OpenEnd)),
        ),
      mode = UpdateMode.EtfHourly,
    )

  @Test
  fun `snapshot carries protocol fields and watchlist order`() {
    val payload = FundSnapshotProtocol.build(state, "nonce-1", refreshing = true)
    val root = Json.parseToJsonElement(payload).jsonObject
    assertEquals("fund_snapshot", root["type"]?.jsonPrimitive?.content)
    assertEquals("1", root["version"]?.jsonPrimitive?.content)
    assertNull(root["profit"])
    assertEquals("nonce-1", root["nonce"]?.jsonPrimitive?.content)
    assertEquals("true", root["refreshing"]?.jsonPrimitive?.content)
    assertEquals("etf_hourly", root["mode"]?.jsonPrimitive?.content)
    val items = root["items"]!!.jsonArray
    assertEquals(2, items.size)
    assertEquals("510300.SH", items[0].jsonObject["code"]?.jsonPrimitive?.content)
    assertEquals("etf", items[0].jsonObject["kind"]?.jsonPrimitive?.content)
    assertEquals(
      1.26,
      items[0].jsonObject["quote"]!!.jsonObject["changePct"]?.jsonPrimitive?.content?.toDouble() ?: 0.0,
      0.0001,
    )
    assertEquals(
      "2026-12-04T15:00:00+08:00",
      items[0].jsonObject["quote"]!!.jsonObject["asOf"]?.jsonPrimitive?.content,
    )
    assertEquals("null", items[1].jsonObject["nav"].toString())
  }

  @Test
  fun `request parser accepts version 1 and reads refresh flag`() {
    val request = FundSnapshotProtocol.parseRequest("""{"type":"fund_request","version":1,"nonce":"abc","refresh":true}""")
    assertEquals("abc", request?.nonce)
    assertTrue(request?.refresh == true)
  }

  @Test
  fun `request parser rejects wrong type version or nonce`() {
    assertNull(FundSnapshotProtocol.parseRequest("""{"type":"quota_request","version":1,"nonce":"abc"}"""))
    assertNull(FundSnapshotProtocol.parseRequest("""{"type":"fund_request","version":2,"nonce":"abc"}"""))
    assertNull(FundSnapshotProtocol.parseRequest("""{"type":"fund_request","version":1,"nonce":""}"""))
    assertNull(FundSnapshotProtocol.parseRequest("not json"))
    assertNull(FundSnapshotProtocol.parseRequest("""{"type":"fund_request","version":1,"nonce":"${"x".repeat(65)}"}"""))
  }

  @Test
  fun `profit query extends legacy request without changing its version`() {
    val raw = """{"type":"fund_request","version":1,"nonce":"abc","profitPeriod":"week","profitCode":"510300.SH","profitPage":1}"""
    assertEquals(BandProfitQuery(ProfitPeriod.Week, "510300.SH", 1), FundSnapshotProtocol.parseRequest(raw)?.profit)
    assertNull(FundSnapshotProtocol.parseRequest(raw.replace("week", "invalid")))
    assertNull(FundSnapshotProtocol.parseRequest(raw.replace("510300.SH", "invalid")))
    assertNull(FundSnapshotProtocol.parseRequest(raw.replace("\"profitPage\":1", "\"profitPage\":-1")))
  }

  @Test
  fun `profit snapshots use the phone calculation and paginate without exposing holdings data`() {
    val start = LocalDate.of(2026, 12, 1)
    val prices = (0L..10L).map { ProfitPrice(start.plusDays(it).toString(), 1.0 + it / 8.0) }
    val history = ProfitHistory(start.toString(), prices, 0)
    val invested = state.copy(
      holdings = mapOf(
        "510300.SH" to listOf(HoldingRecord("2026-12-02", "100", "1.00")),
        "000001.OF" to listOf(HoldingRecord("2026-12-02", "200")),
      ),
      profitHistory = mapOf("510300.SH" to history, "000001.OF" to history),
    )
    val aggregate = FundSnapshotProtocol.build(invested, "n", false, BandProfitQuery(ProfitPeriod.Day, null))
    val root = Json.parseToJsonElement(aggregate).jsonObject
    val profit = root["profit"]!!.jsonObject
    assertEquals("4", root["version"]!!.jsonPrimitive.content)
    assertEquals("ready", profit["status"]!!.jsonPrimitive.content)
    assertEquals("1", profit["lastPage"]!!.jsonPrimitive.content)
    assertEquals(8, profit["rows"]!!.jsonArray.size)
    assertEquals("37.50", profit["rows"]!!.jsonArray.first().jsonObject["amount"]!!.jsonPrimitive.content)
    assertTrue(!aggregate.contains("shares") && !aggregate.contains("cash"))

    val older = FundSnapshotProtocol.build(invested, "n", false, BandProfitQuery(ProfitPeriod.Day, "510300.SH", 1))
    val olderRows = Json.parseToJsonElement(older).jsonObject["profit"]!!.jsonObject["rows"]!!.jsonArray
    assertEquals(listOf("12.50", "13.50"), olderRows.map { it.jsonObject["amount"]!!.jsonPrimitive.content })
    assertEquals("2026-12-02", olderRows.last().jsonObject["date"]!!.jsonPrimitive.content)
  }

  @Test
  fun `QDII daily calendar and details follow the Alipay dates for 018044`() {
    val fund = SelectedFund("018044.OF", "天弘纳斯达克100C", FundKind.OpenEnd, isQdii = true)
    val days = listOf("01", "02", "03", "04", "07", "08", "09", "10", "11")
    val gains = listOf(2756, -903, 1411, -4317, -2615, 1411, 1016, -5352, 2097)
    var value = 20000
    val prices = listOf(ProfitPrice("2026-11-30", 2.0)) + days.zip(gains) { day, gain ->
      value += gain
      ProfitPrice("2026-12-$day", value / 10000.0)
    }
    val invested = FundAppState(
      entries = listOf(FundEntry(fund)),
      holdings = mapOf(fund.code to listOf(HoldingRecord("2026-12-01", "100"))),
      profitHistory = mapOf(fund.code to ProfitHistory("2026-11-30", prices, 0)),
    )
    val query = BandProfitQuery(ProfitPeriod.Day, fund.code, calendar = true)
    val payload = FundSnapshotProtocol.build(invested, "n", false, query)
    val profit = Json.parseToJsonElement(payload).jsonObject["profit"]!!.jsonObject
    val calendar = profit["calendar"]!!.jsonArray
    val expected = listOf("14", "11", "10", "09", "08", "07", "04", "03", "02").map { "2026-12-$it" }
    assertEquals(expected, calendar.map { it.jsonObject["date"]!!.jsonPrimitive.content })
    assertEquals(listOf("20.97", "-53.52", "10.16", "14.11", "-26.15", "-43.17", "14.11", "-9.03", "27.56"),
      calendar.map { it.jsonObject["amount"]!!.jsonPrimitive.content })
    for (key in listOf("rows", "detail")) {
      assertEquals(expected.take(8), profit[key]!!.jsonArray.map { it.jsonObject["date"]!!.jsonPrimitive.content })
    }
  }

  @Test
  fun `band multi selection limits chart calendar and percentage to requested funds`() {
    val request = """{"type":"fund_request","version":1,"nonce":"n","profitPeriod":"day","profitCalendar":true,"profitCodes":["510300.SH","000001.OF"]}"""
    val query = FundSnapshotProtocol.parseRequest(request)!!.profit!!
    assertNull(FundSnapshotProtocol.parseRequest(request.replace("000001.OF", "510300.SH")))
    assertNull(FundSnapshotProtocol.parseRequest(request.replace("000001.OF", "bad")))
    val entries = state.entries + FundEntry(SelectedFund("007859.OF", "平安", FundKind.OpenEnd))
    val invested = state.copy(
      entries = entries,
      holdings = entries.associate { it.fund.code to listOf(HoldingRecord("2026-12-14", "100")) },
      profitHistory = entries.associate {
        val price = if (it.fund.code == "007859.OF") 1.2 else 1.1
        it.fund.code to ProfitHistory("2026-12-11", listOf(ProfitPrice("2026-12-11", 1.0), ProfitPrice("2026-12-14", price)), 0)
      },
    )
    val result = Json.parseToJsonElement(FundSnapshotProtocol.build(invested, "n", false, query)).jsonObject["profit"]!!.jsonObject
    assertEquals(3, result["codes"]!!.jsonArray.size)
    assertEquals("20.00", result["rows"]!!.jsonArray.single().jsonObject["amount"]!!.jsonPrimitive.content)
    val day = result["calendar"]!!.jsonArray.single().jsonObject
    assertEquals(2, day["funds"]!!.jsonArray.size)
    assertEquals("10.00", day["percent"]!!.jsonPrimitive.content)
  }

  @Test
  fun `large calendar uses bounded messages and preserves every day and fund`() {
    val start = LocalDate.of(2025, 1, 1)
    val entries = state.entries + FundEntry(SelectedFund("007859.OF", "平安", FundKind.OpenEnd))
    val prices = (0L..400L).map { ProfitPrice(start.plusDays(it).toString(), 1.0 + it / 100.0) }
    val invested = state.copy(
      entries = entries,
      holdings = entries.associate { it.fund.code to listOf(HoldingRecord(start.toString(), "100")) },
      profitHistory = entries.associate { it.fund.code to ProfitHistory(start.toString(), prices, 0) },
    )
    val query = BandProfitQuery(ProfitPeriod.Day, null, calendar = true)
    val raw = FundSnapshotProtocol.build(invested, "n", false, query)
    assertEquals(raw, FundSnapshotProtocol.packets(invested, BandRequest("n", false, query)).single().decodeToString())
    val request = FundSnapshotProtocol.parseRequest("""{"type":"fund_request","version":1,"nonce":"n","profitPeriod":"day","profitCalendar":true,"parts":true}""")!!
    val packets = FundSnapshotProtocol.packets(invested, request)
    assertTrue(packets.size in 2..96 && packets.all { it.size <= 3072 })
    val restored = packets.mapIndexed { index, packet ->
      val part = Json.parseToJsonElement(packet.decodeToString()).jsonObject
      assertEquals("fund_part", part["type"]!!.jsonPrimitive.content)
      assertEquals("n", part["nonce"]!!.jsonPrimitive.content)
      assertEquals(index.toString(), part["index"]!!.jsonPrimitive.content)
      assertEquals(packets.size.toString(), part["count"]!!.jsonPrimitive.content)
      part["data"]!!.jsonPrimitive.content
    }.joinToString("")
    assertEquals(FundSnapshotProtocol.build(invested, "n", false, query, compact = true), restored)
    val calendar = Json.parseToJsonElement(restored).jsonObject["profit"]!!.jsonObject["calendar"]!!.jsonArray
    assertEquals(400, calendar.size)
    assertEquals(listOf("1.00", "1.00", "1.00"), calendar.first().jsonArray.drop(3).map { it.jsonPrimitive.content })
    assertTrue(restored.toByteArray().size < raw.toByteArray().size / 2)
  }

  @Test
  fun `snapshot never exceeds five items`() {
    val many =
      (1..7).map {
        FundEntry(fund = SelectedFund("51030$it.SH", "基金$it", FundKind.Etf))
      }
    val payload =
      FundSnapshotProtocol.build(state.copy(entries = many), "n", refreshing = false)
    assertEquals(5, Json.parseToJsonElement(payload).jsonObject["items"]!!.jsonArray.size)
  }
}
