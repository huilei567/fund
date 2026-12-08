package com.fundband.app.data

import android.content.Context
import com.fundband.app.BuildConfig
import com.fundband.app.schedule.QuoteKind
import com.fundband.app.schedule.RefreshTarget
import com.fundband.app.schedule.SchedulePlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

data class DataSourceResult(
  val label: String,
  val ok: Boolean,
  val detail: String,
)

data class FundAppState(
  val entries: List<FundEntry> = emptyList(),
  val mode: UpdateMode = UpdateMode.Daily,
  val refreshing: Boolean = false,
  val lastRefreshAtMs: Long? = null,
  val bandConnected: Boolean = false,
  val bandChecking: Boolean = false,
  val bandConnectionDetail: String? = null,
  val calendarTodayKnown: Boolean = false,
  val dataSourceResults: List<DataSourceResult> = emptyList(),
  val dataSourceChecking: Boolean = false,
  val notice: String? = null,
  val holdings: Map<String, List<HoldingRecord>> = emptyMap(),
  val profitHistory: Map<String, ProfitHistory> = emptyMap(),
  val profitLoading: Set<String> = emptySet(),
  val profitErrors: Set<String> = emptySet(),
)

/** 自选、行情缓存与检查调度的入口。手动检查与后台 Worker 共用刷新流程。 */
class FundRepository(
  context: Context,
  private val clock: () -> Long = System::currentTimeMillis,
  private val client: PublicFundClient = PublicFundClient(),
) {
  private val appContext = context.applicationContext
  private val store = FundStore(appContext)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val refreshMutex = Mutex()
  private val profitMutex = Mutex()

  private val _state = MutableStateFlow(loadInitialState())
  val state: StateFlow<FundAppState> = _state.asStateFlow()

  private var demoSeeded = false

  fun start() {
    scope.launch {
      if (BuildConfig.DEMO && !demoSeeded && _state.value.entries.isEmpty()) seedDemoEntries()
      runDueChecks(onlyCodes = emptySet())
    }
  }

  // ---------------------------------------------------------------- 自选维护

  fun addFund(rawCode: String, name: String, kind: FundKind): String? {
    val code = normalizeFundCode(rawCode, kind)
    validateFundInput(rawCode, name, kind)?.let { return it }
    val current = _state.value
    if (current.entries.size >= MAX_SELECTED_FUNDS) return "最多添加 $MAX_SELECTED_FUNDS 只基金"
    if (current.entries.any { it.fund.code == code }) return "该基金已在自选中"
    val displayName = name.trim().ifBlank { "基金 ${code.take(6)}" }
    val fund = SelectedFund(code = code, name = displayName, kind = kind)
    val entries = current.entries + FundEntry(fund = fund)
    persist(entries)
    val holdings = store.loadHoldings(code)
    if (holdings.isNotEmpty()) {
      val history = store.loadProfitHistory(code)
      _state.update {
        it.copy(
          holdings = it.holdings + (code to holdings),
          profitHistory = if (history == null) it.profitHistory else it.profitHistory + (code to history),
        )
      }
    }
    scope.launch {
      if (name.isBlank()) resolveFundName(code)
      refresh(manual = true, onlyCodes = setOf(code))
    }
    return null
  }

  private suspend fun resolveFundName(code: String) {
    val name = runCatching { client.fundName(code) }.getOrNull() ?: return
    val current = _state.value
    val entries = current.entries.map { entry ->
      if (entry.fund.code != code || entry.fund.name != "基金 ${code.take(6)}") entry
      else entry.copy(fund = entry.fund.copy(name = name.take(MAX_FUND_NAME_LENGTH)))
    }
    persist(entries)
  }

  fun removeFund(code: String) {
    val current = _state.value
    val entries = current.entries.filterNot { it.fund.code == code }
    persist(entries)
  }

  fun moveFund(code: String, offset: Int) {
    val current = _state.value
    val index = current.entries.indexOfFirst { it.fund.code == code }
    if (index < 0) return
    val target = index + offset
    if (target !in current.entries.indices) return
    val entries = current.entries.toMutableList()
    val item = entries.removeAt(index)
    entries.add(target, item)
    persist(entries)
  }

  fun setMode(mode: UpdateMode) {
    if (_state.value.mode == mode) return
    store.saveMode(mode)
    _state.update { it.copy(mode = mode) }
    scope.launch { runDueChecks() }
  }

  /** 调试入口：使用示例行情验证 APK ↔ RPK 链路与手环排版。 */
  fun loadDemoData() {
    if (!BuildConfig.DEBUG) return
    val current = _state.value.entries
    val additions =
      demoEntries(clock())
        .filterNot { demo -> current.any { it.fund.code == demo.fund.code } }
        .take((MAX_SELECTED_FUNDS - current.size).coerceAtLeast(0))
    if (additions.isEmpty()) {
      notify("示例基金已在自选中")
      return
    }
    persist(current + additions)
    notify("已载入 ${additions.size} 只示例基金")
  }

  fun setBandConnected(connected: Boolean, detail: String? = null) {
    _state.update { it.copy(bandConnected = connected, bandChecking = false, bandConnectionDetail = detail) }
  }

  fun setBandChecking(checking: Boolean) {
    _state.update { it.copy(bandChecking = checking) }
  }

  fun clearNotice() {
    _state.update { it.copy(notice = null) }
  }

  private fun notify(text: String) {
    _state.update { it.copy(notice = text) }
  }

  // ---------------------------------------------------------------- 检查入口

  fun requestManualRefresh() {
    scope.launch { refresh(manual = true) }
  }

  fun saveHolding(code: String, date: String, shares: String, cash: String): String? {
    val today = Instant.ofEpochMilli(clock()).atZone(SHANGHAI_ZONE).toLocalDate()
    validateHolding(date, shares, cash, today)?.let { return it }
    if (_state.value.entries.none { it.fund.code == code }) return "该基金已移出自选"
    val record = HoldingRecord(
      date.trim(),
      shares.trim().toBigDecimal().stripTrailingZeros().toPlainString(),
      cash.trim().ifEmpty { "0" }.toBigDecimal().stripTrailingZeros().toPlainString(),
    )
    val records = _state.value.holdings[code].orEmpty().filterNot { it.date == record.date } + record
    saveHoldings(code, records.sortedBy { it.date })
    refreshProfit(code)
    return null
  }

  fun removeHolding(code: String, date: String) {
    saveHoldings(code, _state.value.holdings[code].orEmpty().filterNot { it.date == date })
  }

  private fun saveHoldings(code: String, records: List<HoldingRecord>) {
    store.saveHoldings(code, records)
    _state.update { it.copy(holdings = it.holdings + (code to records)) }
  }

  fun refreshProfit(code: String? = null, force: Boolean = false) {
    scope.launch {
      profitMutex.withLock {
        val state = _state.value
        val now = Instant.ofEpochMilli(clock()).atZone(SHANGHAI_ZONE)
        val requests = state.entries.mapNotNull { entry ->
          val fund = entry.fund
          if (code != null && code != fund.code) return@mapNotNull null
          val first = state.holdings[fund.code]?.firstOrNull()?.date?.let(FundFormat::parseDate) ?: return@mapNotNull null
          val from = first.minusDays(35)
          val cache = state.profitHistory[fund.code]
          val end = if (fund.kind == FundKind.Etf && now.toLocalTime() < LocalTime.of(15, 0)) {
            now.toLocalDate().minusDays(1)
          } else {
            now.toLocalDate()
          }
          if (!force && cache != null && cache.from <= from.toString() &&
            clock() - cache.checkedAtMs in 0 until PROFIT_REFRESH_MS
          ) return@mapNotNull null
          Triple(fund, from, end)
        }
        val codes = requests.map { it.first.code }.toSet()
        _state.update { it.copy(profitLoading = codes, profitErrors = it.profitErrors - codes) }
        try {
          for ((fund, from, end) in requests) {
            try {
              val cached = _state.value.profitHistory[fund.code]?.takeIf { it.from <= from.toString() }
              val last = cached?.prices?.lastOrNull()?.date?.let(FundFormat::parseDate)
              val requestStart = if (last == null) from else maxOf(from, last.minusDays(7))
              val prices = client.profitPrices(fund, requestStart, end)
              if (prices.isEmpty() && cached == null) {
                _state.update { it.copy(profitErrors = it.profitErrors + fund.code) }
                continue
              }
              val merged = (cached?.prices.orEmpty() + prices)
                .associateBy { it.date }.values.sortedBy { it.date }
              val history = ProfitHistory(from.toString(), merged, clock())
              store.saveProfitHistory(fund.code, history)
              _state.update { it.copy(profitHistory = it.profitHistory + (fund.code to history)) }
            } catch (error: CancellationException) {
              throw error
            } catch (_: Exception) {
              _state.update { it.copy(profitErrors = it.profitErrors + fund.code) }
            } finally {
              _state.update { it.copy(profitLoading = it.profitLoading - fund.code) }
            }
          }
        } finally {
          _state.update { it.copy(profitLoading = emptySet()) }
        }
      }
    }
  }

  fun runDueChecks(onlyCodes: Set<String> = emptySet()) {
    scope.launch { refresh(manual = false, onlyCodes = onlyCodes) }
  }

  /** WorkManager 使用：在 Worker 的生命周期内完成检查，避免任务被提前回收。 */
  suspend fun runDueChecksNow(onlyCodes: Set<String> = emptySet()) {
    refresh(manual = false, onlyCodes = onlyCodes)
  }

  fun checkDataSources() {
    if (_state.value.dataSourceChecking) return
    _state.update { it.copy(dataSourceChecking = true, dataSourceResults = emptyList()) }
    scope.launch {
      try {
        val today = Instant.ofEpochMilli(clock()).atZone(SHANGHAI_ZONE).toLocalDate()
        val results = listOf(
          probe("正式净值") { client.fundNav("000001.OF", today.minusDays(10), today).isNotEmpty() },
          probe("交易日历") { today in client.tradeCalendar(today, today.plusDays(7)) },
          probe("ETF 行情") { client.etfQuote("510300.SH") != null },
        )
        _state.update { it.copy(dataSourceResults = results) }
      } finally {
        _state.update { it.copy(dataSourceChecking = false) }
      }
    }
  }

  private suspend fun probe(label: String, block: suspend () -> Boolean): DataSourceResult =
    try {
      val available = block()
      DataSourceResult(label, available, if (available) "可用" else "暂无数据")
    } catch (error: CancellationException) {
      throw error
    } catch (error: Exception) {
      DataSourceResult(label, false, "请求失败")
    }

  // ---------------------------------------------------------------- 刷新

  private suspend fun refresh(manual: Boolean, onlyCodes: Set<String> = emptySet()) {
    if (onlyCodes.isEmpty() && refreshMutex.isLocked) {
      if (manual) notify("正在检查，请稍候")
      return
    }
    refreshMutex.withLock {
      if (_state.value.entries.isEmpty()) {
        if (manual) notify("请先添加自选基金")
        return
      }
      val now = clock()
      val zoned = Instant.ofEpochMilli(now).atZone(SHANGHAI_ZONE)
      _state.update { it.copy(refreshing = true) }
      try {
        val calendar = ensureCalendar(zoned)
        val snapshot = _state.value
        val entriesByCode = snapshot.entries.associateBy { it.fund.code }
        val targets =
          SchedulePlanner.plan(
            now = zoned,
            mode = snapshot.mode,
            funds = snapshot.entries.map { it.fund },
            entries = entriesByCode,
            calendar = calendar,
            manual = manual,
            onlyCodes = onlyCodes,
          )
        if (targets.isEmpty()) {
          if (manual) notify("当前没有到期的检查")
          updateCalendarKnown(calendar, zoned)
          return
        }
        var succeeded = 0
        var failed = 0
        for (target in targets) {
          val entry = _state.value.entries.firstOrNull { it.fund.code == target.code } ?: continue
          val existing = if (target.kind == QuoteKind.Nav) entry.nav else entry.quote
          if (!manual && isWithinMergeWindow(now, existing)) continue
          val outcome =
            try {
              fetchTarget(target, now)
            } catch (error: CancellationException) {
              throw error
            } catch (error: Exception) {
              FetchOutcome(record = null, error = error.message ?: "检查失败")
            }
          val entries =
            _state.value.entries.map { current ->
              if (current.fund.code != target.code) current
              else applyOutcome(current, target, outcome, now)
            }
          if (outcome.record != null) succeeded++ else failed++
          store.saveEntries(entries)
          _state.update { it.copy(entries = entries) }
        }
        val lastSuccess = clock().takeIf { succeeded > 0 }
        _state.update { finalState ->
          finalState.copy(
            lastRefreshAtMs = lastSuccess ?: finalState.lastRefreshAtMs,
            calendarTodayKnown = calendar.days[zoned.toLocalDate().toString()] != null,
            notice =
              when {
                manual && failed > 0 && succeeded > 0 -> "部分基金检查失败"
                manual && failed > 0 && succeeded == 0 -> "检查失败，保留上次有效值"
                manual && succeeded > 0 -> "已检查 $succeeded 项"
                else -> finalState.notice
              },
          )
        }
      } finally {
        _state.update { it.copy(refreshing = false) }
      }
    }
  }

  private class FetchOutcome(val record: QuoteRecord?, val error: String? = null)

  private suspend fun fetchTarget(target: RefreshTarget, nowMs: Long): FetchOutcome {
    val code = target.code
    return when (target.kind) {
      QuoteKind.Nav -> {
        val today = Instant.ofEpochMilli(nowMs).atZone(SHANGHAI_ZONE).toLocalDate()
        val rows = client.fundNav(code, today.minusDays(35), today)
        if (rows.isEmpty()) FetchOutcome(record = null, error = "未返回净值")
        else FetchOutcome(record = NavCalculator.record(rows, target.targetNavDate, nowMs))
      }
      QuoteKind.Etf -> {
        val row = client.etfQuote(code) ?: return FetchOutcome(null, "未返回场内行情")
        FetchOutcome(record = EtfCalculator.record(row.close, row.preClose, row.tradeTime, nowMs))
      }
    }
  }

  private fun applyOutcome(
    entry: FundEntry,
    target: RefreshTarget,
    outcome: FetchOutcome,
    nowMs: Long,
  ): FundEntry {
    val existing = if (target.kind == QuoteKind.Nav) entry.nav else entry.quote
    val merged =
      when {
        outcome.record == null ->
          existing?.copy(lastCheckedAtMs = nowMs, status = QuoteStatus.Error)
            ?: QuoteRecord(lastCheckedAtMs = nowMs, status = QuoteStatus.Error)
        existing == null -> outcome.record
        outcome.record.isNotOlderThan(existing) -> outcome.record
        else -> existing
      }
    val attemptSlot = if (outcome.record != null && !target.manual) target.slotKey else entry.navAttemptSlot
    val quoteAttempt = if (outcome.record != null && !target.manual) target.slotKey else entry.quoteAttemptSlot
    return if (target.kind == QuoteKind.Nav) {
      entry.copy(nav = merged, navAttemptSlot = attemptSlot)
    } else {
      entry.copy(quote = merged, quoteAttemptSlot = quoteAttempt)
    }
  }

  private fun isWithinMergeWindow(nowMs: Long, record: QuoteRecord?): Boolean =
    record?.lastCheckedAtMs?.let { nowMs - it in 0 until MERGE_WINDOW_MS } ?: false

  private suspend fun ensureCalendar(zoned: ZonedDateTime): TradingCalendar {
    val today = zoned.toLocalDate()
    val cached = store.loadCalendar()
    if (cached != null && coversCalendar(cached, today)) return cached
    return try {
      val days = client.tradeCalendar(today.minusDays(5), today.plusDays(30))
      if (today !in days) return cached ?: TradingCalendar()
      val calendar = TradingCalendar(days.mapKeys { it.key.toString() }, clock())
      store.saveCalendar(calendar)
      calendar
    } catch (error: CancellationException) {
      throw error
    } catch (error: Exception) {
      cached ?: TradingCalendar()
    }
  }

  private fun coversCalendar(calendar: TradingCalendar, today: LocalDate): Boolean =
    calendar.days.containsKey(today.toString()) &&
      calendar.days.containsKey(today.plusDays(7).toString())

  private fun updateCalendarKnown(calendar: TradingCalendar, zoned: ZonedDateTime) {
    _state.update { it.copy(calendarTodayKnown = calendar.days[zoned.toLocalDate().toString()] != null) }
  }

  // ---------------------------------------------------------------- 持久化与状态

  private fun loadInitialState(): FundAppState {
    val entries = store.loadEntries()
    val calendar = store.loadCalendar()
    return FundAppState(
      entries = entries,
      mode = store.loadMode(),
      holdings = entries.associate { it.fund.code to store.loadHoldings(it.fund.code) },
      profitHistory = entries.mapNotNull { entry ->
        val code = entry.fund.code
        store.loadProfitHistory(code)?.let { code to it }
      }.toMap(),
      lastRefreshAtMs = store.lastRefreshAtMs(),
      calendarTodayKnown =
        calendar?.days?.containsKey(
          Instant.ofEpochMilli(clock()).atZone(SHANGHAI_ZONE).toLocalDate().toString(),
        ) == true,
    )
  }

  private fun persist(entries: List<FundEntry>) {
    val funds = entries.map { it.fund }
    store.saveWatchlistAndEntries(funds, entries)
    _state.update { it.copy(entries = entries) }
  }

  private fun seedDemoEntries() {
    demoSeeded = true
    val demos = demoEntries(clock())
    store.saveWatchlistAndEntries(demos.map { it.fund }, demos)
    _state.update { it.copy(entries = store.reconcileEntries(demos.map { entry -> entry.fund }, demos)) }
  }

  private fun demoEntries(now: Long): List<FundEntry> {
    val funds =
      listOf(
        SelectedFund("510300.SH", "沪深300ETF", FundKind.Etf),
        SelectedFund("510500.SH", "中证500ETF", FundKind.Etf),
        SelectedFund("000001.OF", "华夏成长", FundKind.OpenEnd),
      )
    return listOf(
      FundEntry(
        fund = funds[0],
        nav = QuoteRecord(4.2079, 1.20, "2026-12-04", now, QuoteStatus.Ok),
        quote = QuoteRecord(4.213, 1.26, "2026-12-04T15:00:00+08:00", now, QuoteStatus.Ok),
      ),
      FundEntry(
        fund = funds[1],
        nav = QuoteRecord(6.1182, -0.51, "2026-12-04", now, QuoteStatus.Ok),
        quote = QuoteRecord(6.087, -0.48, "2026-12-04T15:00:00+08:00", now, QuoteStatus.Ok),
      ),
      FundEntry(
        fund = funds[2],
        nav = QuoteRecord(1.2345, 0.62, "2026-12-04", now, QuoteStatus.Ok),
      ),
    )
  }

  companion object {
    private const val MERGE_WINDOW_MS = 5 * 60_000L
    private const val PROFIT_REFRESH_MS = 30 * 60_000L
  }
}
