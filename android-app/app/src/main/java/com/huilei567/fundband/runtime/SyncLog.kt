package com.huilei567.fundband.runtime

import android.content.Context
import com.huilei567.fundband.BuildConfig
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class LogSource(val label: String) { Phone("手机"), Band("手环"), Both("双端") }

private val clock = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault())
private val bandLine = Regex(
  """(\d{13}) (#\d{1,9} (?:链路打开|链路未就绪|连接诊断|手机链路断开|链路状态异常|请求日历|请求收益|请求自选|请求已发送|请求发送失败|发送超时|手机未回传|接收分片|分片超时|分片异常|分片合并失败|同步数据异常|快照处理失败|收到收益|收到自选|日志发送失败)(?: -?\d{1,10}(?:/\d{1,2})?)?)""",
)

// 只接收约定的事件和数字，避免把消息正文或任意设备数据写进导出文件。
internal fun bandLogText(root: JsonObject): String? {
  val lines = root["lines"] as? JsonArray ?: return null
  if (lines.size > 24) return null
  return lines.map {
    val line = (it as? JsonPrimitive)?.content ?: return null
    val match = bandLine.matchEntire(line) ?: return null
    clock.format(Instant.ofEpochMilli(match.groupValues[1].toLong())) + " " + match.groupValues[2]
  }.joinToString("\n").ifEmpty { "手环暂无记录" }
}

internal fun logReport(source: LogSource, phone: String, band: String, failure: String?): String = buildString {
  appendLine("基金看板 · ${source.label}同步日志 · ${clock.format(Instant.now())}")
  if (source != LogSource.Phone && failure != null) appendLine("本次手环日志获取失败，$failure")
  if (source != LogSource.Band) {
    appendLine("\n【手机】${BuildConfig.VERSION_NAME}")
    appendLine(phone.ifEmpty { "手机暂无记录" })
  }
  if (source != LogSource.Phone) {
    appendLine("\n【手环】")
    if (band.isNotEmpty()) {
      if (failure != null) appendLine("以下为上次收到的缓存")
      appendLine(band)
    } else {
      appendLine("没有手环缓存。请打开手环端基金看板，在设置中点「发送日志到手机」后重试。")
    }
  }
}

internal class SyncLog(context: Context) {
  private val prefs = context.getSharedPreferences("sync_log", Context.MODE_PRIVATE)

  fun record(event: String) {
    val line = "${clock.format(Instant.now())} $event"
    val lines = prefs.getString("phone", "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
    prefs.edit().putString("phone", (lines.takeLast(119) + line).joinToString("\n")).apply()
  }

  fun saveBand(text: String) {
    prefs.edit().putString("band", "接收时间 ${clock.format(Instant.now())}\n$text").apply()
  }

  fun report(source: LogSource, failure: String?) =
    logReport(source, prefs.getString("phone", "").orEmpty(), prefs.getString("band", "").orEmpty(), failure)
}
