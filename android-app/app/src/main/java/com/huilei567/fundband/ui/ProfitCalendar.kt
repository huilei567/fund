package com.huilei567.fundband.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** 日历里的一个统计格：日 / 周 / 月 / 年 共用同一种格子 */
data class CalendarBucket(
  /** 该格代表的区间起点，同时作为选中标识 */
  val key: LocalDate,
  /** 格内主标签（今 / 日号 / 本周 / 周区间 / 本月 / 年份），空串表示占位空格 */
  val label: String,
  val amount: BigDecimal?,
  /** 当日收益率（百分比数值，0.20 表示 +0.20%），只有日视图有 */
  val percent: BigDecimal? = null,
  val enabled: Boolean = true,
  val isToday: Boolean = false,
  /** 未来日期：画出来但置灰、不显示数值、不可点 */
  val isFuture: Boolean = false,
)

/**
 * 收益网格。格子内容与列数由调用方决定，所以「日 / 周 / 月 / 年」四种粒度共用这一套渲染：
 * 日 → 7 列；周 → 3 列；月 → 4 列；年 → 3 列。
 */
@Composable
fun ProfitGrid(
  buckets: List<CalendarBucket>,
  columns: Int,
  selected: LocalDate?,
  percentMode: Boolean,
  onSelect: (LocalDate) -> Unit,
  modifier: Modifier = Modifier,
  weekdayHeader: List<String>? = null,
) {
  val up = fundUpColor()
  val down = fundDownColor()
  val muted = MaterialTheme.colorScheme.onSurfaceVariant
  val dense = columns >= 7

  Column(modifier.fillMaxWidth()) {
    if (weekdayHeader != null) {
      Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        weekdayHeader.forEach { label ->
          Text(label, Modifier.weight(1f), fontSize = 11.sp, color = muted, textAlign = TextAlign.Center)
        }
      }
    }
    for (row in buckets.chunked(columns)) {
      Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        row.forEach { bucket ->
          BucketCell(
            modifier = Modifier.weight(1f),
            bucket = bucket,
            dense = dense,
            percentMode = percentMode,
            isSelected = selected != null && bucket.key == selected && bucket.enabled,
            up = up,
            down = down,
            muted = muted,
            onClick = { onSelect(bucket.key) },
          )
        }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
      }
    }
  }
}

@Composable
private fun BucketCell(
  modifier: Modifier = Modifier,
  bucket: CalendarBucket,
  dense: Boolean,
  percentMode: Boolean,
  isSelected: Boolean,
  up: Color,
  down: Color,
  muted: Color,
  onClick: () -> Unit,
) {
  val amount = bucket.amount
  val placeholder = bucket.label.isEmpty()
  val paper = if (isSystemInDarkTheme()) FundTokens.Color.SurfaceElevatedDark else Color.White
  val ink = MaterialTheme.colorScheme.onSurface
  val tone = when {
    amount == null -> null
    amount.signum() > 0 -> up
    amount.signum() < 0 -> down
    else -> null
  }
  val background = when {
    placeholder -> Color.Transparent
    isSelected && tone != null -> tone
    isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = .14f)
    // 灰底只给日视图的「今」，月/年视图的当期要保留盈亏色
    bucket.isToday && dense -> ink.copy(alpha = .07f)
    tone != null -> tone.copy(alpha = .12f)
    else -> paper
  }
  val labelColor = when {
    placeholder -> Color.Transparent
    isSelected && tone != null -> Color.White
    bucket.isFuture -> muted.copy(alpha = .45f)
    else -> ink
  }
  val valueColor = when {
    isSelected && tone != null -> Color.White
    tone != null -> tone
    else -> muted
  }
  // 今天但收益还没出来：跟支付宝一样写「未更新」
  val stale = dense && bucket.isToday && !bucket.isFuture && amount == null
  val valueText = when {
    placeholder || bucket.isFuture -> ""
    stale -> "未更新"
    percentMode ->
      when {
        bucket.percent != null -> formatPercent(bucket.percent)
        // 没有收益的日子跟支付宝一样显示 0.00%，真有收益但算不出收益率才写 —
        amount == null || amount.signum() == 0 -> "0.00%"
        else -> "—"
      }
    else -> formatCellAmount(amount ?: BigDecimal.ZERO, dense)
  }

  Box(
    modifier
      .height(if (dense) 44.dp else 60.dp)
      .clip(RoundedCornerShape(if (dense) 8.dp else 10.dp))
      .background(background)
      .clickable(enabled = bucket.enabled, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      // 两行贴紧，整体在格子里居中；行高同步压低，否则默认行距会把日号和金额拉开
      verticalArrangement = Arrangement.spacedBy(if (dense) 0.dp else 1.dp),
    ) {
      if (bucket.label.isNotEmpty()) {
        Text(
          bucket.label,
          fontSize = if (dense) 12.sp else 13.sp,
          lineHeight = if (dense) 14.sp else 16.sp,
          fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
          color = labelColor,
          maxLines = 1,
        )
      }
      if (valueText.isNotEmpty()) {
        Text(
          valueText,
          fontSize = if (stale) 8.sp else if (dense) 9.sp else 11.sp,
          lineHeight = if (dense) 10.sp else 12.sp,
          fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
          color = valueColor,
          maxLines = 1,
        )
      }
    }
  }
}

/** 日历区间切换按钮：白色小圆钮，禁用时图标变淡 */
@Composable
fun CalendarShiftButton(forward: Boolean, enabled: Boolean, onClick: () -> Unit) {
  val dark = isSystemInDarkTheme()
  Box(
    Modifier
      .size(28.dp)
      .clip(CircleShape)
      .background(if (dark) FundTokens.Color.SurfaceDark else Color.White)
      .clickable(enabled = enabled, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      if (forward) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowLeft,
      contentDescription = if (forward) "下一段" else "上一段",
      tint =
        if (enabled) {
          MaterialTheme.colorScheme.onSurface
        } else {
          MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .3f)
        },
      modifier = Modifier.size(17.dp),
    )
  }
}

/** 日历 / 柱状图 视图二选一（支付宝左上那两个小图标） */
@Composable
fun CalendarViewToggle(chartMode: Boolean, onChange: (Boolean) -> Unit) {
  val dark = isSystemInDarkTheme()
  val pill = RoundedCornerShape(FundTokens.Radius.Chip)
  val container = if (dark) FundTokens.Color.SurfaceDark else Color(0xFFE7EBED)
  val active = if (dark) FundTokens.Color.SurfaceElevatedDark else Color.White
  Row(
    Modifier.clip(pill).background(container).padding(2.dp),
    horizontalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    for (chart in listOf(false, true)) {
      val selected = chart == chartMode
      Box(
        Modifier
          .size(30.dp)
          .clip(pill)
          .background(if (selected) active else Color.Transparent)
          .clickable { onChange(chart) },
        contentAlignment = Alignment.Center,
      ) {
        val tint =
          if (selected) {
            MaterialTheme.colorScheme.primary
          } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f)
          }
        if (chart) BarGlyph(tint) else GridGlyph(tint)
      }
    }
  }
}

@Composable
private fun GridGlyph(tint: Color) {
  Canvas(Modifier.size(15.dp)) {
    val stroke = 1.2.dp.toPx()
    val bodyTop = size.height * .18f
    drawRoundRect(
      tint,
      topLeft = Offset(0f, bodyTop),
      size = Size(size.width, size.height - bodyTop),
      cornerRadius = CornerRadius(size.width * .16f),
      style = Stroke(stroke),
    )
    val split = bodyTop + (size.height - bodyTop) * .28f
    drawLine(tint, Offset(0f, split), Offset(size.width, split), stroke)
    for (i in 1..2) {
      val x = size.width * i / 3f
      drawLine(tint, Offset(x, split), Offset(x, size.height), stroke)
    }
  }
}

@Composable
private fun BarGlyph(tint: Color) {
  Canvas(Modifier.size(15.dp)) {
    val width = size.width / 4.4f
    val ratios = listOf(.42f, .72f, .56f, .95f)
    ratios.forEachIndexed { index, ratio ->
      val barHeight = size.height * ratio
      drawRoundRect(
        tint,
        topLeft = Offset(index * width * 1.32f, size.height - barHeight),
        size = Size(width, barHeight),
        cornerRadius = CornerRadius(width / 2f),
      )
    }
  }
}

internal fun formatCellAmount(amount: BigDecimal, dense: Boolean): String {
  val rounded = amount.setScale(2, RoundingMode.HALF_UP)
  // 日视图格子只有 44dp 高、60dp 宽，千元以上省略小数，否则会挤出边界
  val shown = if (dense && rounded.abs() >= BigDecimal(1000)) {
    rounded.setScale(0, RoundingMode.HALF_UP)
  } else {
    rounded
  }
  return (if (shown.signum() > 0) "+" else "") + shown.toPlainString()
}

internal fun formatPercent(percent: BigDecimal): String {
  val rounded = percent.setScale(2, RoundingMode.HALF_UP)
  return (if (rounded.signum() > 0) "+" else "") + rounded.toPlainString() + "%"
}
