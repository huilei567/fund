package com.huilei567.fundband

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.huilei567.fundband.ui.FundBandApp
import com.huilei567.fundband.ui.FundBandTheme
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
          onRenameFund = application.repository::renameFund,
          onRemoveFund = application.repository::removeFund,
          onMoveFund = application.repository::moveFund,
          onSaveTrade = application.repository::saveTrade,
          onRemoveTrade = application.repository::removeTrade,
          onSavePlan = application.repository::saveDcaPlan,
          onRemovePlan = application.repository::removeDcaPlan,
          onTogglePlan = application.repository::toggleDcaPlan,
          onExportBackup = { uri, codes ->
            runCatching {
              contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(application.repository.exportBackup(codes).toByteArray())
              }
            }.onFailure { Toast.makeText(this@MainActivity, "导出失败：${it.message}", Toast.LENGTH_LONG).show() }
          },
          onImportBackup = { uri ->
            val raw = runCatching {
              contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            val error = if (raw.isNullOrBlank()) "读取备份文件失败" else application.repository.importBackup(raw)
            if (error != null) Toast.makeText(this@MainActivity, error, Toast.LENGTH_LONG).show()
          },
          onRefreshProfit = application.repository::refreshProfits,
          onModeChange = application.repository::setMode,
          onCheckDataSources = application.repository::checkDataSources,
          onCheckBand = { application.checkBandConnection() },
          onGetSyncLogs = application::getSyncLogs,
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
