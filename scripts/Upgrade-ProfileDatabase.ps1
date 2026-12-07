# 用途：给现有 users 表补齐个人资料字段。只新增缺少的字段，不删除用户，不修改账号密码。
# 执行：powershell -ExecutionPolicy Bypass -File .\scripts\Upgrade-ProfileDatabase.ps1 -RestartBackend
# root 密码仅在本机安全输入，临时交给 mysql 子进程，不写入文件或命令行参数。
param([switch]$RestartBackend, [switch]$CheckOnly)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$mysqlExe = 'D:\Develop\MySQL Server 8.4\bin\mysql.exe'
if (-not (Test-Path -LiteralPath $mysqlExe)) {
    $mysqlCommand = Get-Command mysql.exe -ErrorAction SilentlyContinue
    if (-not $mysqlCommand) { throw '未找到 MySQL 客户端，请检查 MySQL 安装位置。' }
    $mysqlExe = $mysqlCommand.Source
}

# 使用独立进程与 SQL 标准输入；不在控制台回显连接密码或用户资料。
function Invoke-ProfileSql([string]$Username, [string]$Password, [string]$Sql) {
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $mysqlExe
    $startInfo.Arguments = '--host=127.0.0.1 --port=3306 --protocol=TCP --connect-timeout=5 --default-character-set=utf8mb4 --batch --skip-column-names --user=' + $Username
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardInput = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $startInfo.EnvironmentVariables['MYSQL_PWD'] = $Password
    $sqlProcess = New-Object System.Diagnostics.Process
    $sqlProcess.StartInfo = $startInfo
    try {
        [void]$sqlProcess.Start()
        $outputTask = $sqlProcess.StandardOutput.ReadToEndAsync()
        $errorTask = $sqlProcess.StandardError.ReadToEndAsync()
        $bytes = [Text.Encoding]::UTF8.GetBytes($Sql)
        $sqlProcess.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length)
        $sqlProcess.StandardInput.Close()
        if (-not $sqlProcess.WaitForExit(30000)) { $sqlProcess.Kill(); throw 'MySQL 请求超时，请检查 MySQL84 服务。' }
        $output = $outputTask.GetAwaiter().GetResult()
        $errorText = $errorTask.GetAwaiter().GetResult()
        if ($sqlProcess.ExitCode -ne 0) {
            if ($Password) { $errorText = $errorText.Replace($Password, '[已隐藏]') }
            throw ('数据库操作失败：' + $errorText)
        }
        return $output.Trim()
    } finally { $sqlProcess.Dispose() }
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
$checkSql = "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='he_feng_ji' AND table_name='users' AND column_name IN ('gender','birthday','region','signature','profile_updated_at');"
$count = Invoke-ProfileSql $appUsername $appPassword $checkSql
if ($CheckOnly) {
    if ($count -eq '5') { Write-Output 'READY' } else { Write-Output 'NEEDS_UPGRADE' }
    return
}

if ($count -ne '5') {
    Write-Host '即将给 users 表新增个人资料字段，保留原有用户、密码和数据。' -ForegroundColor Cyan
    Write-Host '需要安装 MySQL 时设置的 root 密码。输入不会显示，密码不会保存到项目。'
    $securePassword = Read-Host 'MySQL root 密码' -AsSecureString
    $pointer = [IntPtr]::Zero
    try {
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
        $rootPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
        $sql = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\database\profile-upgrade.sql') -Raw -Encoding UTF8
        [void](Invoke-ProfileSql 'root' $rootPassword $sql)
        $count = Invoke-ProfileSql $appUsername $appPassword $checkSql
        if ($count -ne '5') { throw '数据库字段检查未通过，请查看 profile-upgrade.sql。' }
    } finally {
        if ($pointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
        $rootPassword = $null
        $securePassword = $null
    }
}
$appPassword = $null
Write-Host '个人资料字段已准备好。' -ForegroundColor Green
if (-not $RestartBackend) { Write-Host '请重启 Spring Boot 后端，再刷新商城页面。'; return }

# 如果重启旧安装，先在当前可见终端检查新增地址表，再停止旧服务。
$addressUpgradeScript = Join-Path $PSScriptRoot 'Upgrade-AddressDatabase.ps1'
if ((& $addressUpgradeScript -CheckOnly) -ne 'READY') { & $addressUpgradeScript }

# 重启前在当前可见终端补齐邮箱字段，避免后台启动时等待输入 root 密码。
$securityUpgradeScript = Join-Path $PSScriptRoot 'Upgrade-AccountSecurityDatabase.ps1'
if ((& $securityUpgradeScript -CheckOnly) -ne 'READY') { & $securityUpgradeScript }

# Java 的 @argfile 会把反斜杠转义为双反斜杠；统一路径格式后，再核对完整 classes 目录。
# 同时兼容带空格的参数文件路径，避免把本项目的 Maven 启动方式误判为其他程序。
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
    # 匹配完整的路径边界，不能把其他项目或 classes-old 目录认成本项目。
    $classesPattern = '(?:^|[;"''\s])' + [regex]::Escape($classesPath) + '(?=$|[;"''\s])'
    return [regex]::IsMatch($normalizedArguments, $classesPattern, [Text.RegularExpressions.RegexOptions]::IgnoreCase)
}

# 仅停止可确认属于本项目的 Java 后端，不能误停其他服务或 Java 语言服务器。
$listener = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
if ($listener) {
    $backendProcess = Get-CimInstance Win32_Process -Filter ('ProcessId=' + $listener.OwningProcess)
    $owned = $backendProcess -and $backendProcess.Name -in @('java.exe', 'javaw.exe') -and
        (Test-ProjectBackendProcess $backendProcess.CommandLine $projectRoot)
    if (-not $owned) { throw '字段升级已完成，但无法确认 8080 端口程序属于本项目。请自行关闭旧后端再运行 Start-Backend.ps1。' }
    Stop-Process -Id $listener.OwningProcess -ErrorAction Stop
    Start-Sleep -Milliseconds 400
}
$logDirectory = Join-Path $projectRoot '.backups\profile-startup'
New-Item -ItemType Directory -Path $logDirectory -Force | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$startupScript = Join-Path $PSScriptRoot 'Start-Backend.ps1'
$arguments = '-NoProfile -ExecutionPolicy Bypass -File "' + $startupScript + '"'
$helper = Start-Process powershell.exe -ArgumentList $arguments -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru `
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
Write-Host '数据库升级及后端启动完成。请按 Ctrl+F5 刷新商城，个人资料即可保存到数据库。' -ForegroundColor Green
