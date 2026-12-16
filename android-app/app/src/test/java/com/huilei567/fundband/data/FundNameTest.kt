package com.huilei567.fundband.data

import com.huilei567.fundband.ui.backupFileName
import com.huilei567.fundband.ui.detailMeta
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
import java.time.LocalDate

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
        """{"ErrCode":0,"Datas":[
          {"CODE":"240022","NAME":"测试基金","CATEGORY":700,"FundBaseInfo":{"FUNDTYPE":"002"}},
          {"CODE":"018044","NAME":"天弘纳斯达克100指数发起(QDII)C","CATEGORY":700,
            "FundBaseInfo":{"FCODE":"018044","FUNDTYPE":"007"}}
        ]}"""
      }
      "/f10/lsjz" -> """{"ErrCode":0,"Data":{"LSJZList":[{"FSRQ":"2026-12-14","DWJZ":"4.175"}]}}"""
      else -> throw IOException("no calendar")
    }
    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
      .code(200).message("OK").body(body.toResponseBody()).build()
  }.build())
  private val repo = FundRepository(store, { now }, client)

  @Test
  fun `export uses selected display names in watchlist order and a safe date suffix`() {
    val first = fund.copy(name = "华宝资源优选混合A")
    val second = SelectedFund("018044.OF", "我的纳指", FundKind.OpenEnd)
    val third = SelectedFund("007859.OF", "平安5-10年/债:A", FundKind.OpenEnd)
    val entries = listOf(FundEntry(first), FundEntry(second), FundEntry(third))
    val date = LocalDate.of(2026, 1, 5)
    assertEquals("我的纳指-2026-01-05.json", backupFileName(entries, setOf(second.code), date))
    assertEquals("华宝资源优选混合A-我的纳指-2026-01-05.json", backupFileName(entries, setOf(second.code, first.code), date))
    assertEquals("平安5-10年_债_A-2026-01-05.json", backupFileName(entries, setOf(third.code), date))
  }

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
    assertNull(store.loadFunds().single().isQdii)
    assertEquals(4.175, store.loadEntries().single().nav?.value)
    onLookup = {}
    repo.requestManualRefresh()
    withTimeout(5000) { repo.state.first { it.entries.single().fund.name == "测试基金" } }
    assertEquals(false, store.loadFunds().single().isQdii)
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
    assertEquals(1, requests)
    assertEquals(fund.name, store.loadEntries().single().fund.name)
    assertEquals(false, store.loadEntries().single().fund.isQdii)
  }

  @Test
  fun `startup classifies existing funds even if the current quote slot is complete`() = runBlocking {
    val existing = SelectedFund("018044.OF", "自定义简称", FundKind.OpenEnd)
    val entry = FundEntry(existing, navAttemptSlot = "nav:2026-12-14@21:00")
    store.saveWatchlistAndEntries(listOf(existing), listOf(entry))
    val restarted = FundRepository(store, { now }, client)
    restarted.start()
    val state = withTimeout(5000) { restarted.state.first { it.entries.single().fund.isQdii == true } }
    assertEquals(entry.copy(fund = existing.copy(isQdii = true)), state.entries.single())
    assertEquals(1, requests)
  }

  @Test
  fun `legacy backup with a custom name is classified once and survives rename and restart`() = runBlocking {
    val watchlist = """[{"code":"018044.OF","name":"我的纳指","kind":"open_end"}]"""
    val backup = BackupFile(app = "fund-band", scope = "funds", prefs = mapOf("watchlist" to watchlist))
    assertNull(repo.importBackup(Json.encodeToString(backup)))
    val state = withTimeout(5000) {
      repo.state.first { it.entries.last().fund.isQdii == true }
    }
    assertEquals("我的纳指", state.entries.last().fund.name)
    assertEquals("018044.OF · 场外基金 · QDII", state.entries.last().detailMeta())
    assertEquals(1, requests)
    assertNull(repo.renameFund("018044.OF", "海外定投"))
    val restarted = FundRepository(store, { now + 86400000 }, client)
    restarted.runDueChecksNow(setOf("018044.OF"))
    assertEquals(1, requests)
    assertEquals("海外定投", restarted.state.value.entries.last().fund.name)
    assertEquals(true, store.loadFunds().last().isQdii)
    assertEquals(true, restarted.state.value.entries.last().fund.isQdii)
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
