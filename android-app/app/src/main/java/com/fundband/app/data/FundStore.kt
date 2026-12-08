package com.fundband.app.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** 自选、档位、行情缓存与交易日历的本地持久化。 */
class FundStore(context: Context) {
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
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
  }
}
