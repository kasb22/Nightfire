Add-Type -AssemblyName System.Drawing

$root = Split-Path -Parent $PSScriptRoot
$res = Join-Path $root 'app\src\main\res'
$iconDir = $PSScriptRoot

# Nightfire palette: dark night base + ember orange / amber / wine red
function Draw-NightfireIcon {
    param([System.Drawing.Graphics]$g, [float]$scale)

    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
    $g.ScaleTransform($scale, $scale)

    # 1. Dark night radial background (full square base + warm glow)
    $g.Clear([System.Drawing.Color]::FromArgb(255, 7, 6, 10))
    $radialPath = New-Object System.Drawing.Drawing2D.GraphicsPath
    $radialPath.AddEllipse(0, 0, 512, 512)
    $bgBrush = New-Object System.Drawing.Drawing2D.PathGradientBrush($radialPath)
    $bgBrush.CenterPoint = New-Object System.Drawing.PointF(256, 184)
    $bgBrush.CenterColor = [System.Drawing.Color]::FromArgb(255, 59, 17, 24)
    $bgBrush.SurroundColors = @([System.Drawing.Color]::FromArgb(255, 7, 6, 10))
    $g.FillRectangle($bgBrush, 0, 0, 512, 512)

    # 2. Subtle tech grid
    $gridPen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(14, 255, 140, 90), 1)
    foreach ($v in @(128,256,384)) {
        $g.DrawLine($gridPen, $v, 0, $v, 512)
        $g.DrawLine($gridPen, 0, $v, 512, $v)
    }
    $gridPen.Dispose()

    # 3. Dotted outer ring
    $dotPen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(30, 158, 59, 72), 1.5)
    $dotPen.DashStyle = [System.Drawing.Drawing2D.DashStyle]::Custom
    $dotPen.DashPattern = @(3, 11)
    $g.DrawEllipse($dotPen, 30, 30, 452, 452)
    $dotPen.Dispose()

    # 4. Soft ember halo
    $haloPath = New-Object System.Drawing.Drawing2D.GraphicsPath
    $haloPath.AddEllipse(66, 66, 380, 380)
    $haloBrush = New-Object System.Drawing.Drawing2D.PathGradientBrush($haloPath)
    $haloBrush.CenterColor = [System.Drawing.Color]::FromArgb(72, 255, 106, 61)
    $haloBrush.SurroundColors = @([System.Drawing.Color]::FromArgb(0, 255, 106, 61))
    $g.FillEllipse($haloBrush, 66, 66, 380, 380)
    $haloBrush.Dispose()

    # 5. Segmented signal ring with glow layers
    $arcs = @(@(-60,45), @(15,45), @(120,45), @(195,45))
    $glowWide = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(28, 255, 106, 61), 26)
    $glowMid  = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(60, 255, 106, 61), 17)
    $glowWide.StartCap = [System.Drawing.Drawing2D.LineCap]::Round; $glowWide.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $glowMid.StartCap = [System.Drawing.Drawing2D.LineCap]::Round; $glowMid.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    foreach ($a in $arcs) {
        $g.DrawArc($glowWide, 84, 84, 344, 344, [float]$a[0], [float]$a[1])
        $g.DrawArc($glowMid,  84, 84, 344, 344, [float]$a[0], [float]$a[1])
    }
    $gradArc = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        (New-Object System.Drawing.PointF(84,84)),
        (New-Object System.Drawing.PointF(428,428)),
        [System.Drawing.Color]::FromArgb(255, 255, 176, 32),
        [System.Drawing.Color]::FromArgb(255, 158, 59, 72))
    $solidArc = New-Object System.Drawing.Pen($gradArc, 11)
    $solidArc.StartCap = [System.Drawing.Drawing2D.LineCap]::Round; $solidArc.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    foreach ($a in $arcs) {
        $g.DrawArc($solidArc, 84, 84, 344, 344, [float]$a[0], [float]$a[1])
    }
    $solidArc.Dispose(); $glowWide.Dispose(); $glowMid.Dispose()

    # 6. Rounded play triangle (flame core)
    $tri = New-Object System.Drawing.Drawing2D.GraphicsPath
    $tri.AddBezier(206, 170, 195.33, 163.33, 190, 166, 190, 178)
    $tri.AddLine(190, 178, 190, 334)
    $tri.AddBezier(190, 334, 190, 346, 195.33, 348.67, 206, 342)
    $tri.AddLine(206, 342, 344, 268)
    $tri.AddBezier(344, 268, 356, 264, 356, 248, 344, 244)
    $tri.AddLine(344, 244, 206, 170)
    $tri.CloseFigure()

    $triGlow = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(48, 255, 106, 61))
    $g.FillPath($triGlow, $tri)
    $triGrad = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        (New-Object System.Drawing.PointF(190,170)),
        (New-Object System.Drawing.PointF(362,342)),
        [System.Drawing.Color]::FromArgb(255, 255, 210, 122),
        [System.Drawing.Color]::FromArgb(255, 200, 50, 75))
    $blend = New-Object System.Drawing.Drawing2D.ColorBlend
    $blend.Colors = [System.Drawing.Color[]]@(
        [System.Drawing.Color]::FromArgb(255, 255, 210, 122),
        [System.Drawing.Color]::FromArgb(255, 255, 122, 61),
        [System.Drawing.Color]::FromArgb(255, 200, 50, 75)
    )
    $blend.Positions = [float[]]@(0.0, 0.45, 1.0)
    $triGrad.InterpolationColors = $blend
    $g.FillPath($triGrad, $tri)
    $triGrad.Dispose(); $triGlow.Dispose()

    # 7. Pulse heartbeat negative-space cut
    $cutPen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(255, 10, 7, 12), 11)
    $cutPen.LineJoin = [System.Drawing.Drawing2D.LineJoin]::Round
    $cutPen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round; $cutPen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $g.DrawLines($cutPen, @(
        (New-Object System.Drawing.PointF(158,256)),
        (New-Object System.Drawing.PointF(204,256)),
        (New-Object System.Drawing.PointF(224,226)),
        (New-Object System.Drawing.PointF(246,288)),
        (New-Object System.Drawing.PointF(266,256)),
        (New-Object System.Drawing.PointF(300,256))
    ))
    $hiPen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(220, 255, 231, 204), 3.5)
    $hiPen.LineJoin = [System.Drawing.Drawing2D.LineJoin]::Round
    $hiPen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round; $hiPen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $g.DrawLines($hiPen, @(
        (New-Object System.Drawing.PointF(216,256)),
        (New-Object System.Drawing.PointF(244,256)),
        (New-Object System.Drawing.PointF(258,232)),
        (New-Object System.Drawing.PointF(274,278)),
        (New-Object System.Drawing.PointF(288,256)),
        (New-Object System.Drawing.PointF(312,256))
    ))
    $cutPen.Dispose(); $hiPen.Dispose(); $tri.Dispose(); $bgBrush.Dispose(); $radialPath.Dispose()
}

function Save-NightfirePng {
    param([string]$OutPath, [int]$Size)
    $bmp = New-Object System.Drawing.Bitmap($Size, $Size)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    Draw-NightfireIcon -g $g -scale ([float]$Size / 512.0)
    $bmp.Save($OutPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
    Write-Output "Wrote $OutPath ($Size x $Size)"
}

Save-NightfirePng -OutPath (Join-Path $iconDir 'nightfire-icon-512.png') -Size 512
$targets = @(
    @{ dir='mipmap-mdpi';    size=48 },
    @{ dir='mipmap-hdpi';    size=72 },
    @{ dir='mipmap-xhdpi';   size=96 },
    @{ dir='mipmap-xxhdpi';  size=144 },
    @{ dir='mipmap-xxxhdpi'; size=192 }
)
foreach ($t in $targets) {
    Save-NightfirePng -OutPath (Join-Path (Join-Path $res $t.dir) 'ic_launcher.png') -Size $t.size
}
