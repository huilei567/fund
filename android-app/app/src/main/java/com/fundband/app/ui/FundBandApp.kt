package com.fundband.app.ui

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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fundband.app.data.FundAppState
import com.fundband.app.data.FundKind
import com.fundband.app.data.UpdateMode
import kotlinx.coroutines.delay

private enum class FundTab(val label: String, val icon: ImageVector) {
  Watchlist("自选", Icons.AutoMirrored.Filled.List),
  Settings("设置", Icons.Filled.Settings),
}

@Composable
fun FundBandApp(
  state: FundAppState,
  nowMs: Long,
  onAddFund: (String, String, FundKind) -> String?,
  onRemoveFund: (String) -> Unit,
  onMoveFund: (String, Int) -> Unit,
  onModeChange: (UpdateMode) -> Unit,
  onSaveToken: (String) -> Unit,
  onClearToken: () -> Unit,
  onCheckPermissions: () -> Unit,
  onCheckBand: () -> Unit,
  onManualRefresh: () -> Unit,
  onLoadDemo: () -> Unit,
  onClearNotice: () -> Unit,
) {
  var tabIndex by rememberSaveable { mutableIntStateOf(0) }
  var detailCode by rememberSaveable { mutableStateOf<String?>(null) }
  var showAddDialog by rememberSaveable { mutableStateOf(false) }

  val detailEntry = detailCode?.let { code -> state.entries.firstOrNull { it.fund.code == code } }
  BackHandler(enabled = detailCode != null) { detailCode = null }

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
      if (detailEntry != null) {
        FundDetailScreen(
          entry = detailEntry,
          mode = state.mode,
          nowMs = nowMs,
          onBack = { detailCode = null },
        )
      } else {
        when (FundTab.entries[tabIndex]) {
          FundTab.Watchlist ->
            WatchlistScreen(
              state = state,
              nowMs = nowMs,
              onAdd = { showAddDialog = true },
              onRemove = onRemoveFund,
              onMove = onMoveFund,
              onManualRefresh = onManualRefresh,
              onOpenDetail = { detailCode = it },
            )
          FundTab.Settings ->
            SettingsScreen(
              state = state,
              nowMs = nowMs,
              onModeChange = onModeChange,
              onSaveToken = onSaveToken,
              onClearToken = onClearToken,
              onCheckPermissions = onCheckPermissions,
              onCheckBand = onCheckBand,
              onManualRefresh = onManualRefresh,
              onLoadDemo = onLoadDemo,
            )
        }
      }
    }

    if (detailEntry == null) {
      BottomBar(
        selectedIndex = tabIndex,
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
