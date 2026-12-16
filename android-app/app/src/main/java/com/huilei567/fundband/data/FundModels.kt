package com.huilei567.fundband.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate

/** 自选基金的展示类型。协议与本地缓存统一使用 wire 值。 */
@Serializable
enum class FundKind {
  @SerialName("open_end") OpenEnd,
  @SerialName("etf") Etf;

  val wire: String
    get() = when (this) {
      OpenEnd -> "open_end"
      Etf -> "etf"
    }

  val label: String
    get() = when (this) {
      OpenEnd -> "场外基金"
      Etf -> "ETF"
    }

  companion object {
    fun fromWire(value: String?): FundKind? = when (value) {
      "open_end" -> OpenEnd
      "etf" -> Etf
      else -> null
    }
  }
}

internal fun defaultFundName(code: String) = "基金 ${code.take(6)}"

@Serializable
data class SelectedFund(
  val code: String,
  val name: String,
  val kind: FundKind,
  val namePending: Boolean = name == defaultFundName(code),
  /** null 表示尚未查到分类，后续刷新时重试。 */
  val isQdii: Boolean? = null,
)

@Serializable
enum class UpdateMode {
  @SerialName("daily") Daily,
  @SerialName("etf_hourly") EtfHourly;

  val wire: String
    get() = when (this) {
      Daily -> "daily"
      EtfHourly -> "etf_hourly"
    }

  val label: String
    get() = when (this) {
      Daily -> "每日净值"
      EtfHourly -> "ETF 小时档"
    }

  companion object {
    fun fromWire(value: String?): UpdateMode = if (value == "etf_hourly") EtfHourly else Daily
  }
}

@Serializable
enum class QuoteStatus {
  @SerialName("ok") Ok,
  @SerialName("pending") Pending,
  @SerialName("error") Error;

  val wire: String
    get() = when (this) {
      Ok -> "ok"
      Pending -> "pending"
      Error -> "error"
    }
}

/**
 * 一条行情记录。`value` 对净值是单位净值，对 ETF 是场内最新价；
 * `asOf` 对净值是 `YYYY-MM-DD`，对场内价格是带 +08:00 偏移的 ISO 8601。
 */
@Serializable
data class QuoteRecord(
  val value: Double? = null,
  val changePct: Double? = null,
  val asOf: String? = null,
  val lastCheckedAtMs: Long? = null,
  val status: QuoteStatus = QuoteStatus.Error,
)

@Serializable
data class FundEntry(
  val fund: SelectedFund,
  val nav: QuoteRecord? = null,
  val quote: QuoteRecord? = null,
  /** 已尝试过的到期时点（例如 `nav:2026-12-05@21:00`），用于同一档位去重。 */
  val navAttemptSlot: String? = null,
  val quoteAttemptSlot: String? = null,
)

@Serializable
data class TradingCalendar(
  val days: Map<String, Boolean> = emptyMap(),
  val fetchedAtMs: Long = 0,
) {
  fun isTradingDay(date: LocalDate): Boolean =
    days[date.toString()] ?: (date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY)

  fun nextTradingDay(date: LocalDate): LocalDate {
    var next = date.plusDays(1)
    while (!isTradingDay(next)) next = next.plusDays(1)
    return next
  }
}

/** 自选代码使用带市场后缀的 6 位基金代码。 */
val FUND_CODE_PATTERN = Regex("""^\d{6}\.(OF|SH|SZ|BJ)$""")
private val BARE_FUND_CODE_PATTERN = Regex("""^\d{6}$""")

const val MAX_SELECTED_FUNDS = 5
const val MAX_FUND_NAME_LENGTH = 12

fun inferFundKind(raw: String): FundKind {
  val code = raw.trim().uppercase()
  return when (code.take(2)) {
    "15", "16", "18", "50", "51", "52", "56", "58" -> FundKind.Etf
    else -> FundKind.OpenEnd
  }
}

fun normalizeFundCode(raw: String, kind: FundKind = FundKind.OpenEnd): String {
  val code = raw.trim().uppercase()
  if (!BARE_FUND_CODE_PATTERN.matches(code)) return code
  return when (kind) {
    FundKind.OpenEnd -> "$code.OF"
    FundKind.Etf ->
      when (code.first()) {
        '5' -> "$code.SH"
        '1' -> "$code.SZ"
        else -> code
      }
  }
}

fun validateFundInput(codeRaw: String, nameRaw: String, kind: FundKind = FundKind.OpenEnd): String? {
  val code = normalizeFundCode(codeRaw, kind)
  val name = nameRaw.trim()
  return when {
    code.isEmpty() -> "请填写基金代码"
    !FUND_CODE_PATTERN.matches(code) ->
      if (kind == FundKind.Etf) "无法识别交易所，请补全 .SH 或 .SZ 后缀"
      else "请输入 6 位基金代码，或补全 .OF 后缀"
    kind == FundKind.Etf && !code.endsWith(".SH") && !code.endsWith(".SZ") ->
      "ETF 代码需以 .SH 或 .SZ 结尾"
    name.length > MAX_FUND_NAME_LENGTH -> "简称最多 $MAX_FUND_NAME_LENGTH 个字"
    else -> null
  }
}
