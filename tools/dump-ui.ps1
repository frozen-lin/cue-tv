<#
.SYNOPSIS
抓取电视当前界面的 UI 树，输出有效节点表格；可选保存截图。

.EXAMPLE
pwsh tools/dump-ui.ps1 -TvIp 10.17.245.199 -ScreenshotOutput docs/phase0-artifacts/ui.png
#>
param(
    [string]$TvIp = "",
    [int]$Port = 5555,
    [string]$Output = "docs/phase0-artifacts/ui.xml",
    [string]$ScreenshotOutput = "",
    [int]$Limit = 120
)

$ErrorActionPreference = "Continue"

if ($TvIp) {
    & adb connect "$TvIp`:$Port" | Out-Null
}

$dump = & adb shell uiautomator dump /data/local/tmp/tvagent_ui.xml 2>&1 | Out-String
if ($dump -notmatch "dumped to") {
    Write-Output "UI dump 失败: $dump"
    exit 1
}

$parent = Split-Path -Parent $Output
if ($parent) {
    New-Item -ItemType Directory -Force -Path $parent | Out-Null
}
& adb pull /data/local/tmp/tvagent_ui.xml $Output | Out-Null

[xml]$doc = Get-Content $Output -Encoding UTF8
$nodes = $doc.SelectNodes('//node')
Write-Output "节点总数: $($nodes.Count)"

$effective = $nodes | Where-Object {
    ($_.text -and $_.text.Trim()) -or
    ($_.'content-desc' -and $_.'content-desc'.Trim()) -or
    $_.clickable -eq 'true' -or
    $_.focused -eq 'true'
}
Write-Output "有效节点: $($effective.Count)"

$effective | Select-Object -First $Limit | ForEach-Object {
    [PSCustomObject]@{
        text      = $_.text
        desc      = $_.'content-desc'
        cls       = ($_.class -replace '.*\.', '')
        id        = $_.'resource-id'
        clickable = $_.clickable
        focused   = $_.focused
        bounds    = $_.bounds
    }
} | Format-Table -AutoSize | Out-String -Width 400 | Write-Output

if ($ScreenshotOutput) {
    $screenshotParent = Split-Path -Parent $ScreenshotOutput
    if ($screenshotParent) {
        New-Item -ItemType Directory -Force -Path $screenshotParent | Out-Null
    }
    & adb shell screencap -p /data/local/tmp/tvagent_ui.png | Out-Null
    & adb pull /data/local/tmp/tvagent_ui.png $ScreenshotOutput | Out-Null
    Write-Output "截图: $ScreenshotOutput"
}
