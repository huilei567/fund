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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fundband.app.data.FundAppState
import com.fundband.app.data.FundFormat
import com.fundband.app.data.UpdateMode

@Composable
fun SettingsScreen(
  state: FundAppState,
  nowMs: Long,
  onModeChange: (UpdateMode) -> Unit,
  onCheckDataSources: () -> Unit,
  onCheckBand: () -> Unit,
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
        if (com.fundband.app.BuildConfig.DEBUG) {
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
      "版本 ${com.fundband.app.BuildConfig.VERSION_NAME} · 小米手环 10",
      modifier = Modifier.padding(horizontal = 4.dp),
      fontSize = FundTokens.Type.Caption,
      color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f),
    )
    Spacer(Modifier.height(96.dp))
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
