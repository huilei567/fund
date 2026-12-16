Add-Type -AssemblyName System.Drawing

$outDir = Join-Path $PSScriptRoot '..\dist\astrobox-media'
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

function New-Canvas([int]$width, [int]$height, [string]$color) {
  $bmp = [System.Drawing.Bitmap]::new($width, $height)
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
  $g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
  $g.Clear([System.Drawing.ColorTranslator]::FromHtml($color))
  return @{ Bitmap = $bmp; Graphics = $g }
}

function New-Brush([string]$color) { return [System.Drawing.SolidBrush]::new([System.Drawing.ColorTranslator]::FromHtml($color)) }
function Draw-Text($g, [string]$text, [float]$x, [float]$y, [float]$size, [string]$color, [bool]$bold = $false) {
  $style = if ($bold) { [System.Drawing.FontStyle]::Bold } else { [System.Drawing.FontStyle]::Regular }
  $font = [System.Drawing.Font]::new('Microsoft YaHei UI', $size, $style, [System.Drawing.GraphicsUnit]::Pixel)
  $g.DrawString($text, $font, (New-Brush $color), $x, $y)
  $font.Dispose()
}
function Save-Canvas($canvas, [string]$name) {
  $path = Join-Path $outDir $name
  $canvas.Bitmap.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
  $canvas.Graphics.Dispose(); $canvas.Bitmap.Dispose()
}
function Round-Rect($g, [string]$fill, [float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
  $path = [System.Drawing.Drawing2D.GraphicsPath]::new()
  $d = $r * 2
  $path.AddArc($x, $y, $d, $d, 180, 90); $path.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
  $path.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90); $path.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
  $path.CloseFigure(); $g.FillPath((New-Brush $fill), $path); $path.Dispose()
}

# 3:2 marketplace cover.
$c = New-Canvas 1200 800 '#10171B'; $g = $c.Graphics
$g.FillEllipse((New-Brush '#172A35'), 675, 90, 620, 620)
$g.FillEllipse((New-Brush '#1B3541'), 730, 145, 510, 510)
Draw-Text $g '基金看板' 74 112 74 '#F2F6F7' $true
Draw-Text $g '行情速览 · 收益记录 · 手环同步' 78 208 27 '#B3C0C5'
Round-Rect $g '#090E12' 790 90 245 610 82
Round-Rect $g '#18262C' 807 118 211 548 66
Round-Rect $g '#202E34' 824 145 177 495 52
Draw-Text $g '自选基金' 853 184 21 '#F2F6F7' $true
Round-Rect $g '#0B2A25' 864 224 100 31 15
Draw-Text $g '已同步' 888 229 15 '#72D6A6' $true
$rows = @(@('沪深300ETF','+1.26%','#FF9A94'), @('中证500ETF','−0.48%','#72D6A6'), @('创业板ETF','+0.62%','#FF9A94'), @('债券基金','+0.12%','#FF9A94'))
$yy = 286
foreach ($row in $rows) {
  Draw-Text $g $row[0] 842 $yy 15 '#F2F6F7' $true
  Draw-Text $g $row[1] 928 ($yy + 23) 14 $row[2] $true
  $g.DrawLine([System.Drawing.Pens]::DarkSlateGray, 842, $yy + 53, 984, $yy + 53)
  $yy += 72
}
$g.DrawLine([System.Drawing.Pens]::LightSeaGreen, 92, 493, 230, 452)
$g.DrawLine([System.Drawing.Pens]::LightSeaGreen, 230, 452, 352, 472)
$g.DrawLine([System.Drawing.Pens]::LightSeaGreen, 352, 472, 476, 374)
$g.DrawLine([System.Drawing.Pens]::LightSeaGreen, 476, 374, 628, 399)
$g.DrawLine([System.Drawing.Pens]::LightSeaGreen, 628, 399, 735, 312)
Round-Rect $g '#176FAF' 78 603 276 62 22
Draw-Text $g '小米手环行情伴侣' 111 619 21 '#FFFFFF' $true
Save-Canvas $c '封面-3比2.png'

# Three phone style previews based on app screens and actual Vela pages.
$scenes = @('自选基金', '收益日历', '手环行情')
for ($i = 0; $i -lt 3; $i++) {
  $c = New-Canvas 900 1600 '#EAF0F3'; $g = $c.Graphics
  Draw-Text $g '基金看板' 72 64 42 '#20262A' $true
  Draw-Text $g $scenes[$i] 72 134 25 '#68747D'
  Round-Rect $g '#F8FBFB' 52 205 796 1285 34
  if ($i -eq 0) {
    Draw-Text $g '自选基金' 92 248 31 '#20262A' $true
    Draw-Text $g '行情已更新 · 15:00' 92 297 20 '#198052'
    $rows = @(@('沪深300ETF','510300.SH · ETF','+1.26%','#C5423E'), @('中证500ETF','510500.SH · ETF','−0.48%','#198052'), @('创业板ETF','159915.SZ · ETF','+0.62%','#C5423E'), @('华夏成长','000001.OF · 基金','+0.35%','#C5423E'))
    $y = 380
    foreach ($row in $rows) {
      Round-Rect $g '#EEF2F4' 82 $y 735 172 24
      Draw-Text $g $row[0] 116 ($y + 30) 27 '#20262A' $true
      Draw-Text $g $row[1] 116 ($y + 81) 19 '#68747D'
      Draw-Text $g $row[2] 650 ($y + 58) 26 $row[3] $true
      $y += 194
    }
    Round-Rect $g '#FFFFFF' 82 1200 735 120 26
    Draw-Text $g '+ 添加基金' 350 1238 27 '#176FAF' $true
  } elseif ($i -eq 1) {
    Draw-Text $g '收益' 92 248 31 '#20262A' $true
    Round-Rect $g '#EEF2F4' 88 321 716 66 22
    Draw-Text $g '日      周      月      年' 132 339 23 '#176FAF' $true
    Round-Rect $g '#FFFFFF' 88 414 716 670 28
    Draw-Text $g '2026年12月' 340 450 27 '#20262A' $true
    Draw-Text $g '日     一     二     三     四     五     六' 130 526 20 '#68747D'
    $days = 1
    for ($r = 0; $r -lt 5; $r++) { for ($col = 0; $col -lt 7; $col++) { $x = 126 + $col * 90; $y = 592 + $r * 86; if ($days -le 31) { Round-Rect $g $(if ($days % 3 -eq 0) {'#E2F2EA'} else {'#F4F7F8'}) $x $y 68 66 14; Draw-Text $g "$days" ($x + 24) ($y + 9) 17 '#68747D'; Draw-Text $g $(if ($days % 2 -eq 0) {'+'} else {'−'}) ($x + 25) ($y + 34) 19 $(if ($days % 2 -eq 0) {'#C5423E'} else {'#198052'}) $true }; $days++ } }
    Round-Rect $g '#FFFFFF' 88 1120 716 240 28
    Draw-Text $g '本月收益' 126 1155 23 '#68747D'
    Draw-Text $g '+ ¥ 286.40' 126 1200 45 '#C5423E' $true
    Draw-Text $g '按日期查看每日及区间收益' 126 1280 19 '#68747D'
  } else {
    Draw-Text $g '手环行情速览' 92 248 31 '#20262A' $true
    Draw-Text $g '与手机自选列表同步' 92 299 20 '#68747D'
    Round-Rect $g '#10171B' 210 370 480 910 150
    Round-Rect $g '#18262C' 230 397 440 857 128
    Draw-Text $g '基金看板' 354 465 29 '#F2F6F7' $true
    Round-Rect $g '#0B2A25' 360 520 180 48 24
    Draw-Text $g '● 已同步' 397 532 20 '#72D6A6' $true
    $rows = @(@('沪深300ETF','+1.26%','#FF9A94'), @('中证500ETF','−0.48%','#72D6A6'), @('创业板ETF','+0.62%','#FF9A94'), @('华夏成长','待公布','#FFC968'))
    $y = 615
    foreach ($row in $rows) {
      Draw-Text $g $row[0] 272 $y 22 '#F2F6F7' $true
      Draw-Text $g $row[1] 500 ($y + 32) 19 $row[2] $true
      $g.DrawLine([System.Drawing.Pens]::DarkSlateGray, 270, $y + 68, 650, $y + 68)
      $y += 130
    }
    Draw-Text $g '列表 · 涨跌 · 净值日期 · 刷新' 250 1335 20 '#68747D'
  }
  Save-Canvas $c "预览图-$($i + 1).png"
}
Get-ChildItem $outDir -File | Select-Object Name,Length
