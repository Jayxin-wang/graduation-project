# 启动本机 MySQL84；普通终端会请求 Windows 管理员授权。
# 仅启动服务、读取错误日志并保存结果，不修改服务配置或数据库文件。
param([switch]$Elevated)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$resultDirectory = Join-Path $projectRoot 'backend\target\mysql-diagnostics'
New-Item -ItemType Directory -Path $resultDirectory -Force | Out-Null
$resultPath = Join-Path $resultDirectory 'start-result.json'
# 服务已经运行时不重复弹出管理员授权。
if (-not $Elevated -and (Get-Service -Name MySQL84 -ErrorAction SilentlyContinue).Status -eq 'Running') {
    Write-Host 'MySQL84 已经运行，可以连接 127.0.0.1:3306。' -ForegroundColor Green
    return
}
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$isAdmin = ([Security.Principal.WindowsPrincipal]::new($identity)).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    if ($Elevated) { throw 'Windows 没有授予管理员权限，请使用管理员 PowerShell 启动 MySQL84。' }
    Write-Host '正在请求 Windows 管理员授权，以启动 MySQL84。' -ForegroundColor Cyan
    $arguments = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', ('"' + $PSCommandPath + '"'), '-Elevated')
    $helper = Start-Process -FilePath (Join-Path $PSHOME 'powershell.exe') -Verb RunAs -WindowStyle Hidden -ArgumentList $arguments -PassThru
    Write-Host ('已提交启动请求，进程编号：' + $helper.Id + '。结果记录在：' + $resultPath)
    return
}
$result = [ordered]@{
    CheckedAt = (Get-Date).ToString('o')
    Status = 'Unknown'
    Error = $null
    Port3306Listening = $false
    ErrorLogTail = @()
}
try {
    $service = Get-Service -Name MySQL84
    if ($service.Status -ne 'Running') { Start-Service -Name MySQL84 }
    $service.WaitForStatus([System.ServiceProcess.ServiceControllerStatus]::Running, [TimeSpan]::FromSeconds(30))
    $service.Refresh()
    $result.Status = $service.Status.ToString()
} catch {
    $result.Error = $_.Exception.Message
    $result.Status = (Get-Service -Name MySQL84 -ErrorAction SilentlyContinue).Status.ToString()
}
$result.Port3306Listening = @(Get-NetTCPConnection -State Listen -LocalPort 3306 -ErrorAction SilentlyContinue).Count -gt 0
$errorLog = 'C:\ProgramData\MySQL\MySQL Server 8.4\Data\LAPTOP-RA2BJFT7.err'
if (Test-Path -LiteralPath $errorLog) {
    # 初始化错误日志有时含临时密码，因此跳过任何带密码关键词的行。
    $result.ErrorLogTail = @(Get-Content -LiteralPath $errorLog -Tail 60 -Encoding UTF8 |
        Where-Object { $_ -notmatch '(?i)password|credential|secret' } |
        ForEach-Object { $_.ToString() })
}
[IO.File]::WriteAllText($resultPath, ($result | ConvertTo-Json -Depth 4), [Text.UTF8Encoding]::new($false))