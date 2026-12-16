package com.huilei567.fundband

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.huilei567.fundband.data.FundRepository
import com.huilei567.fundband.runtime.LogSource
import com.huilei567.fundband.runtime.XiaomiWearableBridge
import com.huilei567.fundband.schedule.FundRefreshWorker
import java.util.concurrent.TimeUnit

class FundBandApplication : Application() {
  val repository: FundRepository by lazy { FundRepository(this) }
  private lateinit var wearableBridge: XiaomiWearableBridge

  override fun onCreate() {
    super.onCreate()
    wearableBridge = XiaomiWearableBridge(this, repository)
    wearableBridge.start()
    repository.start()
    scheduleRefreshWorker()
  }

  fun checkBandConnection() {
    wearableBridge.checkConnection()
  }

  suspend fun getSyncLogs(source: LogSource) = wearableBridge.getSyncLogs(source)

  fun refreshBandConnection() {
    wearableBridge.refreshIfDisconnected()
  }

  private fun scheduleRefreshWorker() {
    val request =
      PeriodicWorkRequestBuilder<FundRefreshWorker>(30, TimeUnit.MINUTES)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    WorkManager.getInstance(this)
      .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
  }

  private companion object {
    const val WORK_NAME = "fund-refresh-check"
  }
}
