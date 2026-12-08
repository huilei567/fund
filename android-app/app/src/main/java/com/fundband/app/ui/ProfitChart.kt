package com.fundband.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fundband.app.data.ProfitAmount
import com.fundband.app.data.ProfitPeriod
import com.fundband.app.data.formatProfit
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.math.abs

internal const val PROFIT_CHART_PAGE_SIZE = 10

internal fun profitChartPage(rows: List<ProfitAmount>, page: Int): List<ProfitAmount> {
  if (rows.isEmpty()) return emptyList()
  val index = page.coerceIn(0, rows.lastIndex / PROFIT_CHART_PAGE_SIZE)
  val start = index * PROFIT_CHART_PAGE_SIZE
  return rows.subList(start, minOf(start + PROFIT_CHART_PAGE_SIZE, rows.size)).asReversed()
}

private fun BigDecimal.chartAmount(): BigDecimal = setScale(2, RoundingMode.HALF_UP)

internal class ProfitChartScale(amounts: List<BigDecimal>) {
  private val values = amounts.map { it.chartAmount() }
  private val limit = values.maxOfOrNull { it.abs() } ?: BigDecimal.ZERO
  val upper = if (values.any { it.signum() > 0 }) limit else BigDecimal.ZERO
  val lower = if (values.any { it.signum() < 0 }) -limit else BigDecimal.ZERO
  private val span = upper - lower

  fun y(amount: BigDecimal): Float = if (span.signum() == 0) .5f else {
    (upper - amount.chartAmount()).divide(span, MathContext.DECIMAL64).toFloat().coerceIn(0f, 1f)
  }
}

internal fun ProfitPeriod.dateLabel(date: LocalDate): String = when (this) {
  ProfitPeriod.Year -> "${date.year} 年"
  ProfitPeriod.Month -> date.toString().take(7)
  ProfitPeriod.Week -> "${date} 至 ${date.plusDays(6)}"
  ProfitPeriod.Day -> date.toString()
}

@Composable
internal fun ProfitChart(rows: List<ProfitAmount>, period: ProfitPeriod, fundCode: String?) {
  if (rows.isEmpty()) return

  var requestedPage by rememberSaveable(period, fundCode) { mutableIntStateOf(0) }
  var selectedDate by rememberSaveable(period, fundCode) { mutableStateOf<String?>(null) }
  val lastPage = rows.lastIndex / PROFIT_CHART_PAGE_SIZE
  val page = requestedPage.coerceIn(0, lastPage)
  val bars = remember(rows, page) { profitChartPage(rows, page) }
  val selected = bars.firstOrNull { it.date.toString() == selectedDate } ?: bars.last()
  val scale = remember(bars) { ProfitChartScale(bars.map { it.amount }) }
  val gain = fundUpColor()
  val loss = fundDownColor()
  val neutral = MaterialTheme.colorScheme.onSurfaceVariant
  val highlight = MaterialTheme.colorScheme.primary.copy(alpha = .12f)
  val guide = neutral.copy(alpha = .19f)
  val zero = scale.y(BigDecimal.ZERO)

  GlassCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("盈亏分布", Modifier.weight(1f), fontSize = FundTokens.Type.SectionTitle, fontWeight = FontWeight.SemiBold)
        Text("金额（元）", fontSize = FundTokens.Type.Caption, color = neutral)
      }
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(period.dateLabel(selected.date), Modifier.weight(1f), fontSize = FundTokens.Type.Body, color = neutral)
        val color = when (selected.amount.chartAmount().signum()) {
          1 -> gain
          -1 -> loss
          else -> neutral
        }
        Text(formatProfit(selected.amount), fontSize = FundTokens.Type.SectionTitle, fontWeight = FontWeight.SemiBold, color = color)
      }
      Row(Modifier.fillMaxWidth().height(114.dp)) {
        Box(Modifier.width(52.dp).fillMaxHeight()) {
          if (scale.upper.signum() != 0) ChartAxisLabel(axisAmount(scale.upper), Modifier.align(Alignment.TopStart))
          if (scale.lower.signum() != 0) ChartAxisLabel(axisAmount(scale.lower), Modifier.align(Alignment.BottomStart))
          val zeroLabel = when (zero) {
            0f -> Alignment.TopStart
            1f -> Alignment.BottomStart
            else -> Alignment.CenterStart
          }
          ChartAxisLabel("0", Modifier.align(zeroLabel))
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
          Canvas(Modifier.matchParentSize()) {
            val bottom = (size.height - 1.dp.toPx()).coerceAtLeast(0f)
            fun line(y: Float, highlighted: Boolean) {
              drawLine(
                if (highlighted) neutral.copy(alpha = .55f) else guide,
                Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(),
              )
            }
            line(.5f * bottom, zero == .5f)
            if (scale.upper.signum() != 0 || zero == 0f) line(0f, zero == 0f)
            if (scale.lower.signum() != 0 || zero == 1f) line(bottom, zero == 1f)
          }
          Row(Modifier.matchParentSize().selectableGroup()) {
            for (bar in bars) {
              val isSelected = bar.date == selected.date
              val label = "${period.dateLabel(bar.date)}，${formatProfit(bar.amount)}"
              Canvas(
                Modifier.weight(1f).fillMaxHeight()
                  .selectable(isSelected, role = Role.RadioButton, onClick = { selectedDate = bar.date.toString() })
                  .semantics { contentDescription = label },
              ) {
                val bottom = (size.height - 1.dp.toPx()).coerceAtLeast(0f)
                val baseline = zero * bottom
                val value = scale.y(bar.amount) * bottom
                val barWidth = minOf(size.width * .62f, 20.dp.toPx())
                val left = (size.width - barWidth) / 2f
                if (isSelected) {
                  drawRoundRect(highlight, size = size, cornerRadius = CornerRadius(6.dp.toPx()))
                }
                val color = when (bar.amount.chartAmount().signum()) {
                  1 -> gain
                  -1 -> loss
                  else -> neutral
                }.copy(alpha = if (isSelected) 1f else .72f)
                if (value == baseline) {
                  drawLine(color, Offset(left, baseline), Offset(left + barWidth, baseline), 2.dp.toPx())
                } else {
                  val height = abs(value - baseline)
                  val corner = minOf(3.dp.toPx(), barWidth / 2f, height / 2f)
                  drawRoundRect(
                    color, Offset(left, minOf(value, baseline)), Size(barWidth, height), CornerRadius(corner),
                  )
                }
              }
            }
          }
        }
      }
      Row(
        Modifier.fillMaxWidth().padding(start = 52.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        ChartAxisLabel(axisDate(bars.first().date, period))
        if (bars.size > 1) ChartAxisLabel(axisDate(bars.last().date, period))
      }
      if (lastPage > 0) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          TextButton(onClick = {
            requestedPage = page + 1
            selectedDate = null
          }, enabled = page < lastPage) { Text("较早") }
          ChartAxisLabel("${page + 1} / ${lastPage + 1}")
          TextButton(onClick = {
            requestedPage = page - 1
            selectedDate = null
          }, enabled = page > 0) { Text("较新") }
        }
      }
    }
  }
}

@Composable
private fun ChartAxisLabel(text: String, modifier: Modifier = Modifier) {
  Text(text, modifier, fontSize = FundTokens.Type.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun axisAmount(amount: BigDecimal): String {
  val magnitude = amount.abs()
  return when {
    magnitude >= BigDecimal("100000000") -> amount.movePointLeft(8).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "亿"
    magnitude >= BigDecimal("10000") -> amount.movePointLeft(4).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "万"
    else -> amount.stripTrailingZeros().toPlainString()
  }
}

private fun axisDate(date: LocalDate, period: ProfitPeriod): String = when (period) {
  ProfitPeriod.Year -> date.year.toString()
  ProfitPeriod.Month -> date.toString().take(7)
  ProfitPeriod.Week, ProfitPeriod.Day -> date.toString().substring(5)
}
