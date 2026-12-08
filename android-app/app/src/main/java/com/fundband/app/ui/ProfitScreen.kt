package com.fundband.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.fundband.app.data.FundAppState
import com.fundband.app.data.HoldingRecord
import com.fundband.app.data.ProfitAmount
import com.fundband.app.data.ProfitPeriod
import com.fundband.app.data.dailyProfit
import com.fundband.app.data.formatProfit
import com.fundband.app.data.groupProfit

@Composable
fun ProfitScreen(state: FundAppState, onRefresh: (String?) -> Unit, onSettings: () -> Unit, onOpenDetail: (String) -> Unit) {
  var period by rememberSaveable { mutableStateOf(ProfitPeriod.Day) }
  var selectedCode by rememberSaveable { mutableStateOf<String?>(null) }
  val funds = state.entries.map { it.fund }.filter { state.holdings[it.code].orEmpty().isNotEmpty() }
  val activeCode = selectedCode?.takeIf { code -> funds.any { it.code == code } }
  val activeFunds = funds.filter { activeCode == null || it.code == activeCode }
  val daily = remember(activeFunds, state.holdings, state.profitHistory) {
    activeFunds.associate { fund ->
      fund.code to dailyProfit(state.holdings[fund.code].orEmpty(), state.profitHistory[fund.code]?.prices.orEmpty())
    }
  }
  val rows = remember(daily, period) { groupProfit(daily.values.flatten(), period) }
  val loading = activeFunds.any { it.code in state.profitLoading }
  val errors = activeFunds.any { it.code in state.profitErrors }
  val incomplete = activeFunds.any { state.profitHistory[it.code] == null }

  Column(Modifier.fillMaxWidth()) {
    HomeHeader("收益统计", { onRefresh(activeCode) }, onSettings, refreshEnabled = funds.isNotEmpty() && !loading)
    if (funds.isEmpty()) {
      Text("在基金详情录入持有份额和生效日期后，即可查看收益。", color = MaterialTheme.colorScheme.onSurfaceVariant)
      return
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      item { FilterChip(activeCode == null, { selectedCode = null }, { Text("自选合计") }) }
      items(funds, key = { it.code }) { fund ->
        FilterChip(activeCode == fund.code, { selectedCode = fund.code }, { Text(fund.name) })
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      for (option in ProfitPeriod.entries) {
        FilterChip(period == option, { period = option }, { Text(option.label) })
      }
    }
    Text(
      when {
        errors -> "部分行情获取失败，已保留可用数据"
        loading -> "正在更新历史行情"
        incomplete -> "部分历史行情尚未加载"
        else -> "按生效份额计入价差与已录入的现金调整"
      },
      fontSize = FundTokens.Type.Supporting,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(bottom = 8.dp),
    )
    if (activeCode != null) {
      TextButton(onClick = { onOpenDetail(activeCode) }) { Text("管理份额记录") }
    }
    if (rows.isEmpty()) {
      Text("暂无可计算的收益", color = MaterialTheme.colorScheme.onSurfaceVariant)
      return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 92.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      item(key = "profit_chart") { ProfitChart(rows, period, activeCode) }
      items(rows, key = { it.date.toString() }) { row ->
        GlassCard(Modifier.fillMaxWidth()) {
          ProfitLine(period.dateLabel(row.date), row, Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
        }
      }
    }
  }
}

@Composable
internal fun HoldingCard(
  holdings: List<HoldingRecord>,
  latest: ProfitAmount?,
  today: String,
  loading: Boolean,
  failed: Boolean,
  onSave: (String, String, String) -> String?,
  onDelete: (String) -> Unit,
) {
  var editDate by rememberSaveable { mutableStateOf<String?>(null) }
  val current = holdings.lastOrNull()
  GlassCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(14.dp)) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
          current?.let { "持有 ${it.shares} 份" } ?: "持有份额",
          Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
        )
        TextButton(onClick = { editDate = "" }) { Text(if (current == null) "录入" else "调整份额") }
      }
      if (latest != null) {
        ProfitLine("${latest.date} 收益", latest)
      }
      if (latest == null || loading || failed) {
        Text(
          when {
            loading -> "正在获取历史行情"
            failed -> "行情获取失败，可在收益页重试"
            current == null -> "按生效日期记录份额，查看每日收益"
            else -> "暂无可计算的收益"
          },
          fontSize = FundTokens.Type.Supporting,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (holdings.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text("份额记录", fontSize = FundTokens.Type.Supporting, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (record in holdings.asReversed()) {
          Row(
            Modifier.fillMaxWidth().clickable { editDate = record.date }.padding(vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(record.date, Modifier.weight(1f), fontSize = FundTokens.Type.Body)
            val adjustment = record.cash.toBigDecimalOrNull()?.takeIf { it.signum() != 0 }
            Text(
              if (adjustment == null) "${record.shares} 份" else "${record.shares} 份 · ${formatProfit(adjustment)}",
              fontSize = FundTokens.Type.Body,
            )
          }
        }
      }
    }
  }

  editDate?.let { initialDate ->
    val existing = holdings.firstOrNull { it.date == initialDate }
    var date by rememberSaveable(initialDate) { mutableStateOf(initialDate.ifEmpty { today }) }
    var shares by rememberSaveable(initialDate) { mutableStateOf(existing?.shares ?: current?.shares.orEmpty()) }
    var cash by rememberSaveable(initialDate) { mutableStateOf(existing?.cash?.takeUnless { it == "0" }.orEmpty()) }
    var error by rememberSaveable(initialDate) { mutableStateOf<String?>(null) }
    AlertDialog(
      onDismissRequest = { editDate = null },
      title = { Text(if (existing == null) "录入持有份额" else "编辑份额记录") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = date,
            onValueChange = {
              date = it
              error = null
            },
            label = { Text("生效日期（YYYY-MM-DD）") }, readOnly = existing != null, singleLine = true,
          )
          OutlinedTextField(
            value = shares,
            onValueChange = {
              shares = it
              error = null
            },
            label = { Text("生效后的持有份额") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          )
          OutlinedTextField(
            value = cash,
            onValueChange = {
              cash = it
              error = null
            },
            label = { Text("现金调整（选填，元）") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          )
          Text("填写开始按该份额计收益的日期。分红填正数，费用填负数。", fontSize = FundTokens.Type.Supporting)
          error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
          if (existing != null) {
            TextButton(onClick = {
              onDelete(existing.date)
              editDate = null
            }) { Text("删除记录") }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = {
          error = if (existing == null && holdings.any { it.date == date.trim() }) {
            "该日期已有记录，请点击原记录编辑"
          } else onSave(date, shares, cash)
          if (error == null) editDate = null
        }) { Text("保存") }
      },
      dismissButton = { TextButton(onClick = { editDate = null }) { Text("取消") } },
    )
  }
}

@Composable
private fun ProfitLine(label: String, profit: ProfitAmount, modifier: Modifier = Modifier) {
  Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), fontSize = FundTokens.Type.Body)
    Text(formatProfit(profit.amount), fontWeight = FontWeight.SemiBold, color = changeColor(profit.amount.toDouble()))
  }
}
