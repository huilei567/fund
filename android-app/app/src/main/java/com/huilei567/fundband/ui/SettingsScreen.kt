package com.huilei567.fundband.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huilei567.fundband.data.FundAppState
import com.huilei567.fundband.data.FundFormat
import com.huilei567.fundband.data.UpdateMode
import com.huilei567.fundband.runtime.LogSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
fun SettingsScreen(
  state: FundAppState,
  nowMs: Long,
  onModeChange: (UpdateMode) -> Unit,
  onCheckDataSources: () -> Unit,
  onCheckBand: () -> Unit,
  onGetSyncLogs: suspend (LogSource) -> String,
  onLoadDemo: () -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState()),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
      GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回", onBack)
      Spacer(Modifier.width(10.dp))
      Text("设置", fontSize = FundTokens.Type.PageTitle, fontWeight = FontWeight.SemiBold)
    }
    Text(
      "手机直接读取公开行情",
      fontSize = FundTokens.Type.Supporting,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(18.dp))
    SectionHeader("更新档位")
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        UpdateMode.entries.forEach { mode ->
          ModeRow(
            mode = mode,
            selected = state.mode == mode,
            onClick = { onModeChange(mode) },
          )
        }
      }
    }
    Spacer(Modifier.height(8.dp))
    Text(
      "每日档晚间检查正式净值；ETF 小时档在此基础上按交易时段检查场内价格。",
      modifier = Modifier.padding(horizontal = 4.dp),
      fontSize = FundTokens.Type.Caption,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(18.dp))
    SectionHeader("数据源")
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(14.dp)) {
        if (state.dataSourceResults.isEmpty()) {
          Text(
            "天天基金净值、腾讯 ETF 行情与新浪交易日历，无需登录。",
            fontSize = FundTokens.Type.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          state.dataSourceResults.forEach { result ->
            Row(
              Modifier.fillMaxWidth().padding(vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                if (result.ok) Icons.Filled.Check else Icons.Filled.Close,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = if (result.ok) fundDownColor() else fundErrorColor(),
              )
              Spacer(Modifier.width(8.dp))
              Text(
                result.label,
                modifier = Modifier.weight(1f),
                fontSize = FundTokens.Type.Body,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                result.detail,
                fontSize = FundTokens.Type.Caption,
                color = if (result.ok) MaterialTheme.colorScheme.onSurfaceVariant else fundErrorColor(),
              )
            }
          }
        }
        Spacer(Modifier.height(8.dp))
        Button(
          onClick = onCheckDataSources,
          enabled = !state.dataSourceChecking,
          shape = androidx.compose.foundation.shape.RoundedCornerShape(FundTokens.Radius.Button),
        ) {
          Text(if (state.dataSourceChecking) "检查中…" else "检查数据源", fontSize = FundTokens.Type.Body)
        }
      }
    }

    Spacer(Modifier.height(18.dp))
    SectionHeader("手环")
    GlassCard(Modifier.fillMaxWidth()) {
      Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text(
            when {
              state.bandChecking -> "检查中…"
              state.bandConnected -> "已连接"
              state.bandConnectionDetail?.startsWith("回传") == true -> "同步失败"
              else -> "未连接"
            },
            fontSize = FundTokens.Type.Body,
            fontWeight = FontWeight.SemiBold,
            color =
              when {
                state.bandChecking -> MaterialTheme.colorScheme.primary
                state.bandConnected -> fundDownColor()
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              },
          )
          Spacer(Modifier.height(2.dp))
          Text(
            if (state.bandChecking) "正在检查基金看板通信"
            else state.bandConnectionDetail ?: "日常连接由小米运动健康保持",
            fontSize = FundTokens.Type.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        TextButton(onClick = onCheckBand, enabled = !state.bandChecking) {
          Text("检查连接", fontSize = FundTokens.Type.Body)
        }
      }
    }

    Spacer(Modifier.height(18.dp))
    SyncLogCard(onGetSyncLogs)
    Spacer(Modifier.height(18.dp))
    SectionHeader("检查")
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(
              "最近检查",
              fontSize = FundTokens.Type.Body,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              state.lastRefreshAtMs?.let { "${FundFormat.clock(it)} · ${FundFormat.elapsed(nowMs, it)}" }
                ?: "尚未检查",
              fontSize = FundTokens.Type.Caption,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        if (com.huilei567.fundband.BuildConfig.DEBUG) {
          ThinDivider(Modifier.padding(vertical = 8.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
              "调试：使用示例基金验证手环链路",
              modifier = Modifier.weight(1f),
              fontSize = FundTokens.Type.Caption,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onLoadDemo) {
              Text("载入示例基金", fontSize = FundTokens.Type.Body)
            }
          }
        }
      }
    }

    Spacer(Modifier.height(18.dp))
    Text(
      "手环同步自选行情和收益统计。持有份额、分红明细与费用记录保存在手机。",
      modifier = Modifier.padding(horizontal = 4.dp),
      fontSize = FundTokens.Type.Caption,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Text(
      "版本 ${com.huilei567.fundband.BuildConfig.VERSION_NAME} · 小米手环 10",
      modifier = Modifier.padding(horizontal = 4.dp),
      fontSize = FundTokens.Type.Caption,
      color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f),
    )
    Spacer(Modifier.height(96.dp))
  }
}

@Composable
private fun SyncLogCard(onGetSyncLogs: suspend (LogSource) -> String) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var source by rememberSaveable { mutableStateOf(LogSource.Both) }
  var report by rememberSaveable { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var result by remember { mutableStateOf("") }
  val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
    if (uri != null) scope.launch {
      val text = report
      result = withContext(Dispatchers.IO) {
        runCatching {
          checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(text.toByteArray()) }
          "日志已保存"
        }.getOrElse { "保存失败，请检查目标位置" }
      }
    }
  }
  SectionHeader("同步日志")
  GlassCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      SegmentedControl(
        options = LogSource.entries.map { it.label },
        selectedIndex = source.ordinal,
        onSelect = {
          source = LogSource.entries[it]
          report = ""
          result = ""
        },
        enabled = !busy,
      )
      Text(
        if (source == LogSource.Phone) "查看手机最近的同步记录，无需连接手环。"
        else "请保持手环端基金看板打开。获取失败时可在手环设置中主动发送日志。",
        fontSize = FundTokens.Type.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = !busy, onClick = {
          busy = true
          result = ""
          report = ""
          scope.launch {
            try {
              report = onGetSyncLogs(source)
            } finally {
              busy = false
            }
          }
        }) { Text(if (busy) "获取中…" else "获取日志") }
        if (report.isNotEmpty()) {
          TextButton(onClick = {
            val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))
            export.launch("基金看板-${source.label}日志-$time.txt")
          }) { Text("导出 TXT") }
        }
      }
      if (result.isNotEmpty()) Text(result, fontSize = FundTokens.Type.Caption)
      if (report.isNotEmpty()) {
        SelectionContainer {
          Text(report, Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()), fontSize = 12.sp, lineHeight = 18.sp)
        }
      }
    }
  }
}

@Composable
private fun ModeRow(mode: UpdateMode, selected: Boolean, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    RadioButton(selected = selected, onClick = onClick)
    Spacer(Modifier.width(6.dp))
    Column(Modifier.weight(1f)) {
      Text(
        mode.label,
        fontSize = FundTokens.Type.Body,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        when (mode) {
          UpdateMode.Daily -> "交易日约 21:00 检查，缺净值时 23:00 与次日 09:00 补查"
          UpdateMode.EtfHourly -> "交易时段按小时检查 ETF 场内价格"
        },
        fontSize = FundTokens.Type.Caption,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
