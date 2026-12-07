# 用途：给现有禾风集数据库增加农户申请、商品审核、订单、评论和统计所需结构。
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
$checkSql = "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='he_feng_ji' AND table_name='users' AND column_name IN ('role','farmer_status','farmer_name','farmer_contact','farmer_intro'); SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='he_feng_ji' AND table_name='shop_products' AND column_name IN ('owner_id','stock','approval_status','review_note','images'); SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='he_feng_ji' AND table_name='farmer_applications' AND column_name IN ('applicant_name','village_town','base_name','base_address','product_types','base_intro','identity_image','base_image','identity_images','base_images','operation_images','application_note'); SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='he_feng_ji' AND table_name IN ('farmer_applications','shop_orders','shop_order_items','product_comments','farmer_profiles');"
# Invoke-FarmerSql 返回的是整段文本；先按行拆开，才能得到四个 SELECT 的数量。
# 直接用 @(Invoke-FarmerSql ...) 只会得到一个元素，导致已升级的数据库被误判。
function Test-FarmerSchemaReady {
    $stateText = Invoke-FarmerSql $appUsername $appPassword $checkSql
    $state = @($stateText -split '\r?\n' | ForEach-Object { $_.Trim() } | Where-Object { $_ })
    return ($state.Count -eq 4 -and $state[0] -eq '5' -and $state[1] -eq '5' -and $state[2] -eq '12' -and $state[3] -eq '5')
}
$ready = Test-FarmerSchemaReady
if ($CheckOnly) { if ($ready) { 'READY' } else { 'NEEDS_UPGRADE' }; return }
if ($ready) { Write-Host '农户数据库结构已准备好。' -ForegroundColor Green; return }
Write-Host '即将新增农户管理所需数据库结构，现有用户和商品数据会保留。' -ForegroundColor Cyan
Write-Host '请输入你安装 MySQL 时设置的 root 密码。输入不会显示，密码不会保存到项目。'
$securePassword = Read-Host 'MySQL root 密码' -AsSecureString; $pointer = [IntPtr]::Zero
try {
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword); $rootPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    $sql = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\database\farmer-upgrade.sql') -Raw -Encoding UTF8
    [void](Invoke-FarmerSql 'root' $rootPassword $sql)
} finally {
    if ($pointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
    $rootPassword = $null; $securePassword = $null
}
# 执行升级后再次核对结构，避免 SQL 没有补齐字段时仍提示升级成功。
if (-not (Test-FarmerSchemaReady)) { throw '农户数据库结构检查未通过，请查看 backend/database/farmer-upgrade.sql。' }
Write-Host '农户数据库结构已升级，请重启 Spring Boot 后端。' -ForegroundColor Green
