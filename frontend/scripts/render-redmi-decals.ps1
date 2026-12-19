# Renders the two decal textures used by build-redmi-k100-pro-max.mjs.
#   logo.png     - "REDMI" wordmark (white on transparent, tinted by the material)
#   speaker.png  - "SOUND BY BOSE" lettering plus the speaker grille dots
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File render-redmi-decals.ps1 -OutDir <dir>

param(
  [Parameter(Mandatory = $true)][string]$OutDir
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

function New-Canvas([int]$Width, [int]$Height) {
  $bitmap = New-Object System.Drawing.Bitmap($Width, $Height, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
  $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
  $graphics.Clear([System.Drawing.Color]::Transparent)
  $graphics.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
  $graphics.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
  return @{ Bitmap = $bitmap; Graphics = $graphics }
}

function New-TextPath([string]$Text, [string]$Family, [System.Drawing.FontStyle]$Style, [single]$Size, [single]$X, [single]$Y) {
  $path = New-Object System.Drawing.Drawing2D.GraphicsPath
  $fontFamily = New-Object System.Drawing.FontFamily($Family)
  $path.AddString($Text, $fontFamily, [int]$Style, $Size, (New-Object System.Drawing.PointF($X, $Y)), [System.Drawing.StringFormat]::GenericTypographic)
  $fontFamily.Dispose()
  return $path
}

function Get-CapSize([string]$Family, [System.Drawing.FontStyle]$Style, [string]$Sample, [single]$CapPixels) {
  $probe = New-TextPath $Sample $Family $Style 100 0 0
  $height = $probe.GetBounds().Height
  $probe.Dispose()
  return [single](100 * $CapPixels / $height)
}

# Draws each glyph separately so the ink boxes can be spaced apart.
function Draw-SpacedText($Graphics, [string]$Text, [string]$Family, [System.Drawing.FontStyle]$Style, [single]$Size, [single]$CenterX, [single]$BaselineY, [single]$Spacing) {
  $brush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::White)
  $ink = @()
  foreach ($char in $Text.ToCharArray()) {
    $path = New-TextPath ([string]$char) $Family $Style $Size 0 0
    $ink += $path.GetBounds()
    $path.Dispose()
  }
  $total = $Spacing * ($Text.Length - 1)
  foreach ($box in $ink) { $total += $box.Width }
  $x = $CenterX - $total / 2
  for ($i = 0; $i -lt $Text.Length; $i++) {
    $box = $ink[$i]
    $path = New-TextPath ([string]$Text[$i]) $Family $Style $Size ([single]($x - $box.X)) ([single]($BaselineY - $box.Bottom))
    $Graphics.FillPath($brush, $path)
    $path.Dispose()
    $x += $box.Width + $Spacing
  }
  $brush.Dispose()
}

# ---- REDMI wordmark -------------------------------------------------------
# The decal plane is 19 x 4.6 mm, so 1024 x 248 px gives 53.9 px per mm.
$logo = New-Canvas 1024 248
$logoSize = Get-CapSize 'Arial Black' ([System.Drawing.FontStyle]::Regular) 'REDMI' 172
Draw-SpacedText $logo.Graphics 'REDMI' 'Arial Black' ([System.Drawing.FontStyle]::Regular) $logoSize 512 210 20
$logo.Bitmap.Save((Join-Path $OutDir 'logo.png'), [System.Drawing.Imaging.ImageFormat]::Png)
$logo.Graphics.Dispose()
$logo.Bitmap.Dispose()

# ---- Speaker lettering and grille ----------------------------------------
# The decal covers the 19.7 mm speaker disc, so 1024 px gives 51.98 px per mm.
$speaker = New-Canvas 1024 1024
$pxPerMm = 1024 / 19.7
function To-Px([double]$Millimetres) { return [single]($Millimetres * $pxPerMm) }

$smallSize = Get-CapSize 'Arial' ([System.Drawing.FontStyle]::Bold) 'SOUND BY' (To-Px 0.7)
$bigStyle = [System.Drawing.FontStyle]::Bold -bor [System.Drawing.FontStyle]::Italic
$bigSize = Get-CapSize 'Arial' $bigStyle 'BOSE' (To-Px 1.4)
Draw-SpacedText $speaker.Graphics 'SOUND BY' 'Arial' ([System.Drawing.FontStyle]::Bold) $smallSize 512 (512 - (To-Px 3.75)) (To-Px 0.1)
Draw-SpacedText $speaker.Graphics 'BOSE' 'Arial' $bigStyle $bigSize 512 (512 - (To-Px 2.05)) (To-Px 0.12)

# Hex packed dots inside a circle, cut flat along the top edge below the lettering.
$dotBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::White)
$spacing = To-Px 0.72
$radius = To-Px 0.19
$centerX = 512.0
$centerY = 512.0 + (To-Px 0.9)
$limit = To-Px 6.2
$clipTop = 512.0 - (To-Px 1.25)
$row = 0
$y = $centerY - $limit
while ($y -le $centerY + $limit) {
  $offset = 0
  if ($row % 2 -eq 1) { $offset = $spacing / 2 }
  $x = $centerX - $limit + $offset
  while ($x -le $centerX + $limit) {
    $dx = $x - $centerX
    $dy = $y - $centerY
    $inside = [Math]::Sqrt($dx * $dx + $dy * $dy) -le $limit
    $belowText = ($y - $radius) -ge $clipTop
    if ($inside -and $belowText) {
      $speaker.Graphics.FillEllipse($dotBrush, [single]($x - $radius), [single]($y - $radius), [single]($radius * 2), [single]($radius * 2))
    }
    $x += $spacing
  }
  $y += $spacing * 0.866
  $row++
}
$dotBrush.Dispose()

$speaker.Bitmap.Save((Join-Path $OutDir 'speaker.png'), [System.Drawing.Imaging.ImageFormat]::Png)
$speaker.Graphics.Dispose()
$speaker.Bitmap.Dispose()

Write-Output "decals written to $OutDir"
