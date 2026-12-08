package com.fundband.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.fundband.app.ui.FundBandApp
import com.fundband.app.ui.FundBandTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val application = application as FundBandApplication
    setContent {
      val state by application.repository.state.collectAsState()
      var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
      LaunchedEffect(Unit) {
        while (true) {
          nowMs = System.currentTimeMillis()
          delay(30_000L)
        }
      }
      FundBandTheme {
        FundBandApp(
          state = state,
          nowMs = nowMs,
          onAddFund = { code, name, kind -> application.repository.addFund(code, name, kind) },
          onRemoveFund = application.repository::removeFund,
          onMoveFund = application.repository::moveFund,
          onSaveHolding = application.repository::saveHolding,
          onRemoveHolding = application.repository::removeHolding,
          onRefreshProfit = application.repository::refreshProfit,
          onModeChange = application.repository::setMode,
          onCheckDataSources = application.repository::checkDataSources,
          onCheckBand = { application.checkBandConnection() },
          onManualRefresh = application.repository::requestManualRefresh,
          onLoadDemo = application.repository::loadDemoData,
          onClearNotice = application.repository::clearNotice,
        )
      }
    }
  }

  override fun onResume() {
    super.onResume()
    val application = application as FundBandApplication
    application.refreshBandConnection()
    application.repository.runDueChecks()
  }
}
