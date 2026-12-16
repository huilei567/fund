package com.huilei567.fundband.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 与 CodexQuota 共享的视觉基线：克制、紧凑、玻璃卡片、低强度阴影。 */
object FundTokens {
  object Color {
    val BackgroundLight = Color(0xFFEAF0F3)
    val BackgroundDark = Color(0xFF10171B)
    val BackgroundMiddleDark = Color(0xFF18262C)
    val SurfaceLight = Color(0xFFF8FBFB)
    val SurfaceElevatedLight = Color(0xFFF9FBFB)
    val SurfaceDark = Color(0xFF202E34)
    val SurfaceElevatedDark = Color(0xFF26363D)
    val SurfaceStrongDark = Color(0xFF2B3B42)
    val InkLight = Color(0xFF20262A)
    val InkDark = Color(0xFFF2F6F7)
    val MutedLight = Color(0xFF68747D)
    val MutedDark = Color(0xFFB3C0C5)
    val Primary = Color(0xFF176FAF)
    val PrimaryDark = Color(0xFF91C7F0)
    val Up = Color(0xFFC5423E)
    val UpDark = Color(0xFFFF9A94)
    val Down = Color(0xFF198052)
    val DownDark = Color(0xFF72D6A6)
    val Warning = Color(0xFFA96E00)
    val WarningDark = Color(0xFFFFC968)
    val Error = Color(0xFFC5423E)
    val ErrorDark = Color(0xFFFFB4AB)
    val DividerLight = Color(0x26808D91)
    val DividerDark = Color(0x38DBE5E4)
    val GlassBorderLight = Color(0xBFFFFFFF)
    val GlassBorderDark = Color(0x33FFFFFF)
  }

  object Radius {
    val Card = 24.dp
    val Chip = 50.dp
    val Button = 18.dp
    val Navigation = 28.dp
  }

  object Space {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 22.dp
    val Page = 16.dp
  }

  object Type {
    val PageTitle = 24.sp
    val SectionTitle = 14.sp
    val Body = 13.sp
    val Supporting = 11.sp
    val Caption = 10.sp
    val Value = 20.sp
    val DetailValue = 30.sp
  }
}

private val FundLightColors =
  lightColorScheme(
    primary = FundTokens.Color.Primary,
    onPrimary = Color.White,
    secondary = FundTokens.Color.Warning,
    tertiary = FundTokens.Color.Down,
    error = FundTokens.Color.Error,
    background = FundTokens.Color.BackgroundLight,
    surface = FundTokens.Color.SurfaceLight,
    onBackground = FundTokens.Color.InkLight,
    onSurface = FundTokens.Color.InkLight,
    onSurfaceVariant = FundTokens.Color.MutedLight,
    surfaceVariant = Color(0xFFE4EAE9),
  )

private val FundDarkColors =
  darkColorScheme(
    primary = FundTokens.Color.PrimaryDark,
    onPrimary = Color(0xFF07324F),
    secondary = FundTokens.Color.WarningDark,
    onSecondary = Color(0xFF3D2700),
    tertiary = FundTokens.Color.DownDark,
    onTertiary = Color(0xFF003824),
    error = FundTokens.Color.ErrorDark,
    onError = Color(0xFF690005),
    background = FundTokens.Color.BackgroundDark,
    onBackground = FundTokens.Color.InkDark,
    surface = FundTokens.Color.SurfaceDark,
    onSurface = FundTokens.Color.InkDark,
    onSurfaceVariant = FundTokens.Color.MutedDark,
    surfaceVariant = FundTokens.Color.SurfaceElevatedDark,
    outline = Color(0xFF829197),
    outlineVariant = Color(0xFF46565D),
  )

@Composable
fun FundBandTheme(content: @Composable () -> Unit) {
  MaterialTheme(colorScheme = if (isSystemInDarkTheme()) FundDarkColors else FundLightColors, content = content)
}

@Composable
fun fundUpColor(): Color = if (isSystemInDarkTheme()) FundTokens.Color.UpDark else FundTokens.Color.Up

@Composable
fun fundDownColor(): Color = if (isSystemInDarkTheme()) FundTokens.Color.DownDark else FundTokens.Color.Down

@Composable
fun fundWarningColor(): Color = if (isSystemInDarkTheme()) FundTokens.Color.WarningDark else FundTokens.Color.Warning

@Composable
fun fundErrorColor(): Color = if (isSystemInDarkTheme()) FundTokens.Color.ErrorDark else FundTokens.Color.Error

@Composable
fun changeColor(changePct: Double?): Color =
  when {
    changePct == null -> MaterialTheme.colorScheme.onSurfaceVariant
    changePct > 0.004 -> fundUpColor()
    changePct < -0.004 -> fundDownColor()
    else -> MaterialTheme.colorScheme.onSurfaceVariant
  }

/** 页面背景：渐变 + 左上角柔光，低沉、不做全屏模糊。 */
@Composable
fun PageBackground(content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
  val dark = isSystemInDarkTheme()
  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(
          if (dark) {
            Brush.linearGradient(
              listOf(FundTokens.Color.BackgroundDark, FundTokens.Color.BackgroundMiddleDark, Color(0xFF131A1E)),
            )
          } else {
            Brush.linearGradient(listOf(Color(0xFFF4F8FA), Color(0xFFEEF2EE), Color(0xFFF7F0E9)))
          },
        ),
  ) {
    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .background(
            Brush.radialGradient(
              colors =
                if (dark) listOf(Color(0x304B7280), Color.Transparent)
                else listOf(Color(0x55D8EBF8), Color.Transparent),
              center = Offset.Zero,
              radius = 860f,
            ),
          ),
    )
    content()
  }
}

@Composable
fun glassSurface(alpha: Float = .56f): Color =
  if (isSystemInDarkTheme()) {
    when {
      alpha >= .7f -> FundTokens.Color.SurfaceStrongDark
      alpha >= .55f -> FundTokens.Color.SurfaceElevatedDark
      else -> FundTokens.Color.SurfaceDark
    }
  } else {
    if (alpha >= .7f) FundTokens.Color.SurfaceElevatedLight else FundTokens.Color.SurfaceLight
  }

@Composable
internal fun GlassIconButton(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true) {  IconButton(
    onClick = onClick,
    enabled = enabled,
    modifier = Modifier.background(glassSurface(alpha = .54f), CircleShape).size(38.dp),
  ) {
    Icon(
      icon,
      contentDescription = label,
      tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f),
      modifier = Modifier.size(19.dp),
    )
  }
}

/** 和 GlassIconButton 同高的文字胶囊，用于「导入」这类需要语义明确的次要操作。 */
@Composable
internal fun GlassTextButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
  Surface(
    onClick = onClick,
    enabled = enabled,
    shape = CircleShape,
    color = glassSurface(alpha = .54f),
    contentColor =
      if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .38f),
  ) {
    Text(
      text,
      modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
      fontSize = FundTokens.Type.Caption,
      fontWeight = FontWeight.SemiBold,
    )
  }
}

@Composable
fun GlassCard(
  modifier: Modifier = Modifier,
  shape: RoundedCornerShape = RoundedCornerShape(FundTokens.Radius.Card),
  color: Color = glassSurface(),
  shadowElevation: androidx.compose.ui.unit.Dp = 1.dp,
  content: @Composable () -> Unit,
) {
  Box(
    modifier =
      modifier
        .shadow(shadowElevation, shape)
        .clip(shape)
        .background(color)
        .border(
          1.dp,
          if (isSystemInDarkTheme()) FundTokens.Color.GlassBorderDark else FundTokens.Color.GlassBorderLight,
          shape,
        ),
  ) {
    content()
  }
}

@Composable
fun StatusPill(label: String, color: Color, modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier.widthIn(max = 128.dp),
    shape = CircleShape,
    color = glassSurface(alpha = .54f),
    border =
      BorderStroke(
        1.dp,
        if (isSystemInDarkTheme()) FundTokens.Color.GlassBorderDark else FundTokens.Color.GlassBorderLight,
      ),
    shadowElevation = 1.dp,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Box(Modifier.size(6.dp).background(color, CircleShape))
      Text(
        label,
        fontSize = FundTokens.Type.Supporting,
        fontWeight = FontWeight.Bold,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
  Text(
    text,
    modifier = modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
    fontSize = FundTokens.Type.SectionTitle,
    fontWeight = FontWeight.SemiBold,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
}

@Composable
fun ThinDivider(modifier: Modifier = Modifier) {
  Box(
    modifier
      .fillMaxWidth()
      .height(1.dp)
      .background(
        if (isSystemInDarkTheme()) FundTokens.Color.DividerDark else FundTokens.Color.DividerLight,
      ),
  )
}

/** 分段控制器：整体一个浅灰容器，选中项是白色小块 + 蓝字（支付宝那种）。 */
@Composable
fun SegmentedControl(
  options: List<String>,
  selectedIndex: Int,
  onSelect: (Int) -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
) {
  val dark = isSystemInDarkTheme()
  val pill = RoundedCornerShape(FundTokens.Radius.Chip)
  val container = if (dark) FundTokens.Color.SurfaceDark else Color(0xFFE7EBED)
  val active = if (dark) FundTokens.Color.SurfaceElevatedDark else Color.White
  val dim = if (enabled) 1f else .45f
  Row(
    modifier
      .clip(pill)
      .background(container.copy(alpha = container.alpha * dim))
      .padding(2.dp),
    horizontalArrangement = Arrangement.spacedBy(2.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    options.forEachIndexed { index, label ->
      val selected = index == selectedIndex
      Box(
        Modifier
          .shadow(if (selected && enabled) 1.dp else 0.dp, pill)
          .clip(pill)
          .background(if (selected && enabled) active else Color.Transparent)
          .clickable(enabled = enabled) { onSelect(index) }
          .padding(horizontal = 13.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          label,
          fontSize = FundTokens.Type.Body,
          fontWeight = if (selected && enabled) FontWeight.SemiBold else FontWeight.Normal,
          color =
            if (selected && enabled) {
              MaterialTheme.colorScheme.primary
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else .55f)
            },
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
fun FundChip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
  val dark = isSystemInDarkTheme()
  val shape = RoundedCornerShape(FundTokens.Radius.Chip)
  val container =
    when {
      selected -> MaterialTheme.colorScheme.primary
      dark -> FundTokens.Color.SurfaceDark
      else -> Color(0xFFE7EBED)
    }
  val contentColor =
    if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
  Box(
    modifier
      .clip(shape)
      .background(container)
      .toggleable(value = selected, role = Role.Checkbox) { onClick() }
      .padding(horizontal = 13.dp, vertical = 7.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      label,
      fontSize = FundTokens.Type.Body,
      fontWeight = FontWeight.Medium,
      color = contentColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
