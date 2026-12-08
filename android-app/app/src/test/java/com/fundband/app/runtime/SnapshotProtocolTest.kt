package com.fundband.app.runtime

import com.fundband.app.data.FundAppState
import com.fundband.app.data.FundEntry
import com.fundband.app.data.FundKind
import com.fundband.app.data.HoldingRecord
import com.fundband.app.data.ProfitHistory
import com.fundband.app.data.ProfitPeriod
import com.fundband.app.data.ProfitPrice
import com.fundband.app.data.QuoteRecord
import com.fundband.app.data.QuoteStatus
import com.fundband.app.data.SelectedFund
import com.fundband.app.data.UpdateMode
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
    assertEquals("2", root["version"]!!.jsonPrimitive.content)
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
