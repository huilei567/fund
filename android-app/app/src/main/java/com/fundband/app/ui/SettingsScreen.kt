package com.fundband.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
  onSaveToken: (String) -> Unit,
  onClearToken: () -> Unit,
  onCheckPermissions: () -> Unit,
  onCheckBand: () -> Unit,
  onManualRefresh: () -> Unit,
  onLoadDemo: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var tokenInput by rememberSaveable { mutableStateOf("") }

  Column(
    modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState()),
  ) {
    Text(
      "设置",
      modifier = Modifier.padding(top = 6.dp),
      fontSize = FundTokens.Type.PageTitle,
      fontWeight = FontWeight.SemiBold,
      color = MaterialTheme.colorScheme.onSurface,
    )
    Text(
      "数据来自 Tushare，仅在手机本地采集",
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
      "每日档晚间检查正式净值；ETF 小时档在此基础上按交易时段检查场内价格，需开通 ETF 日线 RT 权限。",
      modifier = Modifier.padding(horizontal = 4.dp),
      fontSize = FundTokens.Type.Caption,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(18.dp))
    SectionHeader("Tushare Token")
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            if (state.tokenConfigured) "已配置" else "未配置",
            fontSize = FundTokens.Type.Body,
            fontWeight = FontWeight.SemiBold,
            color = if (state.tokenConfigured) fundDownColor() else fundWarningColor(),
          )
          Spacer(Modifier.width(6.dp))
          Text(
            "使用 Android Keystore 加密保存在本机",
            fontSize = FundTokens.Type.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
          value = tokenInput,
          onValueChange = { tokenInput = it.trim() },
          label = { Text("Token") },
          placeholder = { Text(if (state.tokenConfigured) "已保存，可输入新值替换" else "粘贴 Tushare Token") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
          modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          Button(
            onClick = {
              onSaveToken(tokenInput)
              tokenInput = ""
            },
            enabled = tokenInput.isNotBlank(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(FundTokens.Radius.Button),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
          ) {
            Text("保存 Token", fontSize = FundTokens.Type.Body)
          }
          if (state.tokenConfigured) {
            TextButton(onClick = onClearToken) { Text("清除", fontSize = FundTokens.Type.Body) }
          }
        }
        Spacer(Modifier.height(6.dp))
        Text(
          "fund_nav / trade_cal 各需至少 2000 积分，rt_etf_k 需单独开通。",
          fontSize = FundTokens.Type.Caption,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Spacer(Modifier.height(18.dp))
    SectionHeader("接口权限")
    GlassCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(14.dp)) {
        if (state.permissionResults.isEmpty()) {
          Text(
            "分别检查正式净值、交易日历和 ETF 行情权限。",
            fontSize = FundTokens.Type.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          state.permissionResults.forEach { result ->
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
          onClick = onCheckPermissions,
          enabled = !state.permissionChecking,
          shape = androidx.compose.foundation.shape.RoundedCornerShape(FundTokens.Radius.Button),
        ) {
          Text(if (state.permissionChecking) "检查中…" else "检测接口权限", fontSize = FundTokens.Type.Body)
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
            "日常连接由小米运动健康保持",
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
          Button(
            onClick = onManualRefresh,
            enabled = !state.refreshing,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(FundTokens.Radius.Button),
          ) {
            Text(if (state.refreshing) "检查中…" else "立即检查", fontSize = FundTokens.Type.Body)
          }
        }
        if (com.fundband.app.BuildConfig.DEBUG) {
          ThinDivider(Modifier.padding(vertical = 8.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
              "调试：不配置 Token 也能验证手环链路",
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
      "发送到手环的只有自选顺序、名称、代码、类型和行情展示字段；不包含 Token、账号或任何日志。",
      modifier = Modifier.padding(horizontal = 4.dp),
      fontSize = FundTokens.Type.Caption,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Text(
      "版本 1.0.0 · 小米手环 10",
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
