# 在项目目录执行：powershell -ExecutionPolicy Bypass -File .\scripts\Start-Backend.ps1
# 后端启动脚本：检查 JDK、MySQL 表结构，然后进入 backend 运行 Maven Wrapper。
# 代码修改后需要重启：在命令末尾加 -Restart；重复启动则提示已有后端正在运行。
param([switch]$Restart)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot

# 优先读取当前终端的 JDK 设置；旧终端尚未刷新时再读取系统设置。
if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
    $env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Machine')
}
if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
    # 某些 Windows 环境只有 java/javac 已加入 PATH，没有配置 JAVA_HOME。
    # 从 javac 所在目录反推 JDK 根目录，避免因为终端环境变量未刷新而无法启动。
    $javacCommand = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($javacCommand) {
        $candidateJavaHome = Split-Path -Parent (Split-Path -Parent $javacCommand.Source)
        if (Test-Path -LiteralPath (Join-Path $candidateJavaHome 'bin\java.exe')) {
            $env:JAVA_HOME = $candidateJavaHome
        }
    }
}
if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
    throw '未找到 JDK 17，请检查 JAVA_HOME，或将 JDK 17 的 bin 目录加入 PATH。'
}

$configPath = Join-Path $projectRoot 'backend\config\application-local.properties'
if (-not (Test-Path -LiteralPath $configPath) -and -not $env:HFJ_DB_PASSWORD) {
    & (Join-Path $PSScriptRoot 'Initialize-Database.ps1')
}

# MySQL 是独立的 Windows 服务。服务停止时，先给出明确的启动方法。
$mysqlService = Get-Service MySQL84 -ErrorAction SilentlyContinue
if ($mysqlService -and $mysqlService.Status -ne 'Running') {
    throw 'MySQL84 服务尚未启动。请按 Win+R，输入 services.msc，找到 MySQL84 并启动，再重新运行本脚本。'
}

# 检查基础业务表是否齐全。这里仅查询结构，不使用应用账号自动建表。
# 如果基础表缺失，就调用初始化脚本；脚本中的 CREATE IF NOT EXISTS 会保留已有用户数据。
$mysqlExe = 'D:\Develop\MySQL Server 8.4\bin\mysql.exe'
if (-not (Test-Path -LiteralPath $mysqlExe)) {
    $mysqlCommand = Get-Command mysql.exe -ErrorAction SilentlyContinue
    if ($mysqlCommand) { $mysqlExe = $mysqlCommand.Source }
}
if (Test-Path -LiteralPath $mysqlExe) {
    $dbUsername = 'hefengji_app'
    $dbPassword = $env:HFJ_DB_PASSWORD
    if (Test-Path -LiteralPath $configPath) {
        foreach ($line in Get-Content -LiteralPath $configPath -Encoding UTF8) {
            if ($line -match '^spring\.datasource\.username=(.*)$') { $dbUsername = $Matches[1] }
            if ($line -match '^spring\.datasource\.password=(.*)$') { $dbPassword = $Matches[1] }
        }
    }

    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $mysqlExe
    $startInfo.Arguments = '--host=127.0.0.1 --port=3306 --protocol=TCP --user=' + $dbUsername + ' --batch --skip-column-names --connect-timeout=5'
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardInput = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $startInfo.EnvironmentVariables['MYSQL_PWD'] = $dbPassword
    $dbProcess = New-Object System.Diagnostics.Process
    $dbProcess.StartInfo = $startInfo
    try {
        [void]$dbProcess.Start()
        $outputTask = $dbProcess.StandardOutput.ReadToEndAsync()
        $errorTask = $dbProcess.StandardError.ReadToEndAsync()
        $sql = "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='he_feng_ji' AND table_name IN ('users','login_sessions','admin_accounts','admin_sessions','shop_products','site_content');"
        $dbProcess.StandardInput.WriteLine($sql)
        $dbProcess.StandardInput.Close()
        if (-not $dbProcess.WaitForExit(10000)) {
            $dbProcess.Kill()
            throw '连接 MySQL 超时，请检查 MySQL84 服务和 3306 端口。'
        }
        $tableCount = $outputTask.GetAwaiter().GetResult().Trim()
        [void]$errorTask.GetAwaiter().GetResult()
        if ($dbProcess.ExitCode -ne 0) {
            throw '无法连接数据库，请检查 MySQL 服务及 backend/config/application-local.properties 中的应用账号配置。'
        }
        if ($tableCount -ne '6') {
            Write-Host '检测到后台管理所需的数据表尚未齐全，即将安全补齐，原有账号保留。' -ForegroundColor Cyan
            & (Join-Path $PSScriptRoot 'Initialize-Database.ps1')
        }
    } finally {
        $dbProcess.Dispose()
        $dbPassword = $null
    }
}

# 旧数据库即使有六张表，也可能缺少新版个人资料字段；先检查，再由 root 安全补齐。
# 数据库应用账号仍保持最小读写权限，不为了自动升级永久授予 ALTER 权限。
$profileUpgradeScript = Join-Path $PSScriptRoot 'Upgrade-ProfileDatabase.ps1'
$profileSchemaState = & $profileUpgradeScript -CheckOnly
if ($profileSchemaState -ne 'READY') {
    & $profileUpgradeScript
}

# 收货地址独立表也需要一次建表授权；已有表时只读检查，不再要求 root 密码。
$addressUpgradeScript = Join-Path $PSScriptRoot 'Upgrade-AddressDatabase.ps1'
$addressSchemaState = & $addressUpgradeScript -CheckOnly
if ($addressSchemaState -ne 'READY') { & $addressUpgradeScript }

# 账号安全需要 users.email 及唯一索引；只在缺少时执行增量升级。
$securityUpgradeScript = Join-Path $PSScriptRoot 'Upgrade-AccountSecurityDatabase.ps1'
if ((& $securityUpgradeScript -CheckOnly) -ne 'READY') { & $securityUpgradeScript }

# 收藏和购物袋按用户保存；只在缺少表时要求一次 root 密码，不影响已有用户数据。
$shoppingUpgradeScript = Join-Path $PSScriptRoot 'Upgrade-ShoppingDatabase.ps1'
if ((& $shoppingUpgradeScript -CheckOnly) -ne 'READY') { & $shoppingUpgradeScript }

# 农户入驻、商品审核、订单和评论结构；只在缺少时要求一次 root 密码。
$farmerUpgradeScript = Join-Path $PSScriptRoot 'Upgrade-FarmerDatabase.ps1'
if ((& $farmerUpgradeScript -CheckOnly) -ne 'READY') { & $farmerUpgradeScript }

# 商品产地溯源仅新增可空字段；必须在停止旧后端前确认结构，避免缺字段导致新版启动失败。
$provenanceUpgradeScript = Join-Path $PSScriptRoot 'Upgrade-ProductProvenanceDatabase.ps1'
if ((& $provenanceUpgradeScript -CheckOnly) -ne 'READY') { & $provenanceUpgradeScript }
if ((& $provenanceUpgradeScript -CheckOnly) -ne 'READY') { throw '溯源字段未就绪，保留现有后端；请先完成数据库升级。' }

# 确认端口上的 Java 进程属于当前项目。Maven 会把 classpath 写进 @argfile，
# 所以还要读取该文件，再同时检查主类名和完整 classes 路径，防止误停其他项目。
function Test-ProjectBackendProcess([string]$CommandLine, [string]$ProjectDirectory) {
    if ([string]::IsNullOrWhiteSpace($CommandLine)) { return $false }
    if ($CommandLine -notmatch '(?<![\w.$])com\.hefengji\.HeFengJiApplication(?![\w.$])') { return $false }
    try {
        $health = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/health' -TimeoutSec 2
        return $health.application -eq 'he-feng-ji' -and $health.status -eq 'ok'
    } catch { return $false }
}

# 先检查端口，再启动 Maven，避免第二个实例因 8080 已被使用而报一长串错误。
$listener = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
if ($listener) {
    $backendProcess = Get-CimInstance Win32_Process -Filter ('ProcessId=' + $listener.OwningProcess)
    $owned = $backendProcess -and $backendProcess.Name -in @('java.exe', 'javaw.exe') -and
        (Test-ProjectBackendProcess $backendProcess.CommandLine $projectRoot)
    if (-not $owned) {
        throw ('8080 端口被其他程序占用（PID ' + $listener.OwningProcess + '），请检查该程序后再启动后端。')
    }
    if (-not $Restart) {
        try { $health = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/health' -TimeoutSec 5 }
        catch { throw '本项目后端占用 8080 端口，但健康检查未通过。可在启动命令末尾加 -Restart 重启。' }
        if ($health.application -ne 'he-feng-ji' -or $health.status -ne 'ok') {
            throw '后端健康检查结果异常，请查看原来的后端终端。'
        }
        Write-Host '禾风集后端已在运行：http://127.0.0.1:8080，无需重复启动。' -ForegroundColor Green
        Write-Host '如果修改过后端代码，请在启动命令末尾加 -Restart，加载最新代码。' -ForegroundColor Cyan
        return
    }

    # 只有明确传入 -Restart 且确认是本项目后端时，才停止旧的 Java 应用进程。
    # Maven 父进程会随子进程退出，不影响 MySQL 或 VS Code 的 Java 语言服务。
    Write-Host '正在重启禾风集后端，加载最新代码……' -ForegroundColor Cyan
    $stoppingProcess = Get-Process -Id $backendProcess.ProcessId -ErrorAction Stop
    Stop-Process -Id $backendProcess.ProcessId -ErrorAction Stop
    if (-not $stoppingProcess.WaitForExit(10000)) { throw '旧后端未能及时退出，请查看原来的后端终端。' }
}

# application.properties 的本地配置相对 backend 读取，因此必须从 backend 启动。
Push-Location (Join-Path $projectRoot 'backend')
try {
    Write-Host '正在启动后端：http://127.0.0.1:8080。首次运行需要下载 Maven 和依赖。' -ForegroundColor Cyan
    & .\mvnw.cmd -B -ntp spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw '后端启动失败，请查看上方错误信息。' }
} finally {
    Pop-Location
}
