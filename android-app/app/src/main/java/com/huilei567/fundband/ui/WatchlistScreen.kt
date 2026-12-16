package com.huilei567.fundband.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huilei567.fundband.data.FundAppState
import com.huilei567.fundband.data.FundEntry
import com.huilei567.fundband.data.FundKind
import com.huilei567.fundband.data.MAX_FUND_NAME_LENGTH
import com.huilei567.fundband.data.MAX_SELECTED_FUNDS
import com.huilei567.fundband.data.UpdateMode
import com.huilei567.fundband.data.inferFundKind
import com.huilei567.fundband.data.normalizeFundCode
import com.huilei567.fundband.data.validateFundInput

private data class SyncLabel(val text: String, val color: androidx.compose.ui.graphics.Color)

@Composable
private fun syncLabel(state: FundAppState, nowMs: Long): SyncLabel {
  if (state.refreshing) return SyncLabel("检查行情中", MaterialTheme.colorScheme.primary)
  val last = state.lastRefreshAtMs ?: return SyncLabel("行情待检查", MaterialTheme.colorScheme.onSurfaceVariant)
  val ageMs = nowMs - last
  return if (ageMs > 36 * 60 * 60_000L) {
    SyncLabel("缓存 · ${com.huilei567.fundband.data.FundFormat.elapsed(nowMs, last)}", fundWarningColor())
  } else {
    SyncLabel("行情已更新 · ${com.huilei567.fundband.data.FundFormat.clock(last)}", fundDownColor())
  }
}

@Composable
fun WatchlistScreen(
  state: FundAppState,
  nowMs: Long,
  onAdd: () -> Unit,
  onImport: () -> Unit,
  onExport: (Set<String>) -> Unit,
  onRemoveMany: (Set<String>) -> Unit,
  onMove: (String, Int) -> Unit,
  onManualRefresh: () -> Unit,
  onSettings: () -> Unit,
  onOpenDetail: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var selecting by rememberSaveable { mutableStateOf(false) }
  var selectedCodes by rememberSaveable { mutableStateOf(listOf<String>()) }
  var pendingBatchDelete by rememberSaveable { mutableStateOf(false) }
  val sync = syncLabel(state, nowMs)

  // 自选被删空时退出选择模式，避免停在空选择态
  LaunchedEffect(state.entries.size) {
    if (state.entries.isEmpty()) {
      selecting = false
      selectedCodes = emptyList()
    }
  }

  fun toggle(code: String) {
    val next = if (code in selectedCodes) selectedCodes - code else selectedCodes + code
    selectedCodes = next
    if (next.isEmpty()) selecting = false
  }

  fun clearSelection() {
    selecting = false
    selectedCodes = emptyList()
  }

  Column(modifier.fillMaxWidth()) {
    if (selecting) {
      SelectionHeader(
        count = selectedCodes.size,
        total = state.entries.size,
        onSelectAll = {
          selectedCodes = state.entries.map { it.fund.code }
        },
        onExport = { onExport(selectedCodes.toSet()) },
        onDelete = { pendingBatchDelete = true },
        onCancel = { clearSelection() },
      )
    } else {
      HomeHeader(
        "自选基金",
        onRefresh = onManualRefresh,
        onSettings = onSettings,
        refreshEnabled = state.entries.isNotEmpty() && !state.refreshing,
        subtitle = "${state.entries.size}/$MAX_SELECTED_FUNDS · ${state.mode.label}",
        onImport = onImport,
      )
    }

    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      StatusPill(sync.text, sync.color)
      if (!state.calendarTodayKnown && state.mode == UpdateMode.EtfHourly) {
        Text(
          "交易日历未知",
          fontSize = FundTokens.Type.Caption,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (!selecting && state.entries.isNotEmpty()) {
        Text(
          "长按基金可多选导出",
          fontSize = FundTokens.Type.Caption,
          color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .8f),
        )
      }
    }
    Spacer(Modifier.height(14.dp))

    LazyColumn(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      contentPadding = PaddingValues(bottom = 92.dp),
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
          selecting = selecting,
          selected = entry.fund.code in selectedCodes,
          canMoveUp = state.entries.firstOrNull()?.fund?.code != entry.fund.code,
          canMoveDown = state.entries.lastOrNull()?.fund?.code != entry.fund.code,
          onOpen = {
            if (selecting) toggle(entry.fund.code) else onOpenDetail(entry.fund.code)
          },
          onLongPress = {
            if (!selecting) {
              selecting = true
              selectedCodes = listOf(entry.fund.code)
            }
          },
          onMove = { offset -> onMove(entry.fund.code, offset) },
        )
      }
      if (!selecting) {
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
  }

  if (pendingBatchDelete) {
    val names = state.entries.filter { it.fund.code in selectedCodes }.map { it.fund.name }
    AlertDialog(
      onDismissRequest = { pendingBatchDelete = false },
      title = { Text("移除 ${names.size} 只基金？") },
      text = {
        Text(
          if (names.size <= 3) {
            "${names.joinToString("、")}。仅从手机自选移除，不影响其他基金的数据。"
          } else {
            "${names.take(3).joinToString("、")} 等 ${names.size} 只。仅从手机自选移除，不影响其他基金的数据。"
          },
        )
      },
      confirmButton = {
        TextButton(onClick = {
          onRemoveMany(selectedCodes.toSet())
          pendingBatchDelete = false
          clearSelection()
        }) { Text("移除") }
      },
      dismissButton = { TextButton(onClick = { pendingBatchDelete = false }) { Text("取消") } },
    )
  }

}

/** 选择模式下替换掉标题栏：顶部展示已选数量，右侧是导出 / 删除 / 取消。 */
@Composable
private fun SelectionHeader(
  count: Int,
  total: Int,
  onSelectAll: () -> Unit,
  onExport: () -> Unit,
  onDelete: () -> Unit,
  onCancel: () -> Unit,
) {
  Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(
        if (count == 0) "选择基金" else "已选 $count 只",
        fontSize = FundTokens.Type.PageTitle,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        if (count == total && total > 0) "已全选 · 可导出或删除" else "点按增减，共 $total 只",
        fontSize = FundTokens.Type.Supporting,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (count in 1 until total) {
      TextButton(onClick = onSelectAll) { Text("全选", fontSize = FundTokens.Type.Body) }
    }
    GlassTextButton("导出", onExport, enabled = count > 0)
    Spacer(Modifier.size(6.dp))
    GlassTextButton("删除", onDelete, enabled = count > 0)
    Spacer(Modifier.size(6.dp))
    GlassIconButton(Icons.Filled.Close, "取消选择", onCancel)
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WatchlistRow(
  entry: FundEntry,
  mode: UpdateMode,
  selecting: Boolean,
  selected: Boolean,
  canMoveUp: Boolean,
  canMoveDown: Boolean,
  onOpen: () -> Unit,
  onLongPress: () -> Unit,
  onMove: (Int) -> Unit,
) {
  val primary = entry.primaryQuote(mode)
  val change = primary.record?.changePct
  val borderColor = MaterialTheme.colorScheme.primary
  GlassCard(
    Modifier
      .fillMaxWidth()
      .then(
        if (selected) Modifier.border(1.5.dp, borderColor, androidx.compose.foundation.shape.RoundedCornerShape(FundTokens.Radius.Card))
        else Modifier,
      ),
  ) {
    Column(
      Modifier
        .fillMaxWidth()
        .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
        .padding(start = if (selecting) 8.dp else 14.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        if (selecting) {
          SelectionMark(selected)
          Spacer(Modifier.width(9.dp))
        }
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
            com.huilei567.fundband.data.FundFormat.changePct(change),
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
        // 选择模式下不显示排序动作，避免误触；删除已移到顶部批量操作
        if (!selecting) {
          RowAction(Icons.Filled.KeyboardArrowUp, "上移", canMoveUp) { onMove(-1) }
          RowAction(Icons.Filled.KeyboardArrowDown, "下移", canMoveDown) { onMove(1) }
        }
      }
    }
  }
}

/** 长按进入选择后出现在基金左侧的勾选框。 */
@Composable
private fun SelectionMark(selected: Boolean) {
  val primary = MaterialTheme.colorScheme.primary
  Box(
    Modifier
      .size(21.dp)
      .clip(CircleShape)
      .background(if (selected) primary else Color.Transparent)
      .border(
        width = 1.5.dp,
        color = if (selected) primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f),
        shape = CircleShape,
      ),
    contentAlignment = Alignment.Center,
  ) {
    if (selected) {
      Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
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
          "可直接输入 6 位代码，自动补全后缀；联网后自动回填基金简称。",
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
