package com.fundband.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TushareWireTest {
  @Test
  fun `fund nav response is parsed into rows`() {
    val body =
      """
      {"code":0,"msg":null,"data":{"fields":["ts_code","nav_date","ann_date","unit_nav","adj_nav"],
      "items":[["000001.OF","20261204","20261205",1.2345,1.4567],
               ["000001.OF","20261203","20261204",1.2233,1.4433]]}}
      """.trimIndent()
    val rows = TushareWire.navRows(TushareWire.parseResponse(body, "fund_nav"))
    assertEquals(2, rows.size)
    assertEquals(LocalDate.of(2026, 12, 4), rows[0].navDate)
    assertEquals(1.2345, rows[0].unitNav ?: 0.0, 0.000001)
  }

  @Test
  fun `null nav values stay null instead of zero`() {
    val body =
      """{"code":0,"data":{"fields":["nav_date","unit_nav","adj_nav"],"items":[["20261204",null,null]]}}"""
    val rows = TushareWire.navRows(TushareWire.parseResponse(body, "fund_nav"))
    assertNull(rows.single().unitNav)
    assertNull(NavCalculator.changePct(rows))
  }

  @Test
  fun `calendar response maps is_open flags`() {
    val body =
      """{"code":0,"data":{"fields":["cal_date","is_open"],"items":[["20261204","1"],["20261205","0"]]}}"""
    val days = TushareWire.calendarDays(TushareWire.parseResponse(body, "trade_cal"))
    assertEquals(true, days[LocalDate.of(2026, 12, 4)])
    assertEquals(false, days[LocalDate.of(2026, 12, 5)])
  }

  @Test
  fun `permission errors carry the api name and message`() {
    val error =
      assertThrows(TushareException::class.java) {
        TushareWire.parseResponse(
          """{"code":2002,"msg":"抱歉，您没有访问该接口的权限","data":null}""",
          "rt_etf_k",
        )
      }
    assertEquals(2002, error.code)
    assertEquals("rt_etf_k", error.apiName)
    assertTrue(error.message.orEmpty().contains("权限"))
  }

  @Test
  fun `empty data section yields an empty table`() {
    val table = TushareWire.parseResponse("""{"code":0,"data":null}""", "fund_nav")
    assertTrue(table.rows.isEmpty())
  }
}
