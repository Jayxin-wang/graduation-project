# 用途：增量扩展 MySQL 收货评价字段和索引，不清空已有订单。
# 在项目根目录运行：powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Enable-Reviews.ps1
param([switch]$CheckOnly)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$mysqlExe = 'D:\Develop\MySQL Server 8.4\bin\mysql.exe'
if (-not (Test-Path -LiteralPath $mysqlExe)) {
    $mysqlCommand = Get-Command mysql.exe -ErrorAction SilentlyContinue
    if (-not $mysqlCommand) { throw '未找到 MySQL 客户端，请检查安装目录。' }
    $mysqlExe = $mysqlCommand.Source
}
function Invoke-ReviewSql([string]$Username, [string]$Password, [string]$Sql) {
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
$checkSql = "SELECT IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='he_feng_ji' AND table_name='product_comments' AND column_name IN ('order_item_id','product_rating','logistics_rating','service_rating','overall_rating','images'))=6 AND (SELECT is_nullable FROM information_schema.columns WHERE table_schema='he_feng_ji' AND table_name='product_comments' AND column_name='farmer_id')='YES' AND EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema='he_feng_ji' AND table_name='product_comments' AND index_name='uk_review_order_item' AND non_unique=0),1,0);"
function Test-ReviewSchemaReady { return (Invoke-ReviewSql $appUsername $appPassword $checkSql) -eq '1' }
$ready = Test-ReviewSchemaReady
if ($CheckOnly) { if ($ready) { 'READY' } else { 'NEEDS_UPGRADE' }; return }
if ($ready) { Write-Host '收货评价数据表已准备好，刷新商城即可。' -ForegroundColor Green; return }
Write-Host '即将在 product_comments 增加订单关联、评分、返图字段和索引，保留所有现有数据。' -ForegroundColor Cyan
Write-Host '请在本机输入 MySQL root 密码，不是商城管理员密码。密码不会保存到项目。'
$securePassword = Read-Host 'MySQL root 密码' -AsSecureString
$pointer = [IntPtr]::Zero
try {
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
    $rootPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    $sql = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\database\reviews-upgrade.sql') -Raw -Encoding UTF8
    [void](Invoke-ReviewSql 'root' $rootPassword $sql)
} finally {
    if ($pointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
    $rootPassword = $null; $securePassword = $null
}
if (-not (Test-ReviewSchemaReady)) { throw '收货评价表结构检查未通过，请查看数据库升级脚本。' }
Write-Host '收货评价已启用。刷新订单和商品详情页即可，无需重新初始化数据库。' -ForegroundColor Green
