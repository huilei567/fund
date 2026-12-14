package com.fundband.app.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.time.Instant

class FundNameTest {
  private val code = "240022.OF"
  private val fund = Json.decodeFromString<SelectedFund>(
    """{"code":"240022.OF","name":"基金 240022","kind":"open_end"}""",
  )
  private val store = memoryStore().apply { saveWatchlistAndEntries(listOf(fund), emptyList()) }
  private val now = Instant.parse("2026-12-14T13:51:00Z").toEpochMilli()
  private var requests = 0
  private var onLookup: () -> Unit = {}
  private val client = PublicFundClient(OkHttpClient.Builder().addInterceptor { chain ->
    val body = when (chain.request().url.encodedPath) {
      "/FundSearch/api/FundSearchAPI.ashx" -> {
        requests++
        onLookup()
        """{"ErrCode":0,"Datas":[{"CODE":"240022","NAME":"测试基金"}]}"""
      }
      "/f10/lsjz" -> """{"ErrCode":0,"Data":{"LSJZList":[{"FSRQ":"2026-12-14","DWJZ":"4.175"}]}}"""
      else -> throw IOException("no calendar")
    }
    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
      .code(200).message("OK").body(body.toResponseBody()).build()
  }.build())
  private val repo = FundRepository(store, { now }, client)

  @Test
  fun `automatic refresh fills a legacy placeholder and saves it in both lists`() = runBlocking {
    repo.runDueChecksNow()
    assertEquals("测试基金", store.loadFunds().single().name)
    assertEquals("测试基金", store.loadEntries().single().fund.name)
    assertEquals(4.175, repo.state.value.entries.single().nav?.value)
    assertEquals(1, requests)
  }

  @Test
  fun `manual refresh retries after a failed lookup without losing quotes`() = runBlocking {
    onLookup = { throw IOException("offline") }
    repo.runDueChecksNow()
    assertEquals(fund.name, store.loadFunds().single().name)
    assertEquals(4.175, store.loadEntries().single().nav?.value)
    onLookup = {}
    repo.requestManualRefresh()
    withTimeout(5000) { repo.state.first { it.entries.single().fund.name == "测试基金" } }
    assertEquals(2, requests)
  }

  @Test
  fun `a rename during lookup wins and survives restart and later refreshes`() = runBlocking {
    onLookup = { assertNull(repo.renameFund(code, "  我的基金  ")) }
    repo.runDueChecksNow()
    assertEquals("我的基金", repo.state.value.entries.single().fund.name)
    val restarted = FundRepository(store, { now + 86400000 }, client)
    restarted.runDueChecksNow()
    assertEquals("我的基金", restarted.state.value.entries.single().fund.name)
    assertEquals("我的基金", store.loadFunds().single().name)
    assertEquals(1, requests)
  }

  @Test
  fun `manual rename keeps the quote and ledger and exports the chosen name`() = runBlocking {
    store.saveTrades(code, listOf(TradeRecord("buy", "2026-12-01", shares = "25")))
    store.saveHoldings(code, listOf(HoldingRecord("2026-12-01", "25")))
    store.saveDcaPlans(code, listOf(DcaPlan("plan", "100", startDate = "2026-12-01")))
    val loaded = FundRepository(store, { now }, client)
    loaded.runDueChecksNow()
    val before = loaded.state.value
    assertNull(loaded.renameFund(code, "我的资源基金"))
    val entry = before.entries.single()
    val renamed = entry.copy(fund = entry.fund.copy(name = "我的资源基金"))
    assertEquals(before.copy(entries = listOf(renamed)), loaded.state.value)
    val restored = memoryStore()
    restored.importBackup(loaded.exportBackup(setOf(code))).getOrThrow()
    assertEquals(renamed.fund, restored.loadFunds().single())
    assertEquals(before.trades[code], restored.loadTrades(code))
    assertEquals(before.holdings[code], restored.loadHoldings(code))
    assertEquals(before.dcaPlans[code], restored.loadDcaPlans(code))
  }

  @Test
  fun `a manually confirmed placeholder is also protected`() = runBlocking {
    assertNull(repo.renameFund(code, fund.name))
    FundRepository(store, { now }, client).runDueChecksNow()
    assertEquals(0, requests)
    assertEquals(fund.name, store.loadEntries().single().fund.name)
  }

  @Test
  fun `blank names long names and unknown codes cannot modify the watchlist`() {
    assertNotNull(repo.renameFund(code, "   "))
    assertNotNull(repo.renameFund(code, "长".repeat(MAX_FUND_NAME_LENGTH + 1)))
    assertNotNull(repo.renameFund("000001.OF", "其他基金"))
    assertEquals(listOf(fund), store.loadFunds())
    assertEquals(fund, repo.state.value.entries.single().fund)
  }
}
