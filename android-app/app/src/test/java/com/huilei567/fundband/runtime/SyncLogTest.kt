package com.huilei567.fundband.runtime

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLogTest {
  @Test
  fun `log selection separates endpoints and labels stale data`() {
    val phone = logReport(LogSource.Phone, "phone-data", "band-data", null)
    assertTrue("phone-data" in phone)
    assertFalse("band-data" in phone)
    val band = logReport(LogSource.Band, "phone-data", "band-data", null)
    assertFalse("phone-data" in band)
    assertTrue("band-data" in band)
    val both = logReport(LogSource.Both, "phone-data", "band-data", "超时")
    assertTrue("phone-data" in both && "band-data" in both && "超时" in both && "缓存" in both)
    assertTrue("没有手环缓存" in logReport(LogSource.Band, "", "", "断开"))
  }

  @Test
  fun `accept only bounded band diagnostic events`() {
    fun parse(line: String, count: Int = 1) = bandLogText(Json.parseToJsonElement(
      """{"lines":[${List(count) { "\"$line\"" }.joinToString()}]}""",
    ).jsonObject)
    val prefix = "1797379200000 #12 "
    assertTrue(parse(prefix + "分片超时 2/12")!!.contains("#12 分片超时 2/12"))
    assertTrue(parse(prefix + "手机未回传")!!.contains("#12 手机未回传"))
    assertNull(parse(prefix + "请求日历", 25))
    assertNull(parse(prefix + "华宝 240022.OF"))
    assertNull(parse(prefix + "收到收益 10.25"))
    assertNull(parse("invalid"))
  }
}
