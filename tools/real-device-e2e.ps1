#Requires -Version 7.0
<#
.SYNOPSIS
    电视恢复后手动运行的真机 E2E 脚本。

.DESCRIPTION
    通过手机网页同款的配对与 WebSocket 协议连续发送任务，记录耗时和结果，
    输出 Markdown 与 JSON 报告。脚本不会执行 adb、安装、shell 或任何破坏性操作。
    危险操作确认一律发送拒绝，绝不自动批准。

.PARAMETER TvIp
    电视局域网 IPv4 地址，例如 192.168.1.20。

.PARAMETER Port
    TV App 的 HTTP/WebSocket 端口，默认 8080。

.PARAMETER PairingToken
    二维码中的一次性配对令牌。与 SessionCookie 二选一。

.PARAMETER SessionCookie
    已配对会话的 tv_session Cookie 值。与 PairingToken 二选一。

.PARAMETER TaskText
    要连续发送的任务文本，默认“打开影视仓搜索庆余年并播放”。

.PARAMETER Runs
    连续运行次数，1..100，默认 20。

.PARAMETER RunTimeoutSeconds
    单次任务等待 task_done/error 的秒数，5..600，默认 90。

.PARAMETER OutputPath
    Markdown 报告路径。同目录会额外写出同名 .json 报告。

.PARAMETER DryRun
    只校验参数并打印计划，不连接电视。
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$TvIp,

    [ValidateRange(1, 65535)]
    [int]$Port = 8080,

    [string]$PairingToken,

    [string]$SessionCookie,

    [ValidateLength(1, 1000)]
    [string]$TaskText = '打开影视仓搜索庆余年并播放',

    [ValidateRange(1, 100)]
    [int]$Runs = 20,

    [ValidateRange(5, 600)]
    [int]$RunTimeoutSeconds = 90,

    [string]$OutputPath = '.\real-device-e2e-report.md',

    [switch]$DryRun
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Test-PrivateIpv4 {
    param([string]$Ip)
    $parsed = $null
    if (-not [System.Net.IPAddress]::TryParse($Ip, [ref]$parsed)) {
        return $false
    }
    if ($parsed.AddressFamily -ne [System.Net.Sockets.AddressFamily]::InterNetwork) {
        return $false
    }
    $bytes = $parsed.GetAddressBytes()
    return ($bytes[0] -eq 10) -or
        ($bytes[0] -eq 172 -and $bytes[1] -ge 16 -and $bytes[1] -le 31) -or
        ($bytes[0] -eq 192 -and $bytes[1] -eq 168) -or
        ($bytes[0] -eq 127)
}

function Protect-Text {
    param([string]$Text)
    if ([string]::IsNullOrEmpty($Text)) {
        return ''
    }
    $safe = $Text
    if (-not [string]::IsNullOrEmpty($PairingToken)) {
        $safe = $safe.Replace($PairingToken, '[已隐藏]')
    }
    if (-not [string]::IsNullOrEmpty($SessionCookie)) {
        $safe = $safe.Replace($SessionCookie, '[已隐藏]')
    }
    $patterns = @(
        'https?://\S+',
        '(?i)(token|api[_-]?key|authorization|bearer|cookie)\s*[:=]\s*\S+',
        '(?i)m3u8[^\s]*',
        '(?i)tvPlayUrl[^\s]*',
        '(?i)magnet:\S+'
    )
    foreach ($pattern in $patterns) {
        $safe = [regex]::Replace($safe, $pattern, '[已隐藏]')
    }
    return $safe
}

function Assert-Parameters {
    if (-not (Test-PrivateIpv4 $TvIp)) {
        throw "TvIp 必须是私有网段 IPv4 地址，实际：$TvIp"
    }
    if ([string]::IsNullOrWhiteSpace($TaskText)) {
        throw 'TaskText 不能为空'
    }
    if ([string]::IsNullOrWhiteSpace($OutputPath)) {
        throw 'OutputPath 不能为空'
    }
    if ([string]::IsNullOrWhiteSpace($PairingToken) -and [string]::IsNullOrWhiteSpace($SessionCookie)) {
        throw '必须提供 PairingToken 或 SessionCookie 之一'
    }
    if (-not [string]::IsNullOrWhiteSpace($PairingToken) -and
        -not [string]::IsNullOrWhiteSpace($SessionCookie)) {
        throw 'PairingToken 与 SessionCookie 只能提供一个'
    }
}

function Show-Plan {
    $authMode = if (-not [string]::IsNullOrWhiteSpace($SessionCookie)) {
        '会话 Cookie（已提供，内容隐藏）'
    } else {
        '一次性配对令牌（已提供，内容隐藏）'
    }
    $jsonPath = [System.IO.Path]::ChangeExtension($OutputPath, '.json')
    Write-Host '真机 E2E DryRun：只校验参数，不连接电视'
    Write-Host "  目标地址：http://$($TvIp):$Port"
    Write-Host "  认证方式：$authMode"
    Write-Host "  任务文本：$TaskText"
    Write-Host "  运行次数：$Runs"
    Write-Host "  单次超时：$RunTimeoutSeconds 秒"
    Write-Host "  Markdown：$OutputPath"
    Write-Host "  JSON：$jsonPath"
    Write-Host '  危险操作确认策略：默认拒绝'
    Write-Host '  设备操作：无（仅配对 HTTP GET 与 WebSocket 文本消息）'
}

function Get-SessionCookieFromPairing {
    param(
        [string]$BaseUrl,
        [string]$Token
    )
    $handler = [System.Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect = $false
    $handler.UseCookies = $false
    $client = [System.Net.Http.HttpClient]::new($handler)
    try {
        $url = "$BaseUrl/?pair=$([uri]::EscapeDataString($Token))"
        $response = $client.GetAsync($url).GetAwaiter().GetResult()
        if ([int]$response.StatusCode -ne 302) {
            throw "配对失败：HTTP $([int]$response.StatusCode)"
        }
        $cookieValues = $null
        if (-not $response.Headers.TryGetValues('Set-Cookie', [ref]$cookieValues)) {
            throw '配对响应缺少 Set-Cookie'
        }
        $setCookie = $cookieValues | Select-Object -First 1
        if ([string]::IsNullOrWhiteSpace($setCookie)) {
            throw '配对响应缺少 Set-Cookie'
        }
        $match = [regex]::Match($setCookie, 'tv_session=([^;]+)')
        if (-not $match.Success) {
            throw '配对响应缺少 tv_session Cookie'
        }
        return $match.Groups[1].Value
    }
    finally {
        $client.Dispose()
        $handler.Dispose()
    }
}

function Connect-AgentSocket {
    param(
        [string]$WsUrl,
        [string]$Origin,
        [string]$Cookie,
        [string]$CookieHost
    )
    $socket = [System.Net.WebSockets.ClientWebSocket]::new()
    $socket.Options.SetRequestHeader('Origin', $Origin)
    $container = [System.Net.CookieContainer]::new()
    $container.Add([System.Net.Cookie]::new('tv_session', $Cookie, '/', $CookieHost))
    $socket.Options.Cookies = $container
    $socket.ConnectAsync([uri]$WsUrl, [System.Threading.CancellationToken]::None).GetAwaiter().GetResult() | Out-Null
    return $socket
}

function Send-Json {
    param(
        [System.Net.WebSockets.ClientWebSocket]$Socket,
        [hashtable]$Message
    )
    $json = $Message | ConvertTo-Json -Compress -Depth 10
    $bytes = [System.Text.Encoding]::UTF8.GetBytes($json)
    $segment = [System.ArraySegment[byte]]::new($bytes)
    $Socket.SendAsync(
        $segment,
        [System.Net.WebSockets.WebSocketMessageType]::Text,
        $true,
        [System.Threading.CancellationToken]::None
    ).GetAwaiter().GetResult() | Out-Null
}

function Receive-Json {
    param(
        [System.Net.WebSockets.ClientWebSocket]$Socket,
        [int]$TimeoutSeconds
    )
    if ($TimeoutSeconds -lt 1) {
        $TimeoutSeconds = 1
    }
    $cts = [System.Threading.CancellationTokenSource]::new()
    $cts.CancelAfter([TimeSpan]::FromSeconds($TimeoutSeconds))
    $stream = [System.IO.MemoryStream]::new()
    $buffer = [byte[]]::new(65536)
    try {
        do {
            $segment = [System.ArraySegment[byte]]::new($buffer)
            $result = $Socket.ReceiveAsync($segment, $cts.Token).GetAwaiter().GetResult()
            if ($result.MessageType -eq [System.Net.WebSockets.WebSocketMessageType]::Close) {
                return $null
            }
            $stream.Write($buffer, 0, $result.Count)
        } while (-not $result.EndOfMessage)
        $text = [System.Text.Encoding]::UTF8.GetString($stream.ToArray())
        return $text | ConvertFrom-Json
    }
    catch [System.OperationCanceledException] {
        return $null
    }
    finally {
        $stream.Dispose()
        $cts.Dispose()
    }
}

function Invoke-RunOnce {
    param(
        [System.Net.WebSockets.ClientWebSocket]$Socket,
        [int]$Index
    )
    $watch = [System.Diagnostics.Stopwatch]::StartNew()
    Send-Json $Socket @{ type = 'text'; text = $TaskText }
    $steps = 0
    $path = $null
    $outcome = 'TIMEOUT'
    $detail = '等待 task_done/error 超时'
    $deadline = [DateTime]::UtcNow.AddSeconds($RunTimeoutSeconds)

    :messageLoop while ([DateTime]::UtcNow -lt $deadline) {
        $remaining = [int][Math]::Ceiling(($deadline - [DateTime]::UtcNow).TotalSeconds)
        $message = Receive-Json $Socket $remaining
        if ($null -eq $message) {
            break
        }
        switch ($message.type) {
            'agent_step' {
                $steps += 1
                if ($null -ne $message.path -and -not [string]::IsNullOrWhiteSpace($message.path)) {
                    $path = [string]$message.path
                }
            }
            'confirm_request' {
                # 绝不自动批准危险操作；拒绝后记录原因。
                Send-Json $Socket @{ type = 'confirm'; id = [string]$message.id; approved = $false }
                $detail = Protect-Text ("已拒绝危险操作：" + [string]$message.action)
            }
            'task_done' {
                $outcome = 'SUCCESS'
                $detail = Protect-Text ([string]$message.summary)
                break messageLoop
            }
            'error' {
                $outcome = 'ERROR'
                $detail = Protect-Text ([string]$message.message)
                break messageLoop
            }
            'state' {
                if ([string]$message.state -eq 'cancelled') {
                    $outcome = 'CANCELLED'
                    $detail = Protect-Text ([string]$message.detail)
                    break messageLoop
                }
            }
        }
    }

    if ($outcome -eq 'TIMEOUT') {
        try {
            Send-Json $Socket @{ type = 'cancel' }
        }
        catch {
            # 连接已断开时忽略；超时本身已记录。
        }
    }
    $watch.Stop()

    return [pscustomobject]@{
        index      = $Index
        outcome    = $outcome
        steps      = $steps
        durationMs = [int]$watch.ElapsedMilliseconds
        path       = $path
        detail     = $detail
    }
}

function Write-Reports {
    param([object[]]$Records)
    $successCount = @($Records | Where-Object { $_.outcome -eq 'SUCCESS' }).Count
    $rate = if ($Records.Count -gt 0) {
        [math]::Round(100.0 * $successCount / $Records.Count, 1)
    } else {
        0
    }
    $generatedAt = Get-Date -Format 'yyyy-MM-dd HH:mm:ss'
    $parent = Split-Path -Parent $OutputPath
    if (-not [string]::IsNullOrWhiteSpace($parent) -and -not (Test-Path -LiteralPath $parent)) {
        New-Item -ItemType Directory -Path $parent -Force | Out-Null
    }

    $lines = [System.Collections.Generic.List[string]]::new()
    $lines.Add('# 真机 E2E 报告')
    $lines.Add('')
    $lines.Add("- 目标：http://$($TvIp):$Port")
    $lines.Add("- 任务文本：$TaskText")
    $lines.Add("- 运行次数：$($Records.Count)")
    $lines.Add("- 成功次数：$successCount")
    $lines.Add("- 成功率：$rate%")
    $lines.Add("- 生成时间：$generatedAt")
    $lines.Add('- 危险操作确认策略：默认拒绝')
    $lines.Add('')
    $lines.Add('| # | 结果 | 步骤 | 耗时(ms) | 路径 | 摘要/失败原因 |')
    $lines.Add('| --- | --- | --- | --- | --- | --- |')
    foreach ($record in $Records) {
        $detail = ([string]$record.detail).Replace('|', '\|')
        $lines.Add(
            "| $($record.index) | $($record.outcome) | $($record.steps) | " +
            "$($record.durationMs) | $($record.path) | $detail |"
        )
    }
    $lines.Add('')
    $lines.Add('## 说明')
    $lines.Add('')
    $lines.Add('- 本报告由 tools/real-device-e2e.ps1 生成。')
    $lines.Add('- 脚本只执行配对 HTTP GET、WebSocket 文本消息和任务取消，不执行 adb 或安装操作。')
    $lines.Add('- 摘要和失败原因已脱敏；报告不包含配对令牌、会话 Cookie、播放地址或 m3u8。')

    Set-Content -LiteralPath $OutputPath -Value $lines -Encoding utf8
    $jsonPath = [System.IO.Path]::ChangeExtension($OutputPath, '.json')
    $Records | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $jsonPath -Encoding utf8
    Write-Host "Markdown 报告：$OutputPath"
    Write-Host "JSON 报告：$jsonPath"
}

Assert-Parameters

if ($DryRun) {
    Show-Plan
    exit 0
}

$baseUrl = "http://$($TvIp):$Port"
$wsUrl = "ws://$($TvIp):$Port/ws"
$cookie = $SessionCookie
if ([string]::IsNullOrWhiteSpace($cookie)) {
    $cookie = Get-SessionCookieFromPairing -BaseUrl $baseUrl -Token $PairingToken
}

$socket = $null
try {
    $socket = Connect-AgentSocket -WsUrl $wsUrl -Origin $baseUrl -Cookie $cookie -CookieHost $TvIp
    $connected = $false
    $authDeadline = [DateTime]::UtcNow.AddSeconds(10)
    while ([DateTime]::UtcNow -lt $authDeadline) {
        $remaining = [int][Math]::Ceiling(($authDeadline - [DateTime]::UtcNow).TotalSeconds)
        $message = Receive-Json $socket $remaining
        if ($null -eq $message) {
            break
        }
        if ([string]$message.type -eq 'state' -and [string]$message.state -eq 'connected') {
            $connected = $true
            break
        }
        if ([string]$message.type -eq 'error') {
            throw "WebSocket 认证失败：$(Protect-Text ([string]$message.message))"
        }
    }
    if (-not $connected) {
        throw 'WebSocket 认证超时'
    }

    $records = [System.Collections.Generic.List[object]]::new()
    for ($index = 1; $index -le $Runs; $index++) {
        $record = Invoke-RunOnce -Socket $socket -Index $index
        $records.Add($record)
        Write-Host ("第 {0}/{1} 次：{2}，{3}ms，{4} 步" -f `
            $index, $Runs, $record.outcome, $record.durationMs, $record.steps)
    }
    Write-Reports -Records $records.ToArray()
}
finally {
    if ($null -ne $socket) {
        try {
            $socket.CloseAsync(
                [System.Net.WebSockets.WebSocketCloseStatus]::NormalClosure,
                'e2e finished',
                [System.Threading.CancellationToken]::None
            ).GetAwaiter().GetResult() | Out-Null
        }
        catch {
            # 连接可能已被服务端关闭；忽略清理错误。
        }
        $socket.Dispose()
    }
}
