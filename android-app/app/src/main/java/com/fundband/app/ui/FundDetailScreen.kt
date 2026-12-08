package com.fundband.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fundband.app.data.FundEntry
import com.fundband.app.data.FundFormat
import com.fundband.app.data.FundKind
import com.fundband.app.data.HoldingRecord
import com.fundband.app.data.ProfitHistory
import com.fundband.app.data.QuoteRecord
import com.fundband.app.data.QuoteStatus
import com.fundband.app.data.SHANGHAI_ZONE
import com.fundband.app.data.UpdateMode
import com.fundband.app.data.dailyProfit
import java.time.Instant

@Composable
fun FundDetailScreen(
  entry: FundEntry,
  holdings: List<HoldingRecord>,
  profitHistory: ProfitHistory?,
  profitLoading: Boolean,
  profitFailed: Boolean,
  onSaveHolding: (String, String, String) -> String?,
  onRemoveHolding: (String) -> Unit,
  mode: UpdateMode,
  nowMs: Long,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState()),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
      IconButton(
        onClick = onBack,
        modifier = Modifier.size(36.dp),
      ) {
        Icon(
          Icons.AutoMirrored.Filled.ArrowBack,
          contentDescription = "返回",
          tint = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(20.dp),
        )
      }
      Spacer(Modifier.size(4.dp))
      Column {
        Text(
          entry.fund.name,
          fontSize = 22.sp,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          entry.detailMeta(),
          fontSize = FundTokens.Type.Caption,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Spacer(Modifier.height(14.dp))
    val latest = remember(holdings, profitHistory) { dailyProfit(holdings, profitHistory?.prices.orEmpty()).firstOrNull() }
    HoldingCard(
      holdings = holdings,
      latest = latest,
      today = Instant.ofEpochMilli(nowMs).atZone(SHANGHAI_ZONE).toLocalDate().toString(),
      loading = profitLoading,
      failed = profitFailed,
      onSave = onSaveHolding,
      onDelete = onRemoveHolding,
    )
    Spacer(Modifier.height(14.dp))
    if (entry.fund.kind == FundKind.Etf) {
      QuoteBlock(
        title = "场内价格",
        record = entry.quote,
        valueText = FundFormat.etfValue(entry.quote?.value),
        changeText = FundFormat.changePct(entry.quote?.changePct),
        metaText = "报价 ${FundFormat.tradeTimeShort(entry.quote?.asOf)} · 单位 元",
        emptyHint = "暂无场内行情",
      )
      Spacer(Modifier.height(10.dp))
    }
    QuoteBlock(
      title = "正式净值",
      record = entry.nav,
      valueText = FundFormat.navValue(entry.nav?.value),
      changeText = "较上期 ${FundFormat.changePct(entry.nav?.changePct)}",
      metaText = "净值日期 ${FundFormat.navDateShort(entry.nav?.asOf)}",
      emptyHint = "暂无净值记录",
    )

    Spacer(Modifier.height(14.dp))
    GlassCard(Modifier.fillMaxWidth(), color = glassSurface(alpha = .42f)) {
      Column(Modifier.padding(14.dp)) {
        Text(
          if (mode == UpdateMode.EtfHourly && entry.fund.kind == FundKind.Etf) {
            "小时档优先展示场内价格；净值仍按每日更新。"
          } else {
            "每日档只展示正式净值；切换到 ETF 小时档可查看场内价格。"
          },
          fontSize = FundTokens.Type.Caption,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        val checkedAt = entry.nav?.lastCheckedAtMs ?: entry.quote?.lastCheckedAtMs
        Text(
          if (checkedAt == null) "尚未检查"
          else "最近检查 ${FundFormat.clock(checkedAt)} · ${FundFormat.elapsed(nowMs, checkedAt)}",
          fontSize = FundTokens.Type.Caption,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Spacer(Modifier.height(96.dp))
  }
}

@Composable
private fun QuoteBlock(
  title: String,
  record: QuoteRecord?,
  valueText: String,
  changeText: String,
  metaText: String,
  emptyHint: String,
) {
  GlassCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          title,
          modifier = Modifier.weight(1f),
          fontSize = FundTokens.Type.SectionTitle,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        record?.status?.let { status ->
          val (label, color) =
            when (status) {
              QuoteStatus.Pending -> "待公布" to fundWarningColor()
              QuoteStatus.Error -> "检查失败" to fundErrorColor()
              QuoteStatus.Ok -> null to null
            }
          if (label != null && color != null) StatusPill(label, color)
        }
      }
      Spacer(Modifier.height(6.dp))
      if (record?.value == null) {
        Text(
          emptyHint,
          fontSize = FundTokens.Type.Body,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        Text(
          valueText,
          fontSize = FundTokens.Type.DetailValue,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
          changeText,
          fontSize = 14.sp,
          fontWeight = FontWeight.Bold,
          color = changeColor(record.changePct),
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            metaText,
            fontSize = FundTokens.Type.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
