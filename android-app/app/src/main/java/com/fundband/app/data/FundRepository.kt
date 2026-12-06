package com.fundband.app.data

import android.content.Context
import com.fundband.app.BuildConfig
import com.fundband.app.schedule.QuoteKind
import com.fundband.app.schedule.RefreshTarget
import com.fundband.app.schedule.SchedulePlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

data class ApiPermissionResult(
  val label: String,
  val ok: Boolean,
  val detail: String,
)

data class FundAppState(
  val entries: List<FundEntry> = emptyList(),
  val mode: UpdateMode = UpdateMode.Daily,
  val tokenConfigured: Boolean = false,
  val refreshing: Boolean = false,
  val lastRefreshAtMs: Long? = null,
  val bandConnected: Boolean = false,
  val bandChecking: Boolean = false,
  val calendarTodayKnown: Boolean = false,
  val permissionResults: List<ApiPermissionResult> = emptyList(),
  val permissionChecking: Boolean = false,
  val notice: String? = null,
)

/**
 * 自选、行情缓存与检查调度的唯一入口。所有网络请求串行执行，
 * 手动检查与后台 Worker 都走同一套到期判断。
 */
class FundRepository(
  context: Context,
  private val clock: () -> Long = System::currentTimeMillis,
  private val client: TushareClient = TushareClient(),
) {
  private val appContext = context.applicationContext
  private val store = FundStore(appContext)
  private val tokenStore = TokenStore(appContext)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val refreshMutex = Mutex()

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
    scope.launch {
      if (name.isBlank()) resolveFundName(code, kind)
      refresh(manual = true, onlyCodes = setOf(code))
    }
    return null
  }

  private suspend fun resolveFundName(code: String, kind: FundKind) {
    val token = tokenStore.load() ?: return
    val lookup =
      runCatching { client.fundBasic(token, code, kind) }
        .getOrNull()
        ?.takeIf { it.name.isNotBlank() }
        ?: return
    val entries =
      _state.value.entries.map { entry ->
        if (entry.fund.code != code) entry
        else entry.copy(fund = entry.fund.copy(name = lookup.name.take(MAX_FUND_NAME_LENGTH)))
      }
    persistQuietly(entries, _state.value)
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
    _state.value = _state.value.copy(mode = mode)
    scope.launch { runDueChecks() }
  }

  /** 调试入口：不配置 Token 也能先验证 APK ↔ RPK 链路与手环排版。 */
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

  fun setBandConnected(connected: Boolean) {
    _state.value = _state.value.copy(bandConnected = connected, bandChecking = false)
  }

  fun setBandChecking(checking: Boolean) {
    _state.value = _state.value.copy(bandChecking = checking)
  }

  fun clearNotice() {
    if (_state.value.notice != null) _state.value = _state.value.copy(notice = null)
  }

  private fun notify(text: String) {
    _state.value = _state.value.copy(notice = text)
  }

  // ---------------------------------------------------------------- Token

  fun saveToken(token: String) {
    tokenStore.save(token)
    _state.value = _state.value.copy(tokenConfigured = tokenStore.hasToken())
    if (token.isNotBlank()) scope.launch { refresh(manual = true) }
  }

  fun clearToken() {
    tokenStore.clear()
    _state.value = _state.value.copy(tokenConfigured = false)
  }

  // ---------------------------------------------------------------- 检查入口

  fun requestManualRefresh() {
    scope.launch { refresh(manual = true) }
  }

  fun runDueChecks(onlyCodes: Set<String> = emptySet()) {
    scope.launch { refresh(manual = false, onlyCodes = onlyCodes) }
  }

  /** WorkManager 使用：在 Worker 的生命周期内完成检查，避免任务被提前回收。 */
  suspend fun runDueChecksNow(onlyCodes: Set<String> = emptySet()) {
    refresh(manual = false, onlyCodes = onlyCodes)
  }

  fun checkPermissions() {
    if (_state.value.permissionChecking) return
    _state.value = _state.value.copy(permissionChecking = true, permissionResults = emptyList())
    scope.launch {
      val token = tokenStore.load()
      if (token == null) {
        _state.value =
          _state.value.copy(
            permissionChecking = false,
            permissionResults =
              listOf(
                ApiPermissionResult("正式净值 fund_nav", false, "未填写 Token"),
                ApiPermissionResult("交易日历 trade_cal", false, "未填写 Token"),
                ApiPermissionResult("ETF 行情 rt_etf_k", false, "未填写 Token"),
              ),
          )
        return@launch
      }
      val today = ZonedDateTime.now().withZoneSameInstant(SHANGHAI_ZONE).toLocalDate()
      val navCode = _state.value.entries.firstOrNull()?.fund?.code ?: "000001.OF"
      val etfCode = _state.value.entries.firstOrNull { it.fund.kind == FundKind.Etf }?.fund?.code ?: "510300.SH"
      val results = mutableListOf<ApiPermissionResult>()
      results += probe("正式净值 fund_nav") { client.fundNav(token, navCode, today.minusDays(10), today) }
      results += probe("交易日历 trade_cal") { client.tradeCalendar(token, today, today.plusDays(7)) }
      results += probe("ETF 行情 rt_etf_k") { client.etfQuote(token, etfCode) }
      _state.value = _state.value.copy(permissionChecking = false, permissionResults = results)
    }
  }

  private suspend fun probe(label: String, block: suspend () -> Any): ApiPermissionResult =
    try {
      val data = block()
      val empty = data is Collection<*> && data.isEmpty()
      ApiPermissionResult(label, true, if (empty) "可用（区间内无记录）" else "可用")
    } catch (error: TushareException) {
      ApiPermissionResult(label, false, permissionDetail(error))
    } catch (error: Exception) {
      ApiPermissionResult(label, false, error.message ?: "请求失败")
    }

  private fun permissionDetail(error: TushareException): String {
    val message = error.message.orEmpty()
    return when {
      error.code == 2002 || message.contains("权限") -> "无权限或积分不足"
      message.contains("频率") || message.contains("每分钟") -> "触发频率限制"
      else -> message.ifBlank { "接口错误 ${error.code}" }
    }
  }

  // ---------------------------------------------------------------- 刷新

  private suspend fun refresh(manual: Boolean, onlyCodes: Set<String> = emptySet()) {
    if (refreshMutex.isLocked) {
      if (manual) notify("正在检查，请稍候")
      return
    }
    refreshMutex.withLock {
      val token = tokenStore.load()
      if (token == null) {
        if (manual) notify("请先在设置中填写 Tushare Token")
        return
      }
      val now = clock()
      val zoned = Instant.ofEpochMilli(now).atZone(SHANGHAI_ZONE)
      _state.value = _state.value.copy(refreshing = true)
      try {
        val calendar = ensureCalendar(token, zoned)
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
        var entries = snapshot.entries
        var succeeded = 0
        var failed = 0
        for (target in targets) {
          val entry = entries.firstOrNull { it.fund.code == target.code } ?: continue
          val existing = if (target.kind == QuoteKind.Nav) entry.nav else entry.quote
          if (!manual && isWithinMergeWindow(now, existing)) continue
          val outcome =
            try {
              fetchTarget(token, target, now)
            } catch (error: Exception) {
              FetchOutcome(record = null, error = error.message ?: "检查失败")
            }
          entries =
            entries.map { current ->
              if (current.fund.code != target.code) current
              else applyOutcome(current, target, outcome, now)
            }
          if (outcome.record != null) succeeded++ else failed++
          store.saveEntries(entries)
          _state.value = _state.value.copy(entries = entries)
        }
        val finalState = _state.value
        _state.value =
          finalState.copy(
            entries = entries,
            lastRefreshAtMs = if (succeeded > 0) clock() else finalState.lastRefreshAtMs,
            calendarTodayKnown = calendar.days[zoned.toLocalDate().toString()] != null,
            notice =
              when {
                manual && failed > 0 && succeeded > 0 -> "部分基金检查失败"
                manual && failed > 0 && succeeded == 0 -> "检查失败，保留上次有效值"
                manual && succeeded > 0 -> "已检查 $succeeded 项"
                else -> finalState.notice
              },
          )
      } finally {
        _state.value = _state.value.copy(refreshing = false)
      }
    }
  }

  private class FetchOutcome(val record: QuoteRecord?, val error: String? = null)

  private suspend fun fetchTarget(token: String, target: RefreshTarget, nowMs: Long): FetchOutcome {
    val code = target.code
    return when (target.kind) {
      QuoteKind.Nav -> {
        val today = Instant.ofEpochMilli(nowMs).atZone(SHANGHAI_ZONE).toLocalDate()
        val rows = client.fundNav(token, code, today.minusDays(35), today)
        if (rows.isEmpty()) FetchOutcome(record = null, error = "未返回净值")
        else FetchOutcome(record = NavCalculator.record(rows, target.targetNavDate, nowMs))
      }
      QuoteKind.Etf -> {
        val rows = client.etfQuote(token, code)
        val row = rows.firstOrNull() ?: return FetchOutcome(null, "未返回场内行情")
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

  private suspend fun ensureCalendar(token: String, zoned: ZonedDateTime): TradingCalendar {
    val today = zoned.toLocalDate()
    val cached = store.loadCalendar()
    if (cached != null && coversCalendar(cached, today)) return cached
    return try {
      val days = client.tradeCalendar(token, today.minusDays(5), today.plusDays(30))
      val calendar = TradingCalendar(days.mapKeys { it.key.toString() }, clock())
      store.saveCalendar(calendar)
      calendar
    } catch (error: Exception) {
      cached ?: TradingCalendar()
    }
  }

  private fun coversCalendar(calendar: TradingCalendar, today: LocalDate): Boolean =
    calendar.days.containsKey(today.toString()) &&
      calendar.days.containsKey(today.plusDays(7).toString())

  private fun updateCalendarKnown(calendar: TradingCalendar, zoned: ZonedDateTime) {
    _state.value = _state.value.copy(calendarTodayKnown = calendar.days[zoned.toLocalDate().toString()] != null)
  }

  // ---------------------------------------------------------------- 持久化与状态

  private fun loadInitialState(): FundAppState {
    val entries = store.loadEntries()
    val calendar = store.loadCalendar()
    return FundAppState(
      entries = entries,
      mode = store.loadMode(),
      tokenConfigured = tokenStore.hasToken(),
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
    _state.value = _state.value.copy(entries = entries)
  }

  private fun persistQuietly(entries: List<FundEntry>, previous: FundAppState) {
    store.saveWatchlistAndEntries(entries.map { it.fund }, entries)
    _state.value = previous.copy(entries = entries)
  }

  private fun seedDemoEntries() {
    demoSeeded = true
    val demos = demoEntries(clock())
    store.saveWatchlistAndEntries(demos.map { it.fund }, demos)
    _state.value = _state.value.copy(entries = store.reconcileEntries(demos.map { it.fund }, demos))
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
  }
}
