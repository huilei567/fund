package com.fundband.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fundband.app.data.FundAppState
import com.fundband.app.data.FundEntry
import com.fundband.app.data.FundKind
import com.fundband.app.data.MAX_SELECTED_FUNDS
import com.fundband.app.data.MAX_FUND_NAME_LENGTH
import com.fundband.app.data.inferFundKind
import com.fundband.app.data.normalizeFundCode
import com.fundband.app.data.validateFundInput

private data class SyncLabel(val text: String, val color: androidx.compose.ui.graphics.Color)

@Composable
private fun syncLabel(state: FundAppState, nowMs: Long): SyncLabel {
  if (!state.tokenConfigured) return SyncLabel("未配置 Token", fundWarningColor())
  if (state.refreshing) return SyncLabel("检查中", MaterialTheme.colorScheme.primary)
  val last = state.lastRefreshAtMs ?: return SyncLabel("待检查", MaterialTheme.colorScheme.onSurfaceVariant)
  val ageMs = nowMs - last
  return if (ageMs > 36 * 60 * 60_000L) {
    SyncLabel("缓存 · ${com.fundband.app.data.FundFormat.elapsed(nowMs, last)}", fundWarningColor())
  } else {
    SyncLabel("已同步 · ${com.fundband.app.data.FundFormat.clock(last)}", fundDownColor())
  }
}

@Composable
fun WatchlistScreen(
  state: FundAppState,
  nowMs: Long,
  onAdd: () -> Unit,
  onRemove: (String) -> Unit,
  onMove: (String, Int) -> Unit,
  onManualRefresh: () -> Unit,
  onOpenDetail: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
  val sync = syncLabel(state, nowMs)

  Column(modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(Modifier.weight(1f)) {
        Text(
          "基金看板",
          fontSize = FundTokens.Type.PageTitle,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          "自选 ${state.entries.size}/$MAX_SELECTED_FUNDS · ${state.mode.label}",
          fontSize = FundTokens.Type.Supporting,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      IconButton(
        onClick = onManualRefresh,
        modifier = Modifier.background(glassSurface(alpha = .54f), CircleShape).size(38.dp),
      ) {
        Icon(
          Icons.Filled.Refresh,
          contentDescription = "立即检查",
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(19.dp),
        )
      }
    }

    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      StatusPill(sync.text, sync.color)
      if (!state.calendarTodayKnown && state.tokenConfigured) {
        Text(
          "交易日历未知",
          fontSize = FundTokens.Type.Caption,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Spacer(Modifier.height(14.dp))

    LazyColumn(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 92.dp),
    ) {
      if (state.entries.isEmpty()) {
        item {
          GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
              Text(
                "暂无自选",
                fontSize = FundTokens.Type.SectionTitle,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Spacer(Modifier.height(4.dp))
              Text(
                "添加最多 $MAX_SELECTED_FUNDS 只基金后，手环会显示涨跌幅和行情日期。",
                fontSize = FundTokens.Type.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
      items(state.entries, key = { it.fund.code }) { entry ->
        WatchlistRow(
          entry = entry,
          mode = state.mode,
          canMoveUp = state.entries.firstOrNull()?.fund?.code != entry.fund.code,
          canMoveDown = state.entries.lastOrNull()?.fund?.code != entry.fund.code,
          onOpen = { onOpenDetail(entry.fund.code) },
          onMove = { offset -> onMove(entry.fund.code, offset) },
          onDelete = { pendingDelete = entry.fund.code },
        )
      }
      item {
        val full = state.entries.size >= MAX_SELECTED_FUNDS
        GlassCard(
          Modifier.fillMaxWidth().clickable(enabled = !full, onClick = onAdd),
          color = glassSurface(alpha = .42f),
        ) {
          Row(
            Modifier.fillMaxWidth().padding(vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
          ) {
            Icon(
              Icons.Filled.Add,
              contentDescription = null,
              tint = if (full) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              if (full) "已满 $MAX_SELECTED_FUNDS 只" else "添加基金",
              fontSize = FundTokens.Type.Body,
              fontWeight = FontWeight.SemiBold,
              color = if (full) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            )
          }
        }
      }
    }
  }

  pendingDelete?.let { code ->
    val name = state.entries.firstOrNull { it.fund.code == code }?.fund?.name ?: code
    AlertDialog(
      onDismissRequest = { pendingDelete = null },
      title = { Text("移除 $name？") },
      text = { Text("仅从手机自选移除，不影响已缓存的行情记录。") },
      confirmButton = {
        TextButton(onClick = {
          onRemove(code)
          pendingDelete = null
        }) { Text("移除") }
      },
      dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
    )
  }
}

@Composable
private fun WatchlistRow(
  entry: FundEntry,
  mode: com.fundband.app.data.UpdateMode,
  canMoveUp: Boolean,
  canMoveDown: Boolean,
  onOpen: () -> Unit,
  onMove: (Int) -> Unit,
  onDelete: () -> Unit,
) {
  val primary = entry.primaryQuote(mode)
  val change = primary.record?.changePct
  GlassCard(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
    Column(Modifier.padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 8.dp)) {
      Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
          Text(
            entry.fund.name,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
          )
          Spacer(Modifier.height(2.dp))
          Text(
            entry.detailMeta(),
            fontSize = FundTokens.Type.Caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
          )
        }
        Column(horizontalAlignment = Alignment.End) {
          Text(
            primary.valueText(),
            fontSize = FundTokens.Type.Value,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            com.fundband.app.data.FundFormat.changePct(change),
            fontSize = FundTokens.Type.Body,
            fontWeight = FontWeight.Bold,
            color = changeColor(change),
          )
        }
      }
      Spacer(Modifier.height(6.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          entry.secondaryLine(mode),
          modifier = Modifier.weight(1f),
          fontSize = FundTokens.Type.Caption,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
        )
        RowAction(Icons.Filled.KeyboardArrowUp, "上移", canMoveUp) { onMove(-1) }
        RowAction(Icons.Filled.KeyboardArrowDown, "下移", canMoveDown) { onMove(1) }
        RowAction(Icons.Filled.Delete, "移除", true, onDelete)
      }
    }
  }
}

@Composable
private fun RowAction(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  description: String,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(32.dp)) {
    Icon(
      icon,
      contentDescription = description,
      modifier = Modifier.size(18.dp),
      tint =
        if (enabled) MaterialTheme.colorScheme.onSurfaceVariant
        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .3f),
    )
  }
}

@Composable
fun AddFundDialog(
  existingCodes: Set<String>,
  onDismiss: () -> Unit,
  onConfirm: (String, String, FundKind) -> String?,
) {
  var code by rememberSaveable { mutableStateOf("") }
  var name by rememberSaveable { mutableStateOf("") }
  var kindName by rememberSaveable { mutableStateOf(FundKind.OpenEnd.name) }
  var error by rememberSaveable { mutableStateOf<String?>(null) }
  val kind = FundKind.valueOf(kindName)

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("添加基金") },
    text = {
      Column {
        OutlinedTextField(
          value = code,
          onValueChange = {
            code = it.uppercase()
            if (Regex("""^\d{6}$""").matches(code)) {
              kindName = inferFundKind(code).name
            }
            error = null
          },
          label = { Text("基金代码") },
          placeholder = { Text("240022 / 510300") },
          singleLine = true,
          keyboardOptions =
            KeyboardOptions(
              capitalization = KeyboardCapitalization.Characters,
              imeAction = ImeAction.Next,
            ),
          modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
          value = name,
          onValueChange = {
            name = it.take(MAX_FUND_NAME_LENGTH)
            error = null
          },
          label = { Text("简称") },
          placeholder = { Text("可留空，联网后自动查询") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
          modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FundKind.entries.forEach { option ->
            FilterChip(
              selected = kind == option,
              onClick = { kindName = option.name },
              label = { Text(option.label, fontSize = FundTokens.Type.Body) },
            )
          }
        }
        error?.let {
          Spacer(Modifier.height(8.dp))
          Text(it, fontSize = FundTokens.Type.Caption, color = fundErrorColor())
        }
        Spacer(Modifier.height(6.dp))
        Text(
          "可直接输入 6 位代码，自动补全后缀；配置 Token 后会回填基金简称。",
          fontSize = FundTokens.Type.Caption,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      TextButton(onClick = {
        val localError = validateFundInput(code, name, kind)
        if (localError != null) {
          error = localError
          return@TextButton
        }
        val normalizedCode = normalizeFundCode(code, kind)
        if (existingCodes.contains(normalizedCode)) {
          error = "该基金已在自选中"
          return@TextButton
        }
        val result = onConfirm(code, name, kind)
        if (result != null) error = result else onDismiss()
      }) { Text("添加") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
  )
}
