# 用途：一次完成农户商品多图字段升级和后端重启。
# 在项目根目录运行：powershell -ExecutionPolicy Bypass -File .\scripts\Enable-FarmerProductImages.ps1
# root 密码由升级脚本在本机隐藏输入，既不写入源码，也不传给后台启动进程。
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$upgradeScript = Join-Path $PSScriptRoot 'Upgrade-FarmerDatabase.ps1'
if ((& $upgradeScript -CheckOnly) -ne 'READY') { & $upgradeScript }
if ((& $upgradeScript -CheckOnly) -ne 'READY') { throw '数据库尚未准备好，后端保持现状。' }

$logDirectory = Join-Path $projectRoot '.backups\farmer-product-images-startup'
[void](New-Item -ItemType Directory -Path $logDirectory -Force)
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$outputLog = Join-Path $logDirectory ($stamp + '.stdout.log')
$errorLog = Join-Path $logDirectory ($stamp + '.stderr.log')
$startScript = Join-Path $PSScriptRoot 'Start-Backend.ps1'
$helper = Start-Process powershell.exe -WindowStyle Hidden -PassThru -WorkingDirectory $projectRoot `
    -ArgumentList @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', ('"' + $startScript + '"'), '-Restart') `
    -RedirectStandardOutput $outputLog -RedirectStandardError $errorLog
Write-Host '数据库已就绪，正在重启后端，请稍候……' -ForegroundColor Cyan

# 同时检查本次启动日志和公共商品接口，避免把尚未退出的旧后端误判为新版本。
$deadline = (Get-Date).AddSeconds(55)
while ((Get-Date) -lt $deadline) {
    if ($helper.HasExited) { break }
    try {
        $started = (Test-Path -LiteralPath $outputLog) -and
            (Select-String -LiteralPath $outputLog -Pattern 'Started HeFengJiApplication' -Quiet)
        if ($started -and (Invoke-WebRequest -Uri 'http://127.0.0.1:8080/api/catalog' -UseBasicParsing -TimeoutSec 2).StatusCode -eq 200) {
            Write-Host '农户商品文件上传与多图保存已启用。回到浏览器按 Ctrl+F5 刷新页面即可。' -ForegroundColor Green
            return
        }
    } catch { # 后端重启期间短暂无法连接，继续等待。
    }
    Start-Sleep -Milliseconds 800
}
Write-Host ('启动日志：' + $outputLog)
Write-Host ('错误日志：' + $errorLog)
throw '暂未确认新版后端启动成功，请检查上述日志。'
