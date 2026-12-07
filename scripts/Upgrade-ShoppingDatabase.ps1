# 用途：给现有数据库补充 user_favorites 和 user_cart_items 表。
# 执行：powershell -ExecutionPolicy Bypass -File .\scripts\Upgrade-ShoppingDatabase.ps1
# 检查：powershell -ExecutionPolicy Bypass -File .\scripts\Upgrade-ShoppingDatabase.ps1 -CheckOnly
# root 密码只在本机安全输入，不写入文件，也不会出现在命令行参数中。
param([switch]$RestartBackend, [switch]$CheckOnly)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$mysqlExe = 'D:\Develop\MySQL Server 8.4\bin\mysql.exe'
if (-not (Test-Path -LiteralPath $mysqlExe)) {
    $mysqlCommand = Get-Command mysql.exe -ErrorAction SilentlyContinue
    if (-not $mysqlCommand) { throw '未找到 MySQL 客户端，请检查 MySQL 安装位置。' }
    $mysqlExe = $mysqlCommand.Source
}

function Invoke-ShoppingSql([string]$Username, [string]$Password, [string]$Sql) {
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $mysqlExe
    $startInfo.Arguments = '--host=127.0.0.1 --port=3306 --protocol=TCP --connect-timeout=5 --default-character-set=utf8mb4 --batch --skip-column-names --user=' + $Username
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardInput = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $startInfo.EnvironmentVariables['MYSQL_PWD'] = $Password
    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $startInfo
    try {
        [void]$process.Start()
        $outputTask = $process.StandardOutput.ReadToEndAsync()
        $errorTask = $process.StandardError.ReadToEndAsync()
        $bytes = [Text.Encoding]::UTF8.GetBytes($Sql)
        $process.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length)
        $process.StandardInput.Close()
        if (-not $process.WaitForExit(30000)) {
            $process.Kill()
            throw 'MySQL 请求超时，请检查 MySQL84 服务。'
        }
        $output = $outputTask.GetAwaiter().GetResult()
        $errorText = $errorTask.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) {
            if ($Password) { $errorText = $errorText.Replace($Password, '[已隐藏]') }
            throw ('数据库操作失败：' + $errorText)
        }
        return $output.Trim()
    } finally {
        $process.Dispose()
    }
}

$configPath = Join-Path $projectRoot 'backend\config\application-local.properties'
$appUsername = 'hefengji_app'
$appPassword = $env:HFJ_DB_PASSWORD
if (Test-Path -LiteralPath $configPath) {
    foreach ($line in Get-Content -LiteralPath $configPath -Encoding UTF8) {
        if ($line -match '^spring\.datasource\.username=(.*)$') { $appUsername = $Matches[1] }
        if ($line -match '^spring\.datasource\.password=(.*)$') { $appPassword = $Matches[1] }
    }
}
if ($appUsername -notmatch '^[A-Za-z0-9_]+$') { throw '应用数据库用户名格式异常。' }

$checkSql = @"
SELECT
  (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='he_feng_ji' AND table_name='user_favorites') +
  (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='he_feng_ji' AND table_name='user_cart_items');
"@
$count = Invoke-ShoppingSql $appUsername $appPassword $checkSql
if ($CheckOnly) {
    if ($count -eq '2') { Write-Output 'READY' } else { Write-Output 'NEEDS_UPGRADE' }
    return
}

if ($count -ne '2') {
    Write-Host '即将新增收藏和购物袋数据表，保留原有账号、商品、地址和其他数据。' -ForegroundColor Cyan
    Write-Host '需要安装 MySQL 时设置的 root 密码。输入不会显示，密码不会保存到项目。'
    $securePassword = Read-Host 'MySQL root 密码' -AsSecureString
    $pointer = [IntPtr]::Zero
    try {
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
        $rootPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
        $sql = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\database\shopping-upgrade.sql') -Raw -Encoding UTF8
        [void](Invoke-ShoppingSql 'root' $rootPassword ("USE he_feng_ji;`n" + $sql))
        $count = Invoke-ShoppingSql $appUsername $appPassword $checkSql
        if ($count -ne '2') { throw '收藏和购物袋数据表检查未通过，请查看 shopping-upgrade.sql。' }
    } finally {
        if ($pointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
        $rootPassword = $null
        $securePassword = $null
    }
}

$appPassword = $null
Write-Host '收藏和购物袋数据表已准备好。' -ForegroundColor Green
if (-not $RestartBackend) {
    Write-Host '请重启 Spring Boot 后端，再刷新商城页面。'
    return
}

# 交给已有启动脚本统一检查 JDK、MySQL、其他增量表并启动后端。
$logDirectory = Join-Path $projectRoot '.backups\shopping-startup'
New-Item -ItemType Directory -Path $logDirectory -Force | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$startupScript = Join-Path $PSScriptRoot 'Start-Backend.ps1'

# Java 的 @argfile 可能把反斜杠写成双反斜杠；展开后同时核对启动类和本项目 classes 目录。
function Test-ProjectBackendProcess([string]$CommandLine, [string]$ProjectDirectory) {
    if ([string]::IsNullOrWhiteSpace($CommandLine)) { return $false }
    $argumentSources = @($CommandLine)
    foreach ($match in [regex]::Matches($CommandLine, '(?:^|\s)(?:"@([^"]+)"|@"([^"]+)"|@([^\s"]+))')) {
        $argumentPath = $match.Groups[1].Value
        if (-not $argumentPath) { $argumentPath = $match.Groups[2].Value }
        if (-not $argumentPath) { $argumentPath = $match.Groups[3].Value }
        if (-not [IO.Path]::IsPathRooted($argumentPath)) { continue }
        if (Test-Path -LiteralPath $argumentPath -PathType Leaf) {
            try { $argumentSources += [IO.File]::ReadAllText($argumentPath) } catch { return $false }
        }
    }
    $expandedArguments = $argumentSources -join [Environment]::NewLine
    if ($expandedArguments -notmatch '(?<![\w.$])com\.hefengji\.HeFengJiApplication(?![\w.$])') { return $false }
    $classesPath = [IO.Path]::GetFullPath((Join-Path $ProjectDirectory 'backend\target\classes')).Replace('\', '/')
    $normalizedArguments = $expandedArguments.Replace('\\', '\').Replace('\', '/')
    $classesPattern = '(?:^|[;"''\s])' + [regex]::Escape($classesPath) + '(?=$|[;"''\s])'
    return [regex]::IsMatch($normalizedArguments, $classesPattern, [Text.RegularExpressions.RegexOptions]::IgnoreCase)
}

$listener = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
if ($listener) {
    $backendProcess = Get-CimInstance Win32_Process -Filter ('ProcessId=' + $listener.OwningProcess)
    $owned = $backendProcess -and $backendProcess.Name -in @('java.exe', 'javaw.exe') -and
        (Test-ProjectBackendProcess $backendProcess.CommandLine $projectRoot)
    if (-not $owned) {
        throw '数据库升级已完成，但 8080 端口不是可确认的 Java 后端，请先关闭占用 8080 的程序。'
    }
    Stop-Process -Id $listener.OwningProcess -ErrorAction Stop
    Start-Sleep -Milliseconds 500
}
$helper = Start-Process powershell.exe -ArgumentList ('-NoProfile -ExecutionPolicy Bypass -File "' + $startupScript + '"') -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru `
    -RedirectStandardOutput (Join-Path $logDirectory ($stamp + '-output.log')) `
    -RedirectStandardError (Join-Path $logDirectory ($stamp + '-error.log'))
Write-Host '正在启动更新后的后端……' -ForegroundColor Cyan
$started = $false
for ($attempt = 0; $attempt -lt 80; $attempt++) {
    try {
        $health = Invoke-WebRequest -Uri 'http://127.0.0.1:8080/api/health' -UseBasicParsing -TimeoutSec 1
        if ($health.StatusCode -eq 200) { $started = $true; break }
    } catch { }
    if ($helper.HasExited) { break }
    Start-Sleep -Milliseconds 500
}
if (-not $started) { throw ('后端未在等待时间内启动，请查看日志：' + $logDirectory) }
Write-Host '数据库升级及后端启动完成。请按 Ctrl+F5 刷新商城。' -ForegroundColor Green
