package com.huilei567.fundband.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.huilei567.fundband.data.FundAppState
import com.huilei567.fundband.data.FundEntry
import com.huilei567.fundband.data.FundKind
import com.huilei567.fundband.data.UpdateMode
import com.huilei567.fundband.data.dailyProfit
import com.huilei567.fundband.runtime.LogSource
import kotlinx.coroutines.delay
import java.time.LocalDate

internal fun backupFileName(entries: List<FundEntry>, codes: Set<String>, date: LocalDate): String {
  val invalid = Regex("""[\\/:*?"<>|\p{Cntrl}]+""")
  val names = entries.filter { it.fund.code in codes }.joinToString("-") { (fund) ->
    fund.name.replace(invalid, "_").trim().ifBlank { fund.code.substringBefore('.') }
  }
  return "$names-$date.json"
}

private enum class FundTab(val label: String, val icon: ImageVector) {
  Profit("收益", Icons.Filled.DateRange),
  Watchlist("自选", Icons.AutoMirrored.Filled.List),
}

@Composable
fun FundBandApp(
  state: FundAppState,
  nowMs: Long,
  onAddFund: (String, String, FundKind) -> String?,
  onRenameFund: (String, String) -> String?,
  onRemoveFund: (String) -> Unit,
  onMoveFund: (String, Int) -> Unit,
  onSaveTrade: (String, com.huilei567.fundband.data.TradeRecord) -> String?,
  onRemoveTrade: (String, String) -> Unit,
  onSavePlan: (String, com.huilei567.fundband.data.DcaPlan) -> String?,
  onRemovePlan: (String, String) -> Unit,
  onTogglePlan: (String, String) -> Unit,
  onExportBackup: (android.net.Uri, Set<String>) -> Unit,
  onImportBackup: (android.net.Uri) -> Unit,
  onRefreshProfit: (Set<String>, Boolean) -> Unit,
  onModeChange: (UpdateMode) -> Unit,
  onCheckDataSources: () -> Unit,
  onCheckBand: () -> Unit,
  onGetSyncLogs: suspend (LogSource) -> String,
  onManualRefresh: () -> Unit,
  onLoadDemo: () -> Unit,
  onClearNotice: () -> Unit,
) {
  var tabIndex by rememberSaveable { mutableIntStateOf(0) }
  var detailCode by rememberSaveable { mutableStateOf<String?>(null) }
  var showAddDialog by rememberSaveable { mutableStateOf(false) }
  var showSettings by rememberSaveable { mutableStateOf(false) }
  val tabState = rememberSaveableStateHolder()
  val tab = FundTab.entries.getOrElse(tabIndex) { FundTab.Profit }
  var exportCodes by rememberSaveable { mutableStateOf(listOf<String>()) }
  val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    if (uri != null && exportCodes.isNotEmpty()) onExportBackup(uri, exportCodes.toSet())
    exportCodes = emptyList()
  }
  val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
    androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
  ) { uri -> if (uri != null) onImportBackup(uri) }

  val detailEntry = detailCode?.let { code -> state.entries.firstOrNull { it.fund.code == code } }
  BackHandler(enabled = detailCode != null || showSettings) {
    if (showSettings) showSettings = false else detailCode = null
  }

  LaunchedEffect(tab, showSettings, detailEntry?.fund?.code, nowMs / (30 * 60_000L)) {
    val code = detailEntry?.fund?.code
    if (!showSettings && (code != null || tab == FundTab.Profit)) onRefreshProfit(setOfNotNull(code), false)
  }

  LaunchedEffect(state.notice) {
    if (state.notice != null) {
      delay(3200)
      onClearNotice()
    }
  }

  PageBackground {
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .imePadding()
          .padding(horizontal = FundTokens.Space.Page),
    ) {
      if (showSettings) {
        SettingsScreen(
          state = state,
          nowMs = nowMs,
          onModeChange = onModeChange,
          onCheckDataSources = onCheckDataSources,
          onCheckBand = onCheckBand,
          onGetSyncLogs = onGetSyncLogs,
          onLoadDemo = onLoadDemo,
          onBack = { showSettings = false },
        )
      } else if (detailEntry != null) {
        FundDetailScreen(
          entry = detailEntry,
          onRename = { name -> onRenameFund(detailEntry.fund.code, name) },
          holdings = state.holdings[detailEntry.fund.code].orEmpty(),
          trades = state.trades[detailEntry.fund.code].orEmpty(),
          dcaPlans = state.dcaPlans[detailEntry.fund.code].orEmpty(),
          latest = remember(detailEntry.fund, state.holdings, state.profitHistory, state.tradingCalendar) {
            state.dailyProfit(detailEntry.fund).firstOrNull()
          },
          profitLoading = detailEntry.fund.code in state.profitLoading,
          profitFailed = detailEntry.fund.code in state.profitErrors,
          onSaveTrade = { trade -> onSaveTrade(detailEntry.fund.code, trade) },
          onRemoveTrade = { id -> onRemoveTrade(detailEntry.fund.code, id) },
          onSavePlan = { plan -> onSavePlan(detailEntry.fund.code, plan) },
          onRemovePlan = { id -> onRemovePlan(detailEntry.fund.code, id) },
          onTogglePlan = { id -> onTogglePlan(detailEntry.fund.code, id) },
          mode = state.mode,
          nowMs = nowMs,
          onBack = { detailCode = null },
        )
      } else {
        tabState.SaveableStateProvider(tab.name) {
          when (tab) {
            FundTab.Watchlist ->
              WatchlistScreen(
                state = state,
                nowMs = nowMs,
                onAdd = { showAddDialog = true },
                onRemoveMany = { codes -> codes.forEach(onRemoveFund) },
                onMove = onMoveFund,
                onManualRefresh = onManualRefresh,
                onSettings = { showSettings = true },
                onOpenDetail = { detailCode = it },
                onExport = { codes ->
                  exportCodes = codes.toList()
                  exportLauncher.launch(backupFileName(state.entries, codes, LocalDate.now()))
                },
                onImport = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
              )
            FundTab.Profit ->
              ProfitScreen(
                state,
                onRefresh = { onRefreshProfit(it, true) },
                onSettings = { showSettings = true },
                onOpenDetail = { detailCode = it },
              )
          }
        }
      }
    }

    if (detailEntry == null && !showSettings) {
      BottomBar(
        selectedIndex = tab.ordinal,
        onSelected = { tabIndex = it },
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 15.dp, vertical = 13.dp),
      )
    }

    state.notice?.let { notice ->
      NoticePill(
        notice,
        Modifier
          .align(Alignment.BottomCenter)
          .navigationBarsPadding()
          .padding(bottom = 84.dp, start = 24.dp, end = 24.dp),
      )
    }
  }

  if (showAddDialog) {
    AddFundDialog(
      existingCodes = state.entries.map { it.fund.code }.toSet(),
      onDismiss = { showAddDialog = false },
      onConfirm = { code, name, kind -> onAddFund(code, name, kind) },
    )
  }
}

@Composable
internal fun HomeHeader(
  title: String,
  onRefresh: () -> Unit,
  onSettings: () -> Unit,
  refreshEnabled: Boolean,
  subtitle: String? = null,
  onImport: (() -> Unit)? = null,
) {
  Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(title, fontSize = FundTokens.Type.PageTitle, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
      if (subtitle != null) {
        Text(subtitle, fontSize = FundTokens.Type.Supporting, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    GlassIconButton(Icons.Filled.Refresh, "刷新", onRefresh, enabled = refreshEnabled)
    if (onImport != null) {
      Spacer(Modifier.size(6.dp))
      GlassTextButton("导入", onImport)
    }
    Spacer(Modifier.size(6.dp))
    GlassIconButton(Icons.Filled.Settings, "设置", onSettings)
  }
}

@Composable
private fun BottomBar(selectedIndex: Int, onSelected: (Int) -> Unit, modifier: Modifier = Modifier) {
  val tabs = FundTab.entries
  Surface(
    modifier = modifier.fillMaxWidth().height(59.dp),
    shape = RoundedCornerShape(FundTokens.Radius.Navigation),
    color = glassSurface(alpha = .66f),
    contentColor = MaterialTheme.colorScheme.onSurface,
    border =
      BorderStroke(
        1.dp,
        if (androidx.compose.foundation.isSystemInDarkTheme()) FundTokens.Color.GlassBorderDark
        else FundTokens.Color.GlassBorderLight,
      ),
    shadowElevation = 4.dp,
  ) {
    Row(Modifier.fillMaxSize().padding(5.dp)) {
      tabs.forEachIndexed { index, tab ->
        val selected = index == selectedIndex
        Surface(
          onClick = { onSelected(index) },
          modifier = Modifier.weight(1f).fillMaxSize(),
          shape = RoundedCornerShape(22.dp),
          color = if (selected) glassSurface(alpha = .72f) else Color.Transparent,
          shadowElevation = if (selected) 1.dp else 0.dp,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
          ) {
            Icon(
              tab.icon,
              contentDescription = tab.label,
              modifier = Modifier.size(19.dp),
              tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(5.dp))
            Text(
              tab.label,
              fontSize = FundTokens.Type.Caption,
              color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun NoticePill(text: String, modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier,
    shape = CircleShape,
    color = glassSurface(alpha = .9f),
    shadowElevation = 3.dp,
  ) {
    Text(
      text,
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
      fontSize = FundTokens.Type.Supporting,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}
