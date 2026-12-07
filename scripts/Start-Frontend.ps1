# 前端启动入口：可从项目根目录运行，不需要先手动进入 frontend。
# 默认情况下，如果本项目 Vite 已经运行，会直接提示并退出；-Restart 才会重启它。
[CmdletBinding()]
param(
    [switch]$Restart
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$frontendRoot = Join-Path $projectRoot 'frontend'
$viteScript = [IO.Path]::GetFullPath((Join-Path $frontendRoot 'node_modules\vite\bin\vite.js')).Replace('\', '/')

# 先检查 5173 端口，避免重复启动第二个 Vite 实例。
$listener = Get-NetTCPConnection -LocalPort 5173 -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
if ($listener) {
    $process = Get-CimInstance Win32_Process -Filter ('ProcessId=' + $listener.OwningProcess) -ErrorAction SilentlyContinue
    $commandLine = if ($process) { ($process.CommandLine + '').Replace('\', '/') } else { '' }
    # npm 在 Windows 下通常通过 node_modules/.bin/../vite 启动，先把这个等价路径归一化。
    $normalizedCommandLine = $commandLine -replace '/\.bin/[/\\]+\.\./', '/'
    $isProjectVite = $process -and $process.Name -eq 'node.exe' -and
        ($normalizedCommandLine -match [regex]::Escape($viteScript) -or
         ($normalizedCommandLine -match [regex]::Escape($frontendRoot.Replace('\', '/')) -and $normalizedCommandLine -match 'vite[/\\]+bin[/\\]+vite\.js'))
    if (-not $isProjectVite) {
        throw ('5173 端口已被其他程序占用（PID ' + $listener.OwningProcess + '），请先关闭该程序，或使用其他端口。')
    }
    if (-not $Restart) {
        Write-Host '禾风集前端已在运行：http://127.0.0.1:5173，无需重复启动。' -ForegroundColor Green
        Write-Host '如果修改过 Vite 配置或需要重新加载服务，请使用：Start-Frontend.ps1 -Restart' -ForegroundColor Cyan
        return
    }
    Write-Host '正在重启禾风集前端，加载最新配置……' -ForegroundColor Cyan
    Stop-Process -Id $listener.OwningProcess -ErrorAction Stop
    $deadline = (Get-Date).AddSeconds(10)
    do {
        Start-Sleep -Milliseconds 200
        $stillListening = Get-NetTCPConnection -LocalPort 5173 -State Listen -ErrorAction SilentlyContinue
    } while ($stillListening -and (Get-Date) -lt $deadline)
    if ($stillListening) { throw '旧前端未能及时退出，请关闭原来的前端终端后再试。' }
}

Push-Location $frontendRoot
try {
    # node_modules 是下载的依赖；缺失时按锁文件恢复，避免随意升级版本。
    if (-not (Test-Path -LiteralPath (Join-Path $frontendRoot 'node_modules'))) {
        & npm.cmd ci
        if ($LASTEXITCODE -ne 0) { throw '前端依赖安装失败。' }
    }
    # 此处运行 frontend/package.json 中的 dev 脚本。
    & npm.cmd run dev
    if ($LASTEXITCODE -ne 0) { throw '前端启动失败，请查看上方错误信息。' }
} finally {
    Pop-Location
}
