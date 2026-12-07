# 本脚本仅在本机读取 MySQL root 密码，不上传，也不保存 root 密码。
# 一次性环境准备：创建数据库、业务表和专用应用账号；日常启动无需重复运行。
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$mysqlExe = 'D:\Develop\MySQL Server 8.4\bin\mysql.exe'
if (-not (Test-Path -LiteralPath $mysqlExe)) {
    $mysqlCommand = Get-Command mysql.exe -ErrorAction SilentlyContinue
    if (-not $mysqlCommand) { throw '未找到 mysql.exe，请确认 MySQL 的安装目录。' }
    $mysqlExe = $mysqlCommand.Source
}
$mysqlService = Get-Service MySQL84 -ErrorAction SilentlyContinue
if ($mysqlService -and $mysqlService.Status -ne 'Running') {
    throw 'MySQL84 服务未运行，请先在 Windows 服务中启动 MySQL84。'
}

# 读取已有应用密码以便重复初始化；不在控制台输出密码。
$configPath = Join-Path $projectRoot 'backend\config\application-local.properties'
$appPassword = $null
$existingLines = @()
if (Test-Path -LiteralPath $configPath) {
    $existingLines = @(Get-Content -LiteralPath $configPath -Encoding UTF8)
    $passwordLine = $existingLines |
        Where-Object { $_ -match '^spring\.datasource\.password=' } | Select-Object -First 1
    if ($passwordLine) { $appPassword = $passwordLine.Substring('spring.datasource.password='.Length) }
}
if (-not $appPassword) {
    $randomBytes = New-Object byte[] 32
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($randomBytes) } finally { $generator.Dispose() }
    $appPassword = [Convert]::ToBase64String($randomBytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}
# 只允许安全字符，避免配置内容被拼进 SQL 语句。
if ($appPassword -notmatch '^[A-Za-z0-9_-]{32,100}$') { throw '本地应用密码格式异常，请检查配置文件。' }

Write-Host '即将创建禾风集数据库、业务表和专用账号。现有用户数据会保留。' -ForegroundColor Cyan
Write-Host '请输入你安装 MySQL 时设置的 root 密码。输入时不显示字符，这是正常现象。'
# root 密码只用于本次建库授权；后端长期使用权限较小的应用账号。
$securePassword = Read-Host 'MySQL root 密码' -AsSecureString
$pointer = [IntPtr]::Zero
try {
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
    $rootPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    $schema = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\database\schema.sql') -Raw -Encoding UTF8
    # CREATE TABLE IF NOT EXISTS 不会升级已有 users，因此额外执行可重复的增量脚本。
    $profileUpgrade = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\database\profile-upgrade.sql') -Raw -Encoding UTF8
    $provenanceUpgrade = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\database\product-provenance-upgrade.sql') -Raw -Encoding UTF8
    $farmerUpgrade = Get-Content -LiteralPath (Join-Path $projectRoot 'backend\database\farmer-upgrade.sql') -Raw -Encoding UTF8
    $sql = @"
CREATE DATABASE IF NOT EXISTS he_feng_ji CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'hefengji_app'@'localhost' IDENTIFIED BY '$appPassword';
ALTER USER 'hefengji_app'@'localhost' IDENTIFIED BY '$appPassword';
CREATE USER IF NOT EXISTS 'hefengji_app'@'127.0.0.1' IDENTIFIED BY '$appPassword';
ALTER USER 'hefengji_app'@'127.0.0.1' IDENTIFIED BY '$appPassword';
GRANT SELECT, INSERT, UPDATE, DELETE ON he_feng_ji.* TO 'hefengji_app'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON he_feng_ji.* TO 'hefengji_app'@'127.0.0.1';
USE he_feng_ji;
$schema
$profileUpgrade
$farmerUpgrade
$provenanceUpgrade
"@
# 使用独立 mysql 子进程，SQL 通过标准输入传入，避免拼接成 shell 命令。
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $mysqlExe
    $startInfo.Arguments = '--host=127.0.0.1 --port=3306 --protocol=TCP --user=root --default-character-set=utf8mb4 --batch'
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardInput = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $startInfo.EnvironmentVariables['MYSQL_PWD'] = $rootPassword
    $process = New-Object System.Diagnostics.Process
    $process.StartInfo = $startInfo
    [void]$process.Start()
    $outputTask = $process.StandardOutput.ReadToEndAsync()
    $errorTask = $process.StandardError.ReadToEndAsync()
    $sqlBytes = [Text.Encoding]::UTF8.GetBytes($sql)
    $process.StandardInput.BaseStream.Write($sqlBytes, 0, $sqlBytes.Length)
    $process.StandardInput.Close()
    if (-not $process.WaitForExit(30000)) {
        $process.Kill()
        throw '连接 MySQL 超时，请检查 MySQL84 服务和端口 3306。'
    }
    $errorText = $errorTask.GetAwaiter().GetResult()
    [void]$outputTask.GetAwaiter().GetResult()
    if ($process.ExitCode -ne 0) {
        # mysql 的错误文本可能回显 SQL 片段，因此先去除密码。
        if ($rootPassword) { $errorText = $errorText.Replace($rootPassword, '[已隐藏]') }
        $errorText = $errorText.Replace($appPassword, '[已隐藏]')
        throw "初始化失败，请检查 root 密码。MySQL 返回：$errorText"
    }
    New-Item -ItemType Directory -Path (Split-Path -Parent $configPath) -Force | Out-Null
    $localConfig = "# 由本地初始化脚本生成；不要上传此文件。
spring.datasource.username=hefengji_app
spring.datasource.password=$appPassword
"
    # 升级时保留管理员 BCrypt 初始化摘要及其他本地设置；不包含 MySQL root 密码。
    $preserved = @($existingLines | Where-Object {
        $_ -and -not $_.StartsWith('#') -and $_ -notmatch '^spring\.datasource\.(username|password)='
    })
    if ($preserved.Count -gt 0) { $localConfig += ($preserved -join "`r`n") + "`r`n" }
    [IO.File]::WriteAllText($configPath, $localConfig, [Text.UTF8Encoding]::new($false))
    Write-Host '数据库初始化成功！可启动 Spring Boot 后端。' -ForegroundColor Green
} finally {
    if ($pointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
    if ($process) { $process.Dispose() }
    $rootPassword = $null
    $securePassword = $null
}
