package com.huilei567.fundband.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

class PublicFundWireTest {
  @Test
  fun `profit history distinguishes net values money fund income and ETF closing prices`() {
    val date = LocalDate.parse("2026-12-07")
    val time = date.atStartOfDay(SHANGHAI_ZONE).toInstant().toEpochMilli()
    val nav = """var Data_netWorthTrend = [{"x":$time,"y":1.2,"equityReturn":2.3}];"""
    val money = """var Data_millionCopiesIncome = [[$time,-0.05]];"""
    val etf = """{"code":0,"data":{"sh510300":{"day":[["2026-12-07","4.2","4.12"]]}}}"""
    assertEquals(ProfitPrice(date.toString(), 1.2), PublicFundWire.fundProfitPrices(nav, date, date).single())
    assertEquals(ProfitPrice(date.toString(), -0.05, true), PublicFundWire.fundProfitPrices(money, date, date).single())
    assertEquals(ProfitPrice(date.toString(), 4.12), PublicFundWire.etfProfitPrices(etf, "sh510300", date, date).single())
  }

  @Test
  fun `net value uses the published return and rejects missing values and out of range dates`() {
    val body = """
      {"ErrCode":0,"Data":{"LSJZList":[
        {"FSRQ":"2026-12-04","DWJZ":"4.0020","JZZZL":"-2.82"},
        {"FSRQ":"2026-12-03","DWJZ":"--","JZZZL":"0"},
        {"FSRQ":"2026-12-02","DWJZ":"4.10","JZZZL":""},
        {"FSRQ":"2026-12-01","DWJZ":"4.11","JZZZL":"0"}
      ]}}
    """.trimIndent()
    val rows = PublicFundWire.navRows(body, LocalDate.parse("2026-12-02"), LocalDate.parse("2026-12-04"))
    assertEquals(listOf(4.002, 4.10), rows.map { it.unitNav })
    assertEquals(-2.82, rows.first().changePct!!, 0.000001)
    assertNull(rows.last().changePct)
  }

  @Test
  fun `fund info matches the exact fund and ignores securities sharing its code`() {
    val body = """{"ErrCode":0,"Datas":[
      {"CODE":"000002","NAME":"其他基金","CATEGORY":700},
      {"CODE":"000001","NAME":"上证指数","CATEGORY":600},
      {"CODE":"000001","NAME":"无法确认的证券"},
      {"CODE":"000001","NAME":"华夏成长","CATEGORY":700,"FundBaseInfo":{"FCODE":"000001","FUNDTYPE":"002"}}
    ]}"""
    assertEquals(FundInfo("华夏成长", false), PublicFundWire.fundInfo(body, "000001"))
    assertNull(PublicFundWire.fundInfo(body, "000003"))
  }

  @Test
  fun `QDII uses provider classification even when ETF names omit QDII`() {
    val body = """{"ErrCode":0,"Datas":[
      {"CODE":"513100","NAME":"纳指ETF国泰","FundBaseInfo":{"FCODE":"513100","FUNDTYPE":"007","FTYPE":"指数型-海外股票"}},
      {"CODE":"510300","NAME":"沪深300ETF","CATEGORY":700,"FundBaseInfo":{"FUNDTYPE":"001","FTYPE":"指数型-股票"}},
      {"CODE":"001061","NAME":"收益债券","CATEGORY":700,"FundBaseInfo":{"FTYPE":"QDII-纯债"}},
      {"CODE":"018044","NAME":"天弘纳斯达克100指数发起(QDII)C","CATEGORY":700,
        "FundBaseInfo":{"FCODE":"018044"}},
      {"CODE":"123456","NAME":"未知分类","CATEGORY":700}
    ]}"""
    assertEquals(true, PublicFundWire.fundInfo(body, "513100")?.isQdii)
    assertEquals(false, PublicFundWire.fundInfo(body, "510300")?.isQdii)
    assertEquals(true, PublicFundWire.fundInfo(body, "001061")?.isQdii)
    assertEquals(true, PublicFundWire.fundInfo(body, "018044")?.isQdii)
    assertEquals(FundInfo("未知分类", null), PublicFundWire.fundInfo(body, "123456"))
  }

  @Test
  fun `provider error is distinct from an empty result`() {
    val date = LocalDate.parse("2026-12-07")
    assertTrue(PublicFundWire.navRows("""{"ErrCode":0,"Data":null}""", date, date).isEmpty())
    assertThrows(IOException::class.java) { PublicFundWire.navRows("""{"ErrCode":1}""", date, date) }
    assertThrows(IOException::class.java) { PublicFundWire.navRows("<html/>", date, date) }
  }

  @Test
  fun `etf uses the last quote minute and same session previous close`() {
    val quoteFields = List(31) { index ->
      when (index) {
        4 -> "\"4.080\""
        30 -> "\"20261207161439\""
        else -> "null"
      }
    }.joinToString(",")
    val body = """
      {"code":0,"data":{"sh510300":{
        "data":{"date":"20261207","data":["1459 4.062 10","1530 4.063 12"]},
        "qt":{"sh510300":[$quoteFields]}
      }}}
    """.trimIndent()
    val quote = requireNotNull(PublicFundWire.etfQuote(body, "sh510300"))
    assertEquals(4.063, quote.close, 0.000001)
    assertEquals(4.080, quote.preClose!!, 0.000001)
    assertEquals("2026-12-07T15:30:00+08:00", quote.tradeTime)
    assertNull(PublicFundWire.etfQuote(body.replace("20261207161439", "20261208100000"), "sh510300")?.preClose)
    assertNull(PublicFundWire.etfQuote(body, "sz159915"))
  }

  @Test
  fun `sina calendar identifies holidays without inventing days outside the feed`() {
    val body = requireNotNull(javaClass.getResource("/sina-calendar.txt")).readText()
    val days = SinaTradingCalendar.days(body, LocalDate.parse("2026-09-30"), LocalDate.parse("2027-01-05"))
    assertEquals(true, days[LocalDate.parse("2026-09-30")])
    assertFalse(days.getValue(LocalDate.parse("2026-10-01")))
    assertFalse(days.getValue(LocalDate.parse("2026-12-06")))
    assertEquals(true, days[LocalDate.parse("2026-12-07")])
    assertEquals(true, days[LocalDate.parse("2026-12-31")])
    assertNull(days[LocalDate.parse("2027-01-04")])
    assertThrows(IOException::class.java) {
      SinaTradingCalendar.days("var datelist=\"LC/\";", LocalDate.parse("2026-12-07"), LocalDate.parse("2026-12-07"))
    }
  }
}
