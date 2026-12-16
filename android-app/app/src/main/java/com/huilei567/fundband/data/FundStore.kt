package com.huilei567.fundband.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** 自选、档位、行情缓存与交易日历的本地持久化。 */
class FundStore internal constructor(private val prefs: SharedPreferences) {
  constructor(context: Context) : this(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

  private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

  fun loadFunds(): List<SelectedFund> =
    decodeList(FUNDS_KEY, SelectedFund.serializer())

  fun saveFunds(funds: List<SelectedFund>) {
    prefs.edit { putString(FUNDS_KEY, json.encodeToString(ListSerializer(SelectedFund.serializer()), funds)) }
  }

  fun loadMode(): UpdateMode = UpdateMode.fromWire(prefs.getString(MODE_KEY, null))

  fun saveMode(mode: UpdateMode) {
    prefs.edit { putString(MODE_KEY, mode.wire) }
  }

  fun loadEntries(): List<FundEntry> = decodeList(ENTRIES_KEY, FundEntry.serializer())

  fun saveEntries(entries: List<FundEntry>) {
    prefs.edit { putString(ENTRIES_KEY, json.encodeToString(ListSerializer(FundEntry.serializer()), entries)) }
  }

  fun loadCalendar(): TradingCalendar? {
    val raw = prefs.getString(CALENDAR_KEY, null) ?: return null
    return runCatching { json.decodeFromString(TradingCalendar.serializer(), raw) }.getOrNull()
  }

  fun saveCalendar(calendar: TradingCalendar) {
    prefs.edit { putString(CALENDAR_KEY, json.encodeToString(TradingCalendar.serializer(), calendar)) }
  }

  fun loadHoldings(code: String): List<HoldingRecord> = decodeList("holdings:$code", HoldingRecord.serializer())

  fun saveHoldings(code: String, records: List<HoldingRecord>) {
    prefs.edit { putString("holdings:$code", json.encodeToString(ListSerializer(HoldingRecord.serializer()), records)) }
  }

  fun loadTrades(code: String): List<TradeRecord> = decodeList("trades:$code", TradeRecord.serializer())

  fun saveTrades(code: String, records: List<TradeRecord>) {
    prefs.edit { putString("trades:$code", json.encodeToString(ListSerializer(TradeRecord.serializer()), records)) }
  }

  fun loadDcaPlans(code: String): List<DcaPlan> = decodeList("dca:$code", DcaPlan.serializer())

  fun saveDcaPlans(code: String, plans: List<DcaPlan>) {
    prefs.edit { putString("dca:$code", json.encodeToString(ListSerializer(DcaPlan.serializer()), plans)) }
  }

  private fun isBackupRecord(key: String, codes: Set<String>?): Boolean =
    key.substringBefore(':') in RECORD_TYPES && (codes == null || key.substringAfter(':') in codes)

  fun exportBackup(nowMs: Long, codes: Set<String>? = null): String {
    val funds = loadFunds().filter { codes == null || it.code in codes }
    val dump = mutableMapOf(FUNDS_KEY to json.encodeToString(funds))
    if (codes == null) dump[MODE_KEY] = loadMode().wire
    for ((key, value) in prefs.all) {
      if (isBackupRecord(key, codes)) dump[key] = value.toString()
    }
    val scope = if (codes == null) BACKUP_SCOPE_ALL else BACKUP_SCOPE_FUNDS
    return json.encodeToString(BackupFile(app = BACKUP_APP, exportedAtMs = nowMs, prefs = dump, scope = scope))
  }

  /** 先校验用户记录，再一次性写入。旧备份里的行情和历史净值不参与恢复。 */
  fun importBackup(raw: String): Result<Set<String>> = runCatching {
    val file = runCatching { json.decodeFromString<BackupFile>(raw) }.getOrNull()
      ?: error("备份文件无法解析")
    require(file.app == BACKUP_APP) { "不是本应用的备份文件" }
    require(file.schema > 0) { "备份文件版本无效" }
    require(file.schema <= BACKUP_SCHEMA) { "备份文件版本过新，请先升级应用" }
    require(file.scope == BACKUP_SCOPE_FUNDS || file.scope == BACKUP_SCOPE_ALL) { "无法识别备份范围" }
    val full = file.scope == BACKUP_SCOPE_ALL
    val incoming = runCatching {
      json.decodeFromString<List<SelectedFund>>(file.prefs.getValue(FUNDS_KEY))
    }.getOrNull() ?: error("备份中的自选列表无法解析")
    require(full || incoming.isNotEmpty()) { "备份文件里没有基金" }
    require(incoming.all { FUND_CODE_PATTERN.matches(it.code) }) { "备份中的基金代码无效" }

    val current = if (full) emptyList() else loadFunds()
    val funds = (current + incoming).distinctBy { it.code }
    require(funds.size <= MAX_SELECTED_FUNDS) { "导入后超过 $MAX_SELECTED_FUNDS 只基金，请先减少自选" }
    val codes = incoming.map { it.code }.toSet()
    val records = file.prefs.filterKeys { isBackupRecord(it, if (full) null else codes) }
    for ((key, value) in records) {
      val type = RECORD_TYPES.getValue(key.substringBefore(':'))
      runCatching { json.decodeFromString(type, value) }.getOrElse { error("备份中的基金记录无法解析") }
    }
    val entries = reconcileEntries(funds, if (full) emptyList() else loadEntries())
    prefs.edit {
      if (full) {
        clear()
        file.prefs[MODE_KEY]?.let { putString(MODE_KEY, it) }
      }
      for ((key, value) in records) putString(key, value)
      putString(FUNDS_KEY, json.encodeToString(funds))
      putString(ENTRIES_KEY, json.encodeToString(entries))
    }
    codes
  }

  fun loadProfitHistory(code: String): ProfitHistory? {
    val raw = prefs.getString("profit_history:$code", null) ?: return null
    return runCatching { json.decodeFromString(ProfitHistory.serializer(), raw) }.getOrNull()
  }

  fun saveProfitHistory(code: String, history: ProfitHistory) {
    prefs.edit { putString("profit_history:$code", json.encodeToString(ProfitHistory.serializer(), history)) }
  }

  fun lastRefreshAtMs(): Long? = prefs.getLong(LAST_REFRESH_KEY, 0L).takeIf { it > 0L }

  fun saveLastRefreshAt(ms: Long) {
    prefs.edit { putLong(LAST_REFRESH_KEY, ms) }
  }

  /** 按当前自选顺序整理缓存：保留已有记录，新基金补空记录，已删除基金丢弃。 */
  fun reconcileEntries(funds: List<SelectedFund>, entries: List<FundEntry>): List<FundEntry> {
    val byCode = entries.associateBy { it.fund.code }
    return funds.map { fund ->
      val existing = byCode[fund.code]
      if (existing == null) FundEntry(fund = fund)
      else existing.copy(fund = fund)
    }
  }

  fun saveWatchlistAndEntries(funds: List<SelectedFund>, entries: List<FundEntry>) {
    saveFunds(funds)
    saveEntries(reconcileEntries(funds, entries))
  }

  private fun <T> decodeList(key: String, serializer: kotlinx.serialization.KSerializer<T>): List<T> {
    val raw = prefs.getString(key, null) ?: return emptyList()
    return runCatching { json.decodeFromString(ListSerializer(serializer), raw) }.getOrElse { emptyList() }
  }

  private companion object {
    const val PREFS_NAME = "fundband"
    const val FUNDS_KEY = "watchlist"
    const val MODE_KEY = "update_mode"
    const val ENTRIES_KEY = "quote_entries"
    const val CALENDAR_KEY = "trading_calendar"
    const val LAST_REFRESH_KEY = "last_refresh_at"
    const val BACKUP_APP = "fund-band"
    const val BACKUP_SCHEMA = 1
    const val BACKUP_SCOPE_ALL = "all"
    const val BACKUP_SCOPE_FUNDS = "funds"
    val RECORD_TYPES = mapOf(
      "trades" to ListSerializer(TradeRecord.serializer()),
      "dca" to ListSerializer(DcaPlan.serializer()),
      "holdings" to ListSerializer(HoldingRecord.serializer()),
    )
  }
}

@kotlinx.serialization.Serializable
data class BackupFile(
  val schema: Int = 1,
  val app: String,
  val exportedAtMs: Long = 0,
  val prefs: Map<String, String> = emptyMap(),
  /** all = 全量备份（导入覆盖）；funds = 自选页选中的几只（导入合并） */
  val scope: String = "all",
)
