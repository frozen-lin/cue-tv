<#
.SYNOPSIS
Phase 0 可行性验证：检查电视连接、影视仓包名、UI 树、截图和中文输入前提。

.DESCRIPTION
只做只读检查和可选的启动/截图，不安装应用、不切换输入法、不修改系统设置。

.EXAMPLE
pwsh tools/phase0-check.ps1 -TvIp 10.17.245.199

.EXAMPLE
pwsh tools/phase0-check.ps1 -TvIp 10.17.245.199 -Package com.example.tvbox -Launch
#>
param(
    [string]$TvIp = "",
    [int]$Port = 5555,
    [string]$Package = "",
    [switch]$Launch,
    [string]$Output = "docs/phase0-findings.md"
)

$ErrorActionPreference = "Continue"
$report = [System.Collections.Generic.List[string]]::new()

function Write-Line {
    param([string]$Text = "")
    $report.Add($Text)
    Write-Output $Text
}

function Write-Section {
    param([string]$Title)
    Write-Line ""
    Write-Line "## $Title"
}

function Invoke-Adb {
    param([string[]]$AdbArgs)
    $result = & adb @AdbArgs 2>&1 | Out-String
    return $result.TrimEnd()
}

function Show-CommandResult {
    param([string]$Title, [string[]]$AdbArgs)
    Write-Section $Title
    Write-Line ('命令: adb ' + ($AdbArgs -join ' '))
    $out = Invoke-Adb -AdbArgs $AdbArgs
    if ([string]::IsNullOrWhiteSpace($out)) {
        Write-Line "(无输出)"
    } else {
        Write-Line $out
    }
}

function Show-FilteredCommandResult {
    param([string]$Title, [string[]]$AdbArgs, [string]$Pattern)
    Write-Section $Title
    Write-Line ('命令: adb ' + ($AdbArgs -join ' ') + " | 筛选: $Pattern")
    $out = Invoke-Adb -AdbArgs $AdbArgs
    $matches = $out -split "`r?`n" | Select-String -Pattern $Pattern
    if (-not $matches) {
        Write-Line "(无匹配)"
    } else {
        foreach ($match in $matches) {
            Write-Line $match.Line
        }
    }
}

Write-Line "# Phase 0 验证记录"
Write-Line ""
Write-Line ("生成时间: " + (Get-Date -Format "yyyy-MM-dd HH:mm:ss"))
if ($TvIp) {
    Write-Line "目标: $TvIp`:$Port"
} else {
    Write-Line "目标: 当前 adb 设备"
}

$adb = Get-Command adb -ErrorAction SilentlyContinue
if (-not $adb) {
    Write-Line ""
    Write-Line "未找到 adb，请先安装 Android Platform Tools 并加入 PATH。"
    $report -join "`n" | Set-Content -Path $Output -Encoding UTF8
    exit 1
}

Show-CommandResult "adb 版本" @("version")

if ($TvIp) {
    Show-CommandResult "连接电视" @("connect", "$TvIp`:$Port")
}

Start-Sleep -Seconds 1
$state = (Invoke-Adb -AdbArgs @("get-state")).Trim()
Write-Section "设备状态"
Write-Line "adb get-state: $state"
if ($state -ne "device") {
    Write-Line ""
    Write-Line "设备未连接。请确认电视已开启网络 ADB，且与电脑在同一局域网。"
    $report -join "`n" | Set-Content -Path $Output -Encoding UTF8
    exit 1
}

Show-CommandResult "系统版本" @("shell", "getprop", "ro.build.version.sdk")
Show-CommandResult "系统发布版本" @("shell", "getprop", "ro.build.version.release")
Show-CommandResult "屏幕分辨率" @("shell", "wm", "size")
Show-CommandResult "当前输入法" @("shell", "settings", "get", "secure", "default_input_method")
Show-CommandResult "第三方应用" @("shell", "pm", "list", "packages", "-3")

$packages = Invoke-Adb -AdbArgs @("shell", "pm", "list", "packages", "-3")
$candidates = @()
foreach ($line in ($packages -split "`r?`n")) {
    if ($line -match "package:(.+)") {
        $name = $Matches[1].Trim()
        if ($name -match "(?i)tvbox|himov|movie|video|cinema|ysc|yingshi") {
            $candidates += $name
        }
    }
}

Write-Section "影视仓候选包名"
if ($candidates.Count -eq 0) {
    Write-Line "(未自动识别，请用 -Package 指定，或手动检查上面的第三方应用列表)"
} else {
    foreach ($candidate in $candidates) {
        Write-Line $candidate
    }
}

$targetPackage = $Package
if (-not $targetPackage -and $candidates.Count -eq 1) {
    $targetPackage = $candidates[0]
    Write-Line ""
    Write-Line "自动选择唯一候选包名: $targetPackage"
}

if ($targetPackage) {
    Show-FilteredCommandResult "包版本" @("shell", "dumpsys", "package", $targetPackage) "versionName|versionCode"
    Show-CommandResult "启动 Activity" @("shell", "cmd", "package", "resolve-activity", "--brief", $targetPackage)
}

if ($Launch) {
    if (-not $targetPackage) {
        Write-Line ""
        Write-Line "未指定 -Package，跳过启动。"
    } else {
        Write-Section "启动应用"
        $launchOut = Invoke-Adb -AdbArgs @("shell", "monkey", "-p", $targetPackage, "-c", "android.intent.category.LEANBACK_LAUNCHER", "1")
        Write-Line $launchOut
        Start-Sleep -Seconds 3

        Show-CommandResult "UI 树" @("shell", "uiautomator", "dump", "/data/local/tmp/tvagent_ui.xml")
        Show-CommandResult "UI 树内容" @("shell", "cat", "/data/local/tmp/tvagent_ui.xml")

        New-Item -ItemType Directory -Force -Path "docs/phase0-artifacts" | Out-Null
        Show-CommandResult "截图" @("shell", "screencap", "-p", "/data/local/tmp/tvagent_screen.png")
        Show-CommandResult "拉取截图" @("pull", "/data/local/tmp/tvagent_screen.png", "docs/phase0-artifacts/screen.png")
    }
}

Write-Section "后续手动验证"
Write-Line "1. 用遥控器进入影视仓搜索页，确认搜索框可获得焦点。"
Write-Line "2. 在搜索框输入中文，验证无障碍 ACTION_SET_TEXT 或 ADBKeyboard："
Write-Line "   adb shell ime enable com.android.adbkeyboard/.AdbIME"
Write-Line "   adb shell ime set com.android.adbkeyboard/.AdbIME"
Write-Line "   adb shell am broadcast -a ADB_INPUT_B64 --es msg <Base64(UTF-8)>"
Write-Line "   完成后用 adb shell ime set <原输入法> 恢复。"
Write-Line "3. 手动完成一次搜索并起播，记录按键序列、失败弹窗和耗时。"
Write-Line "4. 检查播放时 uiautomator dump 是否为空、截图是否黑屏。"
Write-Line "5. 安装并激活 Shizuku 后，验证授权弹窗能否用遥控器操作。"

$report -join "`n" | Set-Content -Path $Output -Encoding UTF8
Write-Output ""
Write-Output "报告已写入 $Output"
