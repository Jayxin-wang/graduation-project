# 用途：只为商品表增加可空的 provenance 溯源列，保留现有商品和业务数据。
# 只新增字段/表，不删除账号、商品、收藏或购物袋；root 密码仅在本机安全输入。
param([switch]$CheckOnly)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$mysqlExe = 'D:\Develop\MySQL Server 8.4\bin\mysql.exe'
if (-not (Test-Path -LiteralPath $mysqlExe)) {
    $mysqlCommand = Get-Command mysql.exe -ErrorAction SilentlyContinue
    if (-not $mysqlCommand) { throw '未找到 MySQL 客户端，请检查 MySQL 安装位置。' }
    $mysqlExe = $mysqlCommand.Source
}
function Invoke-FarmerSql([string]$Username, [string]$Password, [string]$Sql) {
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
# 应用账号只有读写权限；结构升级由用户在本机安全输入 root 密码完成。
$checkSql = "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='he_feng_ji' AND table_name='shop_products' AND column_name='provenance' AND data_type='text' AND is_nullable='YES';"
$ready = (Invoke-FarmerSql $appUsername $appPassword $checkSql) -eq '1'
if ($CheckOnly) { if ($ready) { 'READY' } else { 'NEEDS_UPGRADE' }; return }
if ($ready) { Write-Host '商品溯源数据库结构已准备好，无需重复升级。' -ForegroundColor Green; return }
Write-Host '本次只增加商品溯源字段，不删除或覆盖现有业务数据。' -ForegroundColor Cyan
Write-Host '请输入 MySQL root 密码；输入不显示，也不会保存到项目。'
$securePassword = Read-Host 'MySQL root 密码' -AsSecureString
$pointer = [IntPtr]::Zero
try {
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
    $rootPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    $sql = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\database\product-provenance-upgrade.sql') -Raw -Encoding UTF8
    [void](Invoke-FarmerSql 'root' $rootPassword $sql)
} finally {
    if ($pointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
    $rootPassword = $null; $securePassword = $null
}
if ((Invoke-FarmerSql $appUsername $appPassword $checkSql) -ne '1') { throw '未能确认溯源字段，请检查数据库结构。' }
Write-Host '商品溯源字段升级成功。' -ForegroundColor Green
