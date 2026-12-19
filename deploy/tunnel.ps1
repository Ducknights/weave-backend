<#
.SYNOPSIS
    本地开发用的 SSH 隧道：把服务器上的中间件端口转发到本地 127.0.0.1。

.DESCRIPTION
    业务服务在本地跑，中间件在服务器上。这个脚本把服务器的
    Redis / RabbitMQ / MinIO（可选 Nacos）端口转到本地回环，
    于是本地 application-dev.yml 里 127.0.0.1:xxxx 的配置基本不用改。

    服务器侧端口全部只绑 127.0.0.1，不暴露公网 —— 链路靠 SSH 加密。

    本地端口已被占用的项会自动跳过（例如本机自己已经起了一份 Nacos），
    并明确提示，不会静默失败。

.EXAMPLE
    .\tunnel.ps1 start              # 后台起隧道（已占用的端口自动跳过）
    .\tunnel.ps1 status             # 逐项探活
    .\tunnel.ps1 stop               # 关掉
    .\tunnel.ps1 start -Strict      # 端口冲突就直接报错退出

.NOTES
    ⚠️ 本文件必须保存为 UTF-8 **带 BOM**。
    Windows 自带的 powershell.exe (5.1) 只有在有 BOM 时才按 UTF-8 解析；
    丢了 BOM 会把中文按 GBK 读成乱码，进而破坏引号和括号，导致整份脚本语法报错。
    pwsh 7 默认按 UTF-8 读，所以用 pwsh 测试时发现不了这个问题。

    不常驻：脚本只是把 ssh 放后台，关窗口/关机就断，需要时再 start。
#>
[CmdletBinding()]
param(
    [ValidateSet('quick', 'menu', 'start', 'stop', 'status', 'restart', 'watch')]
    [string]$Action = 'menu',

    [string]$SshKey = "$env:USERPROFILE\.ssh\weave.pem",

    [string]$Target = 'ubuntu@1.117.228.103',

    # 端口被占用时报错退出，而不是跳过
    [switch]$Strict
)

$ErrorActionPreference = 'Stop'

$runDir  = Join-Path $PSScriptRoot '.run'
$pidFile = Join-Path $runDir 'tunnel.pid'
$errLog  = Join-Path $runDir 'tunnel.err.log'
$outLog  = Join-Path $runDir 'tunnel.out.log'

# 本地端口 = 服务器 127.0.0.1 上的同名端口
# 注意：9848 是 Nacos 2.x 的 gRPC 端口，漏了会卡在 "Client not connected"
# 键必须写成字符串，PowerShell 的哈希表字面量会把纯数字键变成 Int32，导致取不到值
$forwards = [ordered]@{
    '6379'  = 'Redis'
    '8848'  = 'Nacos HTTP'
    '9848'  = 'Nacos gRPC'
    '5672'  = 'RabbitMQ AMQP'
    '15672' = 'RabbitMQ 管理台'
    '9000'  = 'MinIO S3'
    '9001'  = 'MinIO 控制台'
}

function Test-TcpPort {
    param([int]$Port, [int]$TimeoutMs = 400)
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $task = $client.ConnectAsync('127.0.0.1', $Port)
        return ($task.Wait($TimeoutMs) -and $client.Connected)
    } catch {
        return $false
    } finally {
        $client.Dispose()
    }
}

# 真正探一次业务协议，区分"本地端口在监听"和"远端服务真的活着"
function Test-Service {
    param([string]$Port)

    switch ($Port) {
        '6379' {
            # Redis 无所谓有没有设密码：+PONG 说明活着，-NOAUTH 也说明活着
            try {
                $c = New-Object System.Net.Sockets.TcpClient('127.0.0.1', 6379)
                $s = $c.GetStream()
                $payload = [Text.Encoding]::ASCII.GetBytes("PING`r`n")
                $s.Write($payload, 0, $payload.Length)
                $s.Flush()
                Start-Sleep -Milliseconds 200
                $buf = New-Object byte[] 64
                $n = $s.Read($buf, 0, 64)
                $c.Dispose()
                $text = [Text.Encoding]::ASCII.GetString($buf, 0, $n)
                return ($text -match 'PONG|NOAUTH|LOADING')
            } catch { return $false }
        }
        '8848' { return (Test-Http 'http://127.0.0.1:8848/nacos/v1/console/health/readiness') }
        '9000' { return (Test-Http 'http://127.0.0.1:9000/minio/health/live') }
        '15672' { return (Test-Http 'http://127.0.0.1:15672/') }
        '9001' { return (Test-Http 'http://127.0.0.1:9001/') }
        '5672' {
            # AMQP 0-9-1 是客户端先发协议头 "AMQP\0\0\9\1"，服务端才回 Connection.Start。
            # 只测 TCP 连通会假阳性（ssh 的本地端口天然在监听），
            # 而干等服务器先说话又会假阴性 —— 必须先发头再读。
            try {
                $c = New-Object System.Net.Sockets.TcpClient('127.0.0.1', 5672)
                $s = $c.GetStream()
                $s.ReadTimeout = 3000
                $header = [byte[]](0x41, 0x4D, 0x51, 0x50, 0x00, 0x00, 0x09, 0x01)  # AMQP\0\0\9\1
                $s.Write($header, 0, $header.Length)
                $s.Flush()
                $buf = New-Object byte[] 32
                $n = $s.Read($buf, 0, 32)
                $c.Dispose()
                # 收到任意响应帧（帧类型 1=Method）即认为存活
                return ($n -gt 0)
            } catch { return $false }
        }
        default { return (Test-TcpPort -Port ([int]$Port)) }
    }
}

function Test-Http {
    param([string]$Url)
    try {
        $r = Invoke-WebRequest -Uri $Url -TimeoutSec 3 -UseBasicParsing -ErrorAction Stop
        return ($r.StatusCode -ge 200 -and $r.StatusCode -lt 500)
    } catch {
        # 401/403 也说明服务活着
        if ($_.Exception.Response) {
            $code = [int]$_.Exception.Response.StatusCode
            return ($code -ge 200 -and $code -lt 500)
        }
        return $false
    }
}

function Get-RunningPid {
    if (-not (Test-Path $pidFile)) { return $null }
    $raw = (Get-Content $pidFile -Raw).Trim()
    if (-not $raw) { return $null }
    $proc = Get-Process -Id ([int]$raw) -ErrorAction SilentlyContinue
    if ($proc -and $proc.ProcessName -like 'ssh*') { return $proc.Id }
    return $null
}

function Stop-Tunnel {
    $existing = Get-RunningPid
    if ($existing) {
        Stop-Process -Id $existing -Force
        Write-Host "[stop] 已关闭隧道 (pid $existing)" -ForegroundColor Yellow
    } else {
        Write-Host "[stop] 没有正在运行的隧道" -ForegroundColor DarkGray
    }
    Remove-Item $pidFile -ErrorAction SilentlyContinue
}

function Start-Tunnel {
    if (-not (Test-Path $SshKey)) {
        throw "找不到私钥: $SshKey（用 -SshKey 指定其他路径）"
    }

    $existing = Get-RunningPid
    if ($existing) {
        Write-Host "[start] 隧道已在运行 (pid $existing)，先 stop 或直接 restart" -ForegroundColor Yellow
        return
    }

    # 端口占用：默认跳过（本机可能已经有 Nacos 在跑），-Strict 则直接失败
    $skipped = @()
    $active  = @()
    foreach ($port in $forwards.Keys) {
        if (Test-TcpPort -Port ([int]$port)) {
            $skipped += $port
        } else {
            $active += $port
        }
    }

    if ($skipped.Count -gt 0) {
        if ($Strict) {
            Write-Host "[start] 本地端口已被占用（-Strict 模式，中止）：" -ForegroundColor Red
            $skipped | ForEach-Object { Write-Host "        $_ ($($forwards[$_]))" -ForegroundColor Red }
            return
        }
        Write-Host "[start] 以下端口本地已被占用，跳过转发（视为本机已有该服务）：" -ForegroundColor Yellow
        $skipped | ForEach-Object { Write-Host "        $_ ($($forwards[$_]))" -ForegroundColor Yellow }
        Write-Host ""
    }

    if ($active.Count -eq 0) {
        Write-Host "[start] 所有端口都被占用，无需建立隧道。" -ForegroundColor Yellow
        return
    }

    if (-not (Test-Path $runDir)) { New-Item -ItemType Directory -Path $runDir -Force | Out-Null }

    $sshArgs = @(
        '-i', $SshKey
        '-N'                                   # 只做转发，不执行远程命令
        '-o', 'ExitOnForwardFailure=yes'       # 本地绑定失败就退出，不假装成功
        '-o', 'ServerAliveInterval=15'
        '-o', 'ServerAliveCountMax=3'
        '-o', 'StrictHostKeyChecking=accept-new'
        '-o', 'BatchMode=yes'                  # 不弹密码/口令提示
    )
    foreach ($port in $active) {
        $sshArgs += @('-L', "${port}:127.0.0.1:${port}")
    }
    $sshArgs += $Target

    Write-Host "[start] 建立隧道 -> $Target（转发 $($active.Count) 个端口）" -ForegroundColor Cyan
    # 必须把 stdin 也重定向到空文件：否则 ssh 子进程会继承父进程的 stdin，
    # 调用方（cmd / 终端 / 计划任务）会一直等不到 EOF，表现为"命令卡住不返回"。
    $nulLog = Join-Path $runDir 'tunnel.stdin'
    if (-not (Test-Path $nulLog)) { New-Item -ItemType File -Path $nulLog -Force | Out-Null }

    $proc = Start-Process -FilePath 'ssh.exe' -ArgumentList $sshArgs `
        -WindowStyle Hidden -PassThru `
        -RedirectStandardInput $nulLog `
        -RedirectStandardError $errLog -RedirectStandardOutput $outLog

    Start-Sleep -Seconds 3

    if ($proc.HasExited) {
        Write-Host "[start] ssh 已退出（exit $($proc.ExitCode)），错误输出：" -ForegroundColor Red
        if (Test-Path $errLog) { Get-Content $errLog | ForEach-Object { Write-Host "        $_" -ForegroundColor Red } }
        return
    }

    $proc.Id | Set-Content $pidFile -Encoding ascii
    Write-Host "[start] 隧道已启动 (pid $($proc.Id))" -ForegroundColor Green
    Write-Host ""
    Show-Status
    Write-Host ""
    Write-Host "本地 application-dev.yml 里的 127.0.0.1:6379 / 5672 / 9000 现在指向服务器。" -ForegroundColor DarkGray
    if ($skipped -contains '8848') {
        Write-Host "8848/9848 用的是你本机自己的 Nacos（已在运行），没有走隧道。" -ForegroundColor DarkGray
    }
}

function Show-Status {
    $existing = Get-RunningPid
    if ($existing) {
        Write-Host "[status] 隧道运行中 (pid $existing)" -ForegroundColor Green
    } else {
        Write-Host "[status] 隧道进程未运行" -ForegroundColor Yellow
    }
    Write-Host ""
    Write-Host ("        {0,-6} {1,-22} {2,-18} {3}" -f '端口', '服务', '本地端口', '远端探活') -ForegroundColor DarkGray
    foreach ($port in $forwards.Keys) {
        $bound = Test-TcpPort -Port ([int]$port)
        if (-not $bound) {
            Write-Host ("        {0,-6} {1,-20} {2,-18} {3}" -f $port, $forwards[$port], 'DOWN', '-') -ForegroundColor DarkGray
            continue
        }
        $alive = Test-Service -Port $port
        if ($alive) {
            Write-Host ("        {0,-6} {1,-20} {2,-18} {3}" -f $port, $forwards[$port], 'OK', 'OK') -ForegroundColor Green
        } else {
            Write-Host ("        {0,-6} {1,-20} {2,-18} {3}" -f $port, $forwards[$port], 'OK', '无响应') -ForegroundColor Red
        }
    }
    Write-Host ""
    Write-Host "说明：'本地端口 OK' 只代表端口在监听；'远端探活 无响应' 说明服务器上那个服务没起来。" -ForegroundColor DarkGray
}

function Watch-Tunnel {
    Write-Host "[watch] 守护模式：隧道掉了自动重连，Ctrl+C 结束" -ForegroundColor Cyan
    Write-Host "        （只检测 ssh 进程存活；远端某个服务挂了不会触发重连，那是服务器的事）" -ForegroundColor DarkGray
    Write-Host ""
    $lastAlive = $null
    while ($true) {
        $pidNow = Get-RunningPid
        if (-not $pidNow) {
            $stamp = Get-Date -Format 'HH:mm:ss'
            Write-Host "[$stamp] 隧道不在，重连中..." -ForegroundColor Yellow
            Start-Tunnel 2>&1 | Out-Host
            $lastAlive = $null
        } elseif ($lastAlive -ne $pidNow) {
            $stamp = Get-Date -Format 'HH:mm:ss'
            Write-Host "[$stamp] 隧道正常 (pid $pidNow)，开始守护" -ForegroundColor Green
            $lastAlive = $pidNow
        }
        Start-Sleep -Seconds 10
    }
}

function Show-Menu {
    while ($true) {
        Clear-Host
        Write-Host "============================================================" -ForegroundColor Cyan
        Write-Host "   weave 本地开发隧道   服务器中间件 -> 本机 127.0.0.1" -ForegroundColor Cyan
        Write-Host "============================================================" -ForegroundColor Cyan
        Write-Host ""
        Show-Status
        Write-Host ""
        Write-Host "------------------------------------------------------------" -ForegroundColor DarkGray
        Write-Host "   [1] 启动隧道"
        Write-Host "   [2] 守护模式（断线自动重连，窗口需保持打开，Ctrl+C 退出）"
        Write-Host "   [3] 关闭隧道"
        Write-Host "   [4] 退出"
        Write-Host "------------------------------------------------------------" -ForegroundColor DarkGray

        $choice = Read-Host "  请选择 [1/2/3/4]，直接回车 = 1"
        if ([string]::IsNullOrWhiteSpace($choice)) { $choice = '1' }

        switch ($choice.Trim()) {
            '1' { Write-Host ""; Start-Tunnel; Write-Host ""; Read-Host "  按回车返回菜单" | Out-Null }
            '2' { Write-Host ""; Watch-Tunnel }
            '3' { Write-Host ""; Stop-Tunnel; Write-Host ""; Read-Host "  按回车返回菜单" | Out-Null }
            '4' { return }
            default { }
        }
    }
}

switch ($Action) {
    # 一键模式：给桌面快捷方式用。成功返回 0（调用方可以直接关窗口），失败返回 1。
    'quick' {
        Start-Tunnel
        if (Get-RunningPid) { exit 0 } else { exit 1 }
    }
    'menu'    { Show-Menu }
    'start'   { Start-Tunnel }
    'stop'    { Stop-Tunnel }
    'status'  { Show-Status }
    'restart' { Stop-Tunnel; Start-Sleep -Seconds 1; Start-Tunnel }
    'watch'   { Watch-Tunnel }
}