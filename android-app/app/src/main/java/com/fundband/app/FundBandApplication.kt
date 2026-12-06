package com.fundband.app

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.fundband.app.data.FundRepository
import com.fundband.app.runtime.BandConnectionCheckResult
import com.fundband.app.runtime.XiaomiWearableBridge
import com.fundband.app.schedule.FundRefreshWorker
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

  fun checkBandConnection(onResult: (BandConnectionCheckResult) -> Unit = {}) {
    repository.setBandChecking(true)
    wearableBridge.checkConnection { result ->
      repository.setBandChecking(false)
      onResult(result)
    }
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
