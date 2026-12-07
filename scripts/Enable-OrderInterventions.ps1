# 用途：只新增 MySQL 售后介入审计表，不修改或清空已有订单。
# 在项目根目录运行：powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Enable-OrderInterventions.ps1
param([switch]$CheckOnly)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$mysqlExe = 'D:\Develop\MySQL Server 8.4\bin\mysql.exe'
if (-not (Test-Path -LiteralPath $mysqlExe)) {
    $mysqlCommand = Get-Command mysql.exe -ErrorAction SilentlyContinue
    if (-not $mysqlCommand) { throw '未找到 MySQL 客户端，请检查安装目录。' }
    $mysqlExe = $mysqlCommand.Source
}
function Invoke-InterventionSql([string]$Username, [string]$Password, [string]$Sql) {
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $mysqlExe
    $startInfo.Arguments = '--host=127.0.0.1 --port=3306 --protocol=TCP --connect-timeout=5 --default-character-set=utf8mb4 --batch --skip-column-names --user=' + $Username
    $startInfo.UseShellExecute = $false; $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardInput = $true; $startInfo.RedirectStandardOutput = $true; $startInfo.RedirectStandardError = $true
    $startInfo.EnvironmentVariables['MYSQL_PWD'] = $Password
    $process = New-Object System.Diagnostics.Process; $process.StartInfo = $startInfo
    try {
        [void]$process.Start(); $outputTask = $process.StandardOutput.ReadToEndAsync(); $errorTask = $process.StandardError.ReadToEndAsync()
        $bytes = [Text.Encoding]::UTF8.GetBytes($Sql); $process.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length); $process.StandardInput.Close()
        if (-not $process.WaitForExit(30000)) { $process.Kill(); throw 'MySQL 请求超时，请检查 MySQL84 服务。' }
        $output = $outputTask.GetAwaiter().GetResult(); $errorText = $errorTask.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) { if ($Password) { $errorText = $errorText.Replace($Password, '[已隐藏]') }; throw ('数据库操作失败：' + $errorText) }
        return $output.Trim()
    } finally { $process.Dispose() }
}
$configPath = Join-Path $projectRoot 'backend\config\application-local.properties'
$appUsername = 'hefengji_app'; $appPassword = $env:HFJ_DB_PASSWORD
if (Test-Path -LiteralPath $configPath) {
    foreach ($line in Get-Content -LiteralPath $configPath -Encoding UTF8) {
        if ($line -match '^spring\.datasource\.username=(.*)$') { $appUsername = $Matches[1] }
        if ($line -match '^spring\.datasource\.password=(.*)$') { $appPassword = $Matches[1] }
    }
}
$checkSql = "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='he_feng_ji' AND table_name='order_interventions' AND column_name IN ('id','order_id','admin_id','admin_name','reason','status','created_at');"
function Test-InterventionSchemaReady { return (Invoke-InterventionSql $appUsername $appPassword $checkSql) -eq '7' }
$ready = Test-InterventionSchemaReady
if ($CheckOnly) { if ($ready) { 'READY' } else { 'NEEDS_UPGRADE' }; return }
if ($ready) { Write-Host '售后介入数据表已准备好，刷新管理员页面即可。' -ForegroundColor Green; return }
Write-Host '即将仅新增 order_interventions 表，保留所有现有订单和账号。' -ForegroundColor Cyan
Write-Host '请在本机输入 MySQL root 密码，不是商城管理员密码。密码不会保存到项目。'
$securePassword = Read-Host 'MySQL root 密码' -AsSecureString
$pointer = [IntPtr]::Zero
try {
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
    $rootPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    $sql = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\database\order-intervention-upgrade.sql') -Raw -Encoding UTF8
    [void](Invoke-InterventionSql 'root' $rootPassword $sql)
} finally {
    if ($pointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
    $rootPassword = $null; $securePassword = $null
}
if (-not (Test-InterventionSchemaReady)) { throw '售后介入表结构检查未通过，请查看数据库升级脚本。' }
Write-Host '售后介入已启用。刷新管理员后台即可，无需重新初始化数据库。' -ForegroundColor Green
