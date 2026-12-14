package com.fundband.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fundband.app.data.DcaFreq
import com.fundband.app.data.DcaPlan
import com.fundband.app.data.FundEntry
import com.fundband.app.data.FundFormat
import com.fundband.app.data.FundKind
import com.fundband.app.data.HoldingRecord
import com.fundband.app.data.MAX_FUND_NAME_LENGTH
import com.fundband.app.data.ProfitHistory
import com.fundband.app.data.QuoteRecord
import com.fundband.app.data.QuoteStatus
import com.fundband.app.data.SHANGHAI_ZONE
import com.fundband.app.data.TradeKind
import com.fundband.app.data.TradeRecord
import com.fundband.app.data.UpdateMode
import com.fundband.app.data.currentShares
import com.fundband.app.data.dailyProfit
import com.fundband.app.data.formatProfit
import com.fundband.app.data.weekdayLabel
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Composable
fun FundDetailScreen(
  entry: FundEntry,
  onRename: (String) -> String?,
  holdings: List<HoldingRecord>,
  trades: List<TradeRecord>,
  dcaPlans: List<DcaPlan>,
  profitHistory: ProfitHistory?,
  profitLoading: Boolean,
  profitFailed: Boolean,
  onSaveTrade: (TradeRecord) -> String?,
  onRemoveTrade: (String) -> Unit,
  onSavePlan: (DcaPlan) -> String?,
  onRemovePlan: (String) -> Unit,
  onTogglePlan: (String) -> Unit,
  mode: UpdateMode,
  nowMs: Long,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val today = Instant.ofEpochMilli(nowMs).atZone(SHANGHAI_ZONE).toLocalDate().toString()
  var nameDraft by rememberSaveable(entry.fund.code) { mutableStateOf<String?>(null) }
  var editing by rememberSaveable { mutableStateOf<String?>(null) }
  var showDca by rememberSaveable { mutableStateOf(false) }
  var editingPlanId by rememberSaveable { mutableStateOf<String?>(null) }

  Column(
    modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState()),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
      IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
        Icon(
          Icons.AutoMirrored.Filled.ArrowBack,
          contentDescription = "返回",
          tint = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(20.dp),
        )
      }
      Spacer(Modifier.size(4.dp))
      Column(Modifier.weight(1f, fill = false)) {
        Text(entry.fund.name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        Text(entry.detailMeta(), fontSize = FundTokens.Type.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      IconButton(onClick = { nameDraft = entry.fund.name }) {
        Icon(Icons.Filled.Edit, contentDescription = "修改基金简称", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
      }
    }

    Spacer(Modifier.height(14.dp))
    val latest = remember(holdings, profitHistory) { dailyProfit(holdings, profitHistory?.prices.orEmpty()).firstOrNull() }
    val shares = remember(holdings) { currentShares(holdings) }
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(
              if (shares.signum() > 0) "持有 ${shares.stripTrailingZeros().toPlainString()} 份" else "尚未持有",
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              if (trades.isEmpty() && dcaPlans.isEmpty()) "记录买入流水后自动累计份额" else "由 ${trades.size} 笔流水${if (dcaPlans.isNotEmpty()) " + ${dcaPlans.size} 个定投" else ""}汇总",
              fontSize = FundTokens.Type.Supporting,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          TextButton(onClick = { editing = "" }) { Text("记一笔") }
        }
        if (latest != null) {
          Spacer(Modifier.height(6.dp))
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${latest.date} 收益", Modifier.weight(1f), fontSize = FundTokens.Type.Body)
            Text(
              formatProfit(latest.amount),
              fontWeight = FontWeight.SemiBold,
              color = changeColor(latest.amount.toDouble()),
            )
          }
        }
        if (latest == null && (profitLoading || profitFailed)) {
          Text(
            if (profitLoading) "正在获取历史行情" else "行情获取失败，可在收益页重试",
            fontSize = FundTokens.Type.Supporting,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    Spacer(Modifier.height(14.dp))
    SectionHeader("定投计划")
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(14.dp)) {
        if (dcaPlans.isEmpty()) {
          Text(
            "按月或按周自动生成买入流水，不用每期手动记账。",
            fontSize = FundTokens.Type.Supporting,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        for (plan in dcaPlans) {
          Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { editingPlanId = plan.id }) {
              Text(plan.summary, fontSize = FundTokens.Type.Body, fontWeight = FontWeight.SemiBold)
              Text(
                "${plan.startDate}${plan.endDate?.let { " 至 $it" } ?: " 起"} · ${if (plan.enabled) "执行中" else "已暂停"}",
                fontSize = FundTokens.Type.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(checked = plan.enabled, onCheckedChange = { onTogglePlan(plan.id) })
          }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          TextButton(onClick = { editingPlanId = null; showDca = true }) { Text("新建定投") }
        }
      }
    }

    Spacer(Modifier.height(14.dp))
    SectionHeader("交易流水")
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(14.dp)) {
        if (trades.isEmpty()) {
          Text(
            "分批买入、卖出、分红和费用都记在这里，份额自动累加。",
            fontSize = FundTokens.Type.Supporting,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        for (trade in trades.asReversed()) {
          Row(
            Modifier.fillMaxWidth().clickable { editing = trade.id }.padding(vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(Modifier.weight(1f)) {
              Text("${trade.kind.label} · ${trade.date}", fontSize = FundTokens.Type.Body)
              if (trade.id.startsWith("dca:")) {
                Text("来自定投", fontSize = FundTokens.Type.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
            Text(
              when {
                trade.kind.isShareChanging && trade.shares.isNotBlank() -> "${trade.shares} 份"
                trade.kind.isShareChanging -> "${trade.amount} 元"
                else -> formatProfit(trade.amount.toBigDecimalOrNull() ?: BigDecimal.ZERO)
              },
              fontSize = FundTokens.Type.Body,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }
    }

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

  nameDraft?.let { draft ->
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
      onDismissRequest = { nameDraft = null },
      title = { Text("修改基金简称") },
      text = {
        OutlinedTextField(
          value = draft,
          onValueChange = { nameDraft = it; error = null },
          label = { Text("简称") },
          singleLine = true,
          isError = error != null,
          supportingText = { Text(error ?: "最多 $MAX_FUND_NAME_LENGTH 个字，保存后刷新不会覆盖") },
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        TextButton(onClick = {
          error = onRename(draft)
          if (error == null) nameDraft = null
        }) { Text("保存") }
      },
      dismissButton = { TextButton(onClick = { nameDraft = null }) { Text("取消") } },
    )
  }

  editing?.let { editingId ->
    val existing = trades.firstOrNull { it.id == editingId }
    TradeDialog(
      existing = existing,
      today = today,
      onDismiss = { editing = null },
      onDelete = existing?.let { { onRemoveTrade(it.id); editing = null } },
      onSave = { trade ->
        val error = onSaveTrade(if (trade.id.isBlank()) trade.copy(id = "t-" + UUID.randomUUID().toString().take(8)) else trade)
        if (error == null) editing = null
        error
      },
    )
  }

  if (showDca || editingPlanId != null) {
    val existingPlan = dcaPlans.firstOrNull { it.id == editingPlanId }
    DcaDialog(
      existing = existingPlan,
      today = today,
      onDismiss = { showDca = false; editingPlanId = null },
      onDelete = existingPlan?.let { { onRemovePlan(it.id); showDca = false; editingPlanId = null } },
      onSave = { plan ->
        val error = onSavePlan(if (plan.id.isBlank()) plan.copy(id = "dca-" + UUID.randomUUID().toString().take(8)) else plan)
        if (error == null) {
          showDca = false
          editingPlanId = null
        }
        error
      },
    )
  }
}

@Composable
private fun TradeDialog(
  existing: TradeRecord?,
  today: String,
  onDismiss: () -> Unit,
  onDelete: (() -> Unit)?,
  onSave: (TradeRecord) -> String?,
) {
  var kind by rememberSaveable(existing?.id) {
    mutableStateOf(existing?.kind ?: TradeKind.Buy)
  }
  var date by rememberSaveable(existing?.id) { mutableStateOf(existing?.date ?: today) }
  var amount by rememberSaveable(existing?.id) { mutableStateOf(existing?.amount?.takeIf { it != "0" }.orEmpty()) }
  var shares by rememberSaveable(existing?.id) { mutableStateOf(existing?.shares.orEmpty()) }
  var nav by rememberSaveable(existing?.id) { mutableStateOf(existing?.nav.orEmpty()) }
  var error by rememberSaveable(existing?.id) { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existing == null) "记一笔交易" else "编辑交易") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          for (option in TradeKind.entries) {
            FilterChip(kind == option, { kind = option }, { Text(option.label) })
          }
        }
        OutlinedTextField(
          value = date,
          onValueChange = { date = it; error = null },
          label = { Text("成交日期（YYYY-MM-DD）") },
          singleLine = true,
        )
        OutlinedTextField(
          value = amount,
          onValueChange = { amount = it; error = null },
          label = { Text(if (kind == TradeKind.Dividend) "分红金额（元）" else "金额（元）") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        if (kind.isShareChanging) {
          OutlinedTextField(
            value = shares,
            onValueChange = { shares = it; error = null },
            label = { Text("份额（选填，留空按净值折算）") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          )
        }
        if (kind.isShareChanging) {
          OutlinedTextField(
            value = nav,
            onValueChange = { nav = it; error = null },
            label = { Text("成交净值（选填，留空取当日净值）") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          )
        }
        Text(
          "只填金额时按当日净值折算份额；分红填正数，费用按支出自动记为负。",
          fontSize = FundTokens.Type.Supporting,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        onDelete?.let { TextButton(onClick = it) { Text("删除这笔") } }
      }
    },
    confirmButton = {
      TextButton(onClick = {
        val result = onSave(
          TradeRecord(
            id = existing?.id.orEmpty(),
            date = date.trim(),
            kind = kind,
            amount = amount.trim().ifEmpty { "0" },
            shares = shares.trim(),
            nav = nav.trim(),
          ),
        )
        error = result
      }) { Text("保存") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
  )
}

@Composable
private fun DcaDialog(
  existing: DcaPlan?,
  today: String,
  onDismiss: () -> Unit,
  onDelete: (() -> Unit)?,
  onSave: (DcaPlan) -> String?,
) {
  var amount by rememberSaveable(existing?.id) { mutableStateOf(existing?.amount.orEmpty()) }
  var freq by rememberSaveable(existing?.id) { mutableStateOf(existing?.freq ?: DcaFreq.Monthly) }
  var dayOfMonth by rememberSaveable(existing?.id) { mutableStateOf((existing?.dayOfMonth ?: 1).toString()) }
  var dayOfWeek by rememberSaveable(existing?.id) { mutableStateOf((existing?.dayOfWeek ?: 1).toString()) }
  var startDate by rememberSaveable(existing?.id) { mutableStateOf(existing?.startDate ?: today) }
  var endDate by rememberSaveable(existing?.id) { mutableStateOf(existing?.endDate.orEmpty()) }
  var error by rememberSaveable(existing?.id) { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existing == null) "新建定投" else "编辑定投") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          for (option in DcaFreq.entries) {
            FilterChip(freq == option, { freq = option }, { Text(option.label) })
          }
        }
        OutlinedTextField(
          value = amount,
          onValueChange = { amount = it; error = null },
          label = { Text("每期金额（元）") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        if (freq == DcaFreq.Monthly) {
          OutlinedTextField(
            value = dayOfMonth,
            onValueChange = { dayOfMonth = it; error = null },
            label = { Text("每月几号（1-28）") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          )
        } else {
          Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (day in 1..7) {
              FilterChip(dayOfWeek == day.toString(), { dayOfWeek = day.toString() }, { Text("周${weekdayLabel(day)}") })
            }
          }
        }
        OutlinedTextField(
          value = startDate,
          onValueChange = { startDate = it; error = null },
          label = { Text("开始日期（YYYY-MM-DD）") },
          singleLine = true,
        )
        OutlinedTextField(
          value = endDate,
          onValueChange = { endDate = it; error = null },
          label = { Text("结束日期（选填，留空为持续）") },
          singleLine = true,
        )
        Text(
          "每期按当日净值折算份额，历史期次会自动补齐。",
          fontSize = FundTokens.Type.Supporting,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        onDelete?.let { TextButton(onClick = it) { Text("删除计划") } }
      }
    },
    confirmButton = {
      TextButton(onClick = {
        val result = onSave(
          DcaPlan(
            id = existing?.id.orEmpty(),
            amount = amount.trim(),
            freq = freq,
            dayOfMonth = dayOfMonth.toIntOrNull()?.coerceIn(1, 28) ?: 1,
            dayOfWeek = dayOfWeek.toIntOrNull()?.coerceIn(1, 7) ?: 1,
            startDate = startDate.trim(),
            endDate = endDate.trim().takeIf { it.isNotEmpty() },
            enabled = existing?.enabled ?: true,
          ),
        )
        error = result
      }) { Text("保存") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
  )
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
        Text(emptyHint, fontSize = FundTokens.Type.Body, color = MaterialTheme.colorScheme.onSurfaceVariant)
      } else {
        Text(valueText, fontSize = FundTokens.Type.DetailValue, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(2.dp))
        Text(changeText, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = changeColor(record.changePct))
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(metaText, fontSize = FundTokens.Type.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
  }
}
