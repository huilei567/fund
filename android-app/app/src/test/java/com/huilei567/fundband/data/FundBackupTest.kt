package com.huilei567.fundband.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class FundBackupTest {
  private val fund = SelectedFund("000001.OF", "华夏成长", FundKind.OpenEnd)
  private val other = SelectedFund("510300.SH", "沪深300", FundKind.Etf)
  private val code = fund.code
  private val trade = TradeRecord("buy", "2026-12-01", amount = "100")
  private val plan = DcaPlan("plan", "50", startDate = "2026-12-01")
  private val holding = HoldingRecord("2026-12-01", "75")
  private val history = ProfitHistory("2026-11-01", listOf(ProfitPrice(holding.date, 2.0)), 10)
  private val now = LocalDate.parse(holding.date).atStartOfDay(SHANGHAI_ZONE).toInstant().toEpochMilli()

  private fun repository(offline: Boolean): FundRepository {
    val http = OkHttpClient.Builder().addInterceptor { chain ->
      if (offline) throw IOException("offline")
      val body = when (chain.request().url.encodedPath) {
        "/pingzhongdata/000001.js" ->
          """var Data_netWorthTrend = [{"x":${now - 86400000},"y":1.0},{"x":$now,"y":2.0}];"""
        "/f10/lsjz" -> """{"ErrCode":0,"Data":{"LSJZList":[{"FSRQ":"${holding.date}","DWJZ":"2.0"}]}}"""
        else -> throw IOException("no calendar")
      }
      Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
        .code(200).message("OK").body(body.toResponseBody()).build()
    }.build()
    return FundRepository(memoryStore(), { now }, PublicFundClient(http))
  }

  @Test
  fun `import fetches prices and recomputes a plan without counting its snapshot twice`() = runBlocking {
    val source = source()
    source.saveTrades(code, emptyList())
    val repo = repository(offline = false)
    assertNull(repo.importBackup(source.exportBackup(now, setOf(code))))
    val state = withTimeout(5000) {
      repo.state.first { code in it.profitHistory && it.profitLoading.isEmpty() && it.entries.single().nav != null }
    }
    assertEquals(2.0, state.entries.single().nav?.value)
    assertTrue(state.trades.getValue(code).isEmpty())
    val holdings = state.holdings.getValue(code)
    assertEquals("25", holdings.single().shares)
    val daily = dailyProfit(holdings, state.profitHistory.getValue(code).prices)
    assertEquals("+25.00 元", formatProfit(daily.single().amount))
  }

  @Test
  fun `network errors after import keep the backed up position and user records`() = runBlocking {
    val repo = repository(offline = true)
    assertNull(repo.importBackup(source().exportBackup(now, setOf(code))))
    val state = withTimeout(5000) {
      repo.state.first { code in it.profitErrors && it.entries.single().nav?.status == QuoteStatus.Error }
    }
    assertEquals(listOf(holding), state.holdings[code])
    assertEquals(listOf(trade), state.trades[code])
    assertEquals(listOf(plan), state.dcaPlans[code])
  }

  @Test
  fun `importing a legacy snapshot without a ledger restores share differences`() = runBlocking {
    val source = memoryStore()
    source.saveWatchlistAndEntries(listOf(fund), emptyList())
    val snapshots = listOf(HoldingRecord("2026-11-30", "100"), holding)
    source.saveHoldings(code, snapshots)
    val repo = repository(offline = false)
    assertNull(repo.importBackup(source.exportBackup(now, setOf(code))))
    val state = withTimeout(5000) {
      repo.state.first { code in it.profitHistory && it.profitLoading.isEmpty() }
    }
    assertEquals(snapshots, state.holdings[code])
    assertEquals(listOf(TradeKind.Buy, TradeKind.Sell), state.trades.getValue(code).map { it.kind })
  }

  @Test
  fun `legacy snapshots reproduce positions and cash through partial and full sales`() {
    val snapshots = listOf(
      HoldingRecord("2026-12-01", "100"),
      HoldingRecord("2026-12-02", "150", "2"),
      HoldingRecord("2026-12-03", "80"),
      HoldingRecord("2026-12-04", "0", "-1"),
    )
    val trades = migrateHoldingsToTrades(snapshots.reversed())
    assertEquals(listOf("100", "50", "70", "80"), trades.filter { it.kind.isShareChanging }.map { it.shares })
    assertEquals(snapshots, buildHoldings(trades, emptyList()))
  }

  private fun source() = memoryStore().apply {
    saveWatchlistAndEntries(listOf(fund, other), listOf(FundEntry(fund, nav = QuoteRecord(2.0))))
    saveTrades(code, listOf(trade))
    saveDcaPlans(code, listOf(plan))
    saveHoldings(code, listOf(holding))
    saveTrades(other.code, listOf(trade))
    saveProfitHistory(code, history)
    saveCalendar(TradingCalendar())
    saveLastRefreshAt(10)
    saveMode(UpdateMode.EtfHourly)
  }

  @Test
  fun `selected backup restores user records offline without quotes or price history`() {
    val raw = source().exportBackup(20, setOf(code))
    val file = Json.decodeFromString<BackupFile>(raw)
    assertEquals(setOf("watchlist", "trades:$code", "dca:$code", "holdings:$code"), file.prefs.keys)
    val target = memoryStore()
    assertEquals(setOf(code), target.importBackup(raw).getOrThrow())
    assertEquals(listOf(FundEntry(fund)), target.loadEntries())
    assertEquals(listOf(trade), target.loadTrades(code))
    assertEquals(listOf(plan), target.loadDcaPlans(code))
    assertEquals(listOf(holding), target.loadHoldings(code))
    assertNull(target.loadProfitHistory(code))
  }

  @Test
  fun `legacy subset ignores stale caches and unrelated keys and keeps local order`() {
    val file = Json.decodeFromString<BackupFile>(source().exportBackup(20, setOf(code)))
    val legacy = file.copy(prefs = file.prefs + mapOf(
      "profit_history:$code" to Json.encodeToString(history),
      "quote_entries" to Json.encodeToString(listOf(FundEntry(fund, nav = QuoteRecord(1.0)))),
      "trades:${other.code}" to Json.encodeToString(listOf(trade)),
    ))
    val target = memoryStore()
    val local = FundEntry(fund, nav = QuoteRecord(3.0))
    target.saveWatchlistAndEntries(listOf(other, fund), listOf(local))
    target.saveProfitHistory(code, history.copy(checkedAtMs = 30))
    target.importBackup(Json.encodeToString(legacy)).getOrThrow()
    assertEquals(listOf(FundEntry(other), local), target.loadEntries())
    assertEquals(30L, target.loadProfitHistory(code)?.checkedAtMs)
    assertTrue(target.loadTrades(other.code).isEmpty())
  }

  @Test
  fun `full backup restores settings and rebuilds entries from watchlist`() {
    val raw = source().exportBackup(20)
    val file = Json.decodeFromString<BackupFile>(raw)
    assertEquals(setOf("watchlist", "update_mode", "trades:$code", "dca:$code", "holdings:$code",
      "trades:${other.code}"), file.prefs.keys)
    val target = memoryStore()
    target.importBackup(raw).getOrThrow()
    assertEquals(listOf(FundEntry(fund), FundEntry(other)), target.loadEntries())
    assertEquals(UpdateMode.EtfHourly, target.loadMode())
  }

  @Test
  fun `watchlist overflow rejects the import without writing orphan records`() {
    val target = memoryStore()
    val existing = (2..6).map { fund.copy(code = "00000$it.OF") }
    target.saveWatchlistAndEntries(existing, emptyList())
    assertTrue(target.importBackup(source().exportBackup(now, setOf(code))).isFailure)
    assertEquals(existing, target.loadFunds())
    assertTrue(target.loadTrades(code).isEmpty())
  }

  @Test
  fun `bad input never clears existing data`() {
    val target = source()
    val original = target.exportBackup(20)
    val file = Json.decodeFromString<BackupFile>(original)
    val invalid = listOf(
      file.copy(scope = "unknown"),
      file.copy(app = "unknown"),
      file.copy(schema = 99),
      file.copy(prefs = mapOf("watchlist" to "broken")),
      file.copy(prefs = file.prefs + ("trades:$code" to "broken")),
    )
    for (bad in invalid) {
      assertTrue(target.importBackup(Json.encodeToString(bad)).isFailure)
      assertEquals(original, target.exportBackup(20))
    }
    assertTrue(target.importBackup("""{"prefs":{"watchlist":"[]"}}""").isFailure)
    assertEquals(original, target.exportBackup(20))
  }
}
