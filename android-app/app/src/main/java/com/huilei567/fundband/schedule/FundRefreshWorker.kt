package com.huilei567.fundband.schedule

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.huilei567.fundband.FundBandApplication

/**
 * 每 30 分钟检查一次是否到了净值 / ETF 的到期时点。
 * 真正是否请求由 SchedulePlanner 决定，这里不缓存业务状态。
 */
class FundRefreshWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
  override suspend fun doWork(): Result {
    val application = applicationContext as? FundBandApplication ?: return Result.success()
    application.repository.runDueChecksNow()
    return Result.success()
  }
}
