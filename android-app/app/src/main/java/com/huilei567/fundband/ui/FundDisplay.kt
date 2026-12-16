package com.huilei567.fundband.ui

import com.huilei567.fundband.data.FundEntry
import com.huilei567.fundband.data.FundFormat
import com.huilei567.fundband.data.FundKind
import com.huilei567.fundband.data.QuoteRecord
import com.huilei567.fundband.data.QuoteStatus
import com.huilei567.fundband.data.UpdateMode

/** 列表与详情的主行情选择：ETF 小时档优先场内价格，其余展示正式净值。 */
data class PrimaryQuote(
  val record: QuoteRecord?,
  val isEtfQuote: Boolean,
) {
  val sourceLabel: String get() = if (isEtfQuote) "场内" else "净值"

  fun asOfText(): String =
    if (isEtfQuote) FundFormat.tradeTimeShort(record?.asOf) else FundFormat.navDateShort(record?.asOf)

  fun valueText(): String =
    if (isEtfQuote) FundFormat.etfValue(record?.value) else FundFormat.navValue(record?.value)
}

fun FundEntry.primaryQuote(mode: UpdateMode): PrimaryQuote {
  val quote = this.quote
  val preferQuote = mode == UpdateMode.EtfHourly && fund.kind == FundKind.Etf && quote?.value != null
  return if (preferQuote) PrimaryQuote(quote, isEtfQuote = true) else PrimaryQuote(nav, isEtfQuote = false)
}

fun FundEntry.changeText(mode: UpdateMode): String = FundFormat.changePct(primaryQuote(mode).record?.changePct)

fun FundEntry.statusLabel(): String? =
  when {
    nav?.status == QuoteStatus.Pending || quote?.status == QuoteStatus.Pending -> "待公布"
    nav?.status == QuoteStatus.Error && quote?.status == QuoteStatus.Error -> "检查失败"
    else -> null
  }

fun FundEntry.secondaryLine(mode: UpdateMode): String {
  val primary = primaryQuote(mode)
  val status = statusLabel()
  val source = "${primary.sourceLabel} · ${primary.asOfText()}"
  return if (status == null) source else "$source · $status"
}

fun FundEntry.detailMeta(): String =
  "${fund.code} · ${fund.kind.label}" + if (fund.isQdii == true) " · QDII" else ""

fun FundEntry.kindSuffixHint(): String = if (fund.kind == FundKind.Etf) "场内价格与净值" else "正式净值"
