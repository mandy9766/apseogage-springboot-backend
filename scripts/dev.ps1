<#
.SYNOPSIS
    앞서가게 로컬 개발 환경을 한 번에 띄우고 내린다.

.DESCRIPTION
    수동으로 하던 순서를 그대로 묶었다 (docs/environment/로컬-개발환경-실행가이드.md).
      1. .env 로드 + 필수 비밀번호 검사
      2. 인프라 컨테이너 4개 기동 (PostgreSQL · Redis · Kafka · MinIO)
      3. 전부 healthy 될 때까지 대기
      4. Kafka 토픽 생성 (멱등 — 볼륨을 지웠을 때만 실제로 만들어진다)
      5. 백엔드 5개 · AI · 프론트를 백그라운드로 실행, 로그는 logs/ 로
      6. 헬스 확인

.EXAMPLE
    .\scripts\dev.ps1                      # 전부 띄운다
    .\scripts\dev.ps1 up -InfraOnly        # 인프라만 (앱은 IDE 에서 띄울 때)
    .\scripts\dev.ps1 up -Services gateway-api,web
    .\scripts\dev.ps1 status
    .\scripts\dev.ps1 down                 # 앱 종료 + 컨테이너 중지 (데이터 유지)
    .\scripts\dev.ps1 down -Clean          # 볼륨까지 삭제. 다음 up 에서 스키마·토픽 재생성
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [ValidateSet('up', 'down', 'status')]
    [string]$Command = 'up',

    # 인프라만 띄운다. 앱은 IDE 에서 SPRING_PROFILES_ACTIVE=local 로 실행.
    [switch]$InfraOnly,

    # 띄울 앱을 고른다. 백엔드 5개를 다 띄우면 JVM 메모리가 4GB 넘게 든다.
    [ValidateSet('gateway-api', 'auth-service', 'financial-service', 'simulation-service', 'notification-service', 'ai', 'web')]
    [string[]]$Services = @('gateway-api', 'auth-service', 'financial-service', 'simulation-service', 'notification-service', 'ai', 'web'),

    # down 전용. 볼륨까지 삭제한다.
    [switch]$Clean
)

$ErrorActionPreference = 'Stop'

$Root    = Split-Path -Parent $PSScriptRoot
$Compose = Join-Path $Root 'docker-compose.local.yml'
$LogDir  = Join-Path $Root 'logs'
$PidFile = Join-Path $LogDir 'dev-pids.txt'

# 백그라운드 앱에 물려줄 빈 stdin.
#
# Start-Process 로 stdout/stderr 만 돌리면 자식은 부모 콘솔의 stdin 을 그대로 물려받는다.
# Vite dev server 가 그것을 raw mode 로 잡아("press h + enter to show help")
# up 이 끝난 뒤 터미널에 아무것도 입력할 수 없게 된다 (2026-09-02 실측).
# 빈 파일을 주면 즉시 EOF 라 아무도 콘솔을 건드리지 않는다.
$NullInput = Join-Path $LogDir 'dev-stdin-null'

$InfraContainers = @('apseogage-postgres', 'apseogage-redis', 'apseogage-kafka', 'apseogage-minio')

# down 이 포트만 보고 아무 프로세스나 죽이면 안 된다.
# 8080 을 EC2 로 가는 ssh 터널이 쓰고 있을 수도 있다 (2026-09-02 실측).
# 우리가 띄우는 런타임의 프로세스명일 때만 종료한다.
$AppProcessNames = @('java', 'node', 'npm', 'uv', 'uvicorn', 'python', 'pythonw')

# Port 기본값은 docker-compose.local.yml · application-*.yml 과 같다.
# .env 에서 EDGE_PORT 등을 바꿨으면 Get-AppPort 가 그 값을 쓴다.
$Apps = @(
    @{ Name = 'gateway-api';          Kind = 'gradle'; Port = 8080; PortVar = 'EDGE_PORT';        Health = '/actuator/health' }
    @{ Name = 'auth-service';         Kind = 'gradle'; Port = 8084; PortVar = 'AUTH_PORT';        Health = '/actuator/health' }
    @{ Name = 'financial-service';    Kind = 'gradle'; Port = 8081; PortVar = 'FINANCIAL_PORT';    Health = '/actuator/health' }
    # simulation-service 는 로컬에서도 Server A(worker+api) 로 띄운다.
    # InternalSimulationJobController 는 @Profile("api") 라 'local' 만으로는 등록되지 않는다
    # (NFR-009 — Server B 가 Gateway 를 우회하는 두 번째 진입점이 되지 않게 하는 방어선).
    # docker-compose.local.yml 의 simulation-a 와 같은 조합(worker,api)을 맞춘다.
    @{ Name = 'simulation-service';     Kind = 'gradle'; Port = 8082; PortVar = 'SIMULATION_PORT';     Health = '/actuator/health'; Profiles = 'local,worker,api' }
    @{ Name = 'notification-service'; Kind = 'gradle'; Port = 8083; PortVar = 'NOTIFICATION_PORT'; Health = '/actuator/health' }
    @{ Name = 'ai';                   Kind = 'ai';     Port = 8000; PortVar = 'AI_PORT';           Health = '/health' }
    @{ Name = 'web';                  Kind = 'web';    Port = 5173; PortVar = $null;               Health = '/' }
)

function Write-Step { param($Message) Write-Host "`n== $Message" -ForegroundColor Cyan }
function Write-Ok   { param($Message) Write-Host "   OK  $Message" -ForegroundColor Green }
function Write-Info { param($Message) Write-Host "   ..  $Message" -ForegroundColor DarkGray }
function Write-Warn { param($Message) Write-Host "   !!  $Message" -ForegroundColor Yellow }

# 네이티브 명령(docker · npm · uv)의 stderr 는 PS 5.1 에서 ErrorRecord 로 감싸진다.
# docker compose 는 진행 상황을 stderr 로 쓰기 때문에, 호출자가
# `.\scripts\dev.ps1 up 2>&1 | Tee-Object log.txt` 처럼 리다이렉트하면
# ErrorActionPreference='Stop' 아래서 "Network ... Creating" 한 줄이 그대로 예외가 된다.
# 네이티브 호출은 전부 여기를 거치고, 성공 여부는 종료 코드로만 판정한다.
function Invoke-Native {
    param(
        [Parameter(Mandatory)][scriptblock]$Command,
        [string]$FailMessage
    )
    $ErrorActionPreference = 'Continue'
    & $Command
    if ($LASTEXITCODE -ne 0 -and $FailMessage) { throw $FailMessage }
}

function Assert-Docker {
    Invoke-Native { docker info 2>&1 | Out-Null }
    if ($LASTEXITCODE -ne 0) {
        throw "Docker 에 연결할 수 없습니다. Docker Desktop 을 켜고 다시 실행하세요."
    }
}

# Spring Boot 는 .env 를 자동으로 읽지 않는다. 프로세스 환경변수로 올린다.
function Import-DotEnv {
    $envPath = Join-Path $Root '.env'

    if (-not (Test-Path $envPath)) {
        Copy-Item (Join-Path $Root '.env.example') $envPath
        throw ".env 가 없어서 .env.example 에서 만들었습니다. DB 비밀번호 4개를 채운 뒤 다시 실행하세요: $envPath"
    }

    foreach ($line in Get-Content $envPath) {
        if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)$') {
            [Environment]::SetEnvironmentVariable($matches[1], $matches[2].Trim(), 'Process')
        }
    }

    # .env 의 SPRING_PROFILES_ACTIVE 는 docker 다 — 컨테이너용이라 DB 호스트를 'postgres' 로 본다.
    # 호스트에서 실행할 때는 localhost 를 보는 local 이어야 한다 (application-local.yml).
    # .env 를 읽은 "뒤에" 덮어써야 한다.
    $env:SPRING_PROFILES_ACTIVE = 'local'

    $missing = @()
    foreach ($key in 'AUTH_DB_PASSWORD', 'FINANCIAL_DB_PASSWORD', 'SIMULATION_DB_PASSWORD', 'NOTIFICATION_DB_PASSWORD') {
        if (-not [Environment]::GetEnvironmentVariable($key, 'Process')) { $missing += $key }
    }
    if ($missing.Count -gt 0) {
        throw ".env 에 값이 비어 있습니다: $($missing -join ', ')`n   빈 값으로 두면 나중에 'password authentication failed' 로 나타납니다."
    }

    Set-JwtKeyIfMissing
    Set-CiHashSecretIfMissing
}

# .env 의 KEY= 줄을 값으로 바꾼다. 그 줄이 없으면 끝에 붙인다.
function Set-DotEnvValue {
    param($Key, $Value)

    $envPath = Join-Path $Root '.env'
    $lines = Get-Content $envPath
    if ($lines -match "^$Key=") {
        # 값에 정규식 특수문자가 있을 수 있으므로 치환 대상만 패턴으로 쓴다.
        $lines = $lines | ForEach-Object {
            if ($_ -match "^$Key=") { "$Key=$Value" } else { $_ }
        }
        Set-Content -Path $envPath -Value $lines -Encoding utf8
    }
    else {
        Add-Content -Path $envPath -Value "$Key=$Value" -Encoding utf8
    }
}

# openssl 을 찾는다.
#
# PowerShell 의 PATH 에는 없는 경우가 많지만 Git for Windows 가 번들로 갖고 있다
# (C:\Program Files\Git\usr\bin\openssl.exe). 그것까지 찾아야 Windows 에서 막히지 않는다.
function Resolve-OpenSsl {
    $onPath = (Get-Command openssl -ErrorAction SilentlyContinue).Source
    if ($onPath) { return $onPath }

    $git = (Get-Command git -ErrorAction SilentlyContinue).Source
    if ($git) {
        # git.exe 는 <Git>\cmd 에 있고 openssl 은 <Git>\usr\bin 에 있다.
        $bundled = Join-Path (Split-Path (Split-Path $git)) 'usr\bin\openssl.exe'
        if (Test-Path $bundled) { return $bundled }
    }
    return $null
}

# JWT 키가 없으면 로컬 전용 RS256 키페어를 만들어 .env 에 넣는다.
#
# auth-service 는 키가 없으면 기동을 거부한다 (JwtConfiguration). 운영에서는 그게 맞지만
# 로컬에서 그 때문에 스택이 안 뜨면 원인을 찾기 어렵다 — auth 가 unhealthy 면
# gateway 도 depends_on 으로 함께 막힌다.
#
# 저장소에는 키를 두지 않는다 (CLAUDE.md §9, .gitignore 의 *.pem). 여기서 만들어
# .env 에만 남기며 .env 는 커밋하지 않는다. 이미 값이 있으면 건드리지 않는다.
function Set-JwtKeyIfMissing {
    $priv = [Environment]::GetEnvironmentVariable('JWT_PRIVATE_KEY_BASE64', 'Process')
    $pub = [Environment]::GetEnvironmentVariable('JWT_PUBLIC_KEY_BASE64', 'Process')
    if ($priv -and $pub) { return }

    $openssl = Resolve-OpenSsl
    if (-not $openssl) {
        throw "JWT 키가 .env 에 없고 openssl 도 찾을 수 없습니다.`n   키를 직접 만들어 .env 의 JWT_PRIVATE_KEY_BASE64 · JWT_PUBLIC_KEY_BASE64 에 넣으세요.`n   명령은 .env.example 의 '인증' 항목에 있습니다."
    }

    Write-Step 'JWT 키 생성 (로컬 전용, .env 에만 저장)'

    $dir = Join-Path ([System.IO.Path]::GetTempPath()) "apseogage-jwt-$([guid]::NewGuid().ToString('N'))"
    New-Item -ItemType Directory -Path $dir | Out-Null
    try {
        $keyFile = Join-Path $dir 'jwt.pem'
        $pubFile = Join-Path $dir 'jwt.pub'

        # openssl 은 진행 상황을 stderr 로 쓴다. PS 5.1 에서 그것을 리다이렉트하면
        # ErrorRecord 로 감싸져 종료 코드가 0 이어도 예외가 된다 — Invoke-Native 를 쓴다.
        Invoke-Native `
            { & $openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out $keyFile } `
            'RSA 키 생성에 실패했습니다.'
        Invoke-Native { & $openssl rsa -in $keyFile -pubout -out $pubFile } '공개키 추출에 실패했습니다.'

        $privValue = (& $openssl base64 -A -in $keyFile)
        $pubValue = (& $openssl base64 -A -in $pubFile)

        Set-DotEnvValue -Key 'JWT_PRIVATE_KEY_BASE64' -Value $privValue
        Set-DotEnvValue -Key 'JWT_PUBLIC_KEY_BASE64' -Value $pubValue
        [Environment]::SetEnvironmentVariable('JWT_PRIVATE_KEY_BASE64', $privValue, 'Process')
        [Environment]::SetEnvironmentVariable('JWT_PUBLIC_KEY_BASE64', $pubValue, 'Process')
    }
    finally {
        Remove-Item -Recurse -Force $dir -ErrorAction SilentlyContinue
    }

    Write-Ok 'RS256 키페어를 .env 에 넣었습니다 — 이 키는 로컬 전용이며 운영 키가 아닙니다'
}

# CI 보호 키 (AUTH-09 · NFR-032). 비어 있으면 본인인증 검증이 502 라 로컬에서 그 경로를
# 아예 밟을 수 없다. JWT 키와 같은 이유로 여기서 만들어 .env 에만 남긴다.
# 운영에서는 절대 자동 생성하지 않는다 — 바꾸면 저장된 CI 비교값이 전부 무효가 된다.
function Set-CiHashSecretIfMissing {
    $secret = [Environment]::GetEnvironmentVariable('CI_HASH_SECRET', 'Process')
    if ($secret) { return }

    $openssl = Resolve-OpenSsl
    if (-not $openssl) {
        throw "CI_HASH_SECRET 이 .env 에 없고 openssl 도 찾을 수 없습니다.`n   32바이트 이상 난수를 만들어 .env 의 CI_HASH_SECRET 에 넣으세요."
    }

    Write-Step 'CI 보호 키 생성 (로컬 전용, .env 에만 저장)'
    $value = (& $openssl rand -base64 48)
    Set-DotEnvValue -Key 'CI_HASH_SECRET' -Value $value
    [Environment]::SetEnvironmentVariable('CI_HASH_SECRET', $value, 'Process')
    Write-Ok 'CI_HASH_SECRET 을 .env 에 넣었습니다 — 로컬 전용이며 운영 값이 아닙니다'
}

# down / status 는 .env 가 깨져 있어도 동작해야 한다.
function Import-DotEnvQuietly {
    try { Import-DotEnv } catch { Write-Info ".env 를 읽지 못해 기본 포트로 진행합니다" }
}

function Get-AppPort {
    param($App)
    if ($App.PortVar) {
        $fromEnv = [Environment]::GetEnvironmentVariable($App.PortVar, 'Process')
        if ($fromEnv -match '^\d+$') { return [int]$fromEnv }
    }
    return $App.Port
}

function Wait-InfraHealthy {
    param([int]$TimeoutSec = 180)

    $ErrorActionPreference = 'Continue'
    $deadline = (Get-Date).AddSeconds($TimeoutSec)

    while ($true) {
        $states  = @(docker inspect --format '{{.Name}}={{.State.Health.Status}}' $InfraContainers)
        $pending = @($states | Where-Object { $_ -notmatch '=healthy$' })

        if ($LASTEXITCODE -eq 0 -and $pending.Count -eq 0) {
            Write-Ok "인프라 4개 healthy"
            return
        }
        if ((Get-Date) -gt $deadline) {
            throw "인프라가 ${TimeoutSec}초 안에 healthy 가 되지 않았습니다: $($pending -join ' ')`n   docker compose -f docker-compose.local.yml logs 로 확인하세요."
        }

        Write-Info "대기 중: $($pending -join ' ')"
        Start-Sleep -Seconds 3
    }
}

# auto.create.topics.enable=false 라 토픽은 명시적으로 만들어야 한다.
# create-topics.sh 가 멱등해서 매번 돌려도 된다 — 이미 있으면 건너뛴다.
#
# PowerShell 에서 `docker exec -i kafka bash < script` 로 파이프하면 BOM 이 붙어
# shebang 이 깨진다(`bash: #!/usr/bin/env: No such file or directory`). docker cp 로 넣는다.
function New-KafkaTopic {
    $src = Join-Path $Root 'infra\kafka\create-topics.sh'

    Invoke-Native { docker cp $src 'apseogage-kafka:/tmp/create-topics.sh' } "create-topics.sh 를 컨테이너로 복사하지 못했습니다."
    Invoke-Native { docker exec apseogage-kafka bash /tmp/create-topics.sh } "Kafka 토픽 생성에 실패했습니다."
}

function Get-PortOwner {
    param([int]$Port)
    try {
        $conns = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction Stop
    } catch {
        return @()
    }

    $owners = @()
    foreach ($ownerId in @($conns | Select-Object -ExpandProperty OwningProcess -Unique)) {
        $proc = Get-Process -Id $ownerId -ErrorAction SilentlyContinue
        if ($proc) {
            $owners += [pscustomobject]@{ Id = $ownerId; Name = $proc.ProcessName }
            continue
        }

        # 소유자로 보고된 PID 가 이미 죽었다.
        # uvicorn --reload 는 부모가 리스닝 소켓을 만들고 자식에게 핸들을 물려준다.
        # 부모만 죽으면 자식이 소켓을 쥔 채 남고, Windows 는 죽은 부모를 계속 소유자로 보고한다.
        # 실제로 살아 있는 자식을 찾아 그것을 정리 대상으로 삼는다 (2026-09-02 실측).
        $orphans = @(Get-CimInstance Win32_Process -Filter "ParentProcessId=$ownerId" -ErrorAction SilentlyContinue)
        foreach ($orphan in $orphans) {
            $owners += [pscustomobject]@{
                Id   = [int]$orphan.ProcessId
                Name = [System.IO.Path]::GetFileNameWithoutExtension($orphan.Name)
            }
        }
        if ($orphans.Count -eq 0) {
            $owners += [pscustomobject]@{ Id = $ownerId; Name = 'unknown' }
        }
    }

    # 쉼표를 지우지 않는다.
    # `return $owners` 는 원소가 1개일 때 배열을 풀어 PSCustomObject 스칼라를 돌려준다.
    # PSCustomObject 에는 Count 속성이 없어 호출부의 `.Count -gt 0` 이 조용히 false 가 되고,
    # 포트가 실제로 점유돼 있는데 status 가 비어 있다고 보고한다 (2026-09-02 실측).
    return , $owners
}

# Gradle 데몬 · uvicorn reload · npm 은 모두 자식 프로세스를 만든다.
# 부모만 죽이면 자식이 포트를 쥔 채 남는다. /T 로 트리째 정리한다.
function Stop-ProcessTree {
    param([int]$Id)
    $ErrorActionPreference = 'Continue'
    taskkill /F /T /PID $Id 2>&1 | Out-Null
}

function Start-App {
    param($App)

    $name = $App.Name
    $out  = Join-Path $LogDir "$name.log"
    $err  = Join-Path $LogDir "$name.err.log"

    switch ($App.Kind) {
        'gradle' {
            $file    = Join-Path $Root 'gradlew.bat'
            $argList = @('--console=plain', ":${name}:bootRun")
            $work    = $Root
        }
        'ai' {
            $file    = 'uv'
            $argList = @('run', 'uvicorn', 'app.main:app', '--host', '127.0.0.1', '--port', "$(Get-AppPort $App)", '--reload')
            $work    = Join-Path $Root 'ai\ai-service'
        }
        'web' {
            $file    = 'npm.cmd'
            $argList = @('run', 'dev')
            $work    = Join-Path $Root 'frontend'
        }
    }

    # 일부 앱(simulation-service)은 공통 'local' 과 다른 프로파일 조합이 필요하다.
    # Start-Process 는 호출 시점의 $env 를 스냅샷으로 물려받으므로, 이 호출 동안만
    # 바꿨다가 되돌리면 다른 앱에는 영향이 없다.
    $prevProfiles = $env:SPRING_PROFILES_ACTIVE
    if ($App.Profiles) { $env:SPRING_PROFILES_ACTIVE = $App.Profiles }
    try {
        $proc = Start-Process -FilePath $file -ArgumentList $argList -WorkingDirectory $work `
                              -RedirectStandardOutput $out -RedirectStandardError $err `
                              -RedirectStandardInput $NullInput `
                              -WindowStyle Hidden -PassThru
    } finally {
        $env:SPRING_PROFILES_ACTIVE = $prevProfiles
    }

    "$name`t$($proc.Id)" | Add-Content -Path $PidFile -Encoding UTF8
    Write-Info "$name 시작 (PID $($proc.Id)) -> logs\$name.log"
}

function Install-AppDependency {
    param($Selected)

    if ($Selected | Where-Object { $_.Kind -eq 'web' }) {
        if (-not (Test-Path (Join-Path $Root 'frontend\node_modules'))) {
            Write-Info "frontend 의존성 설치 (npm ci) — 처음 한 번만 걸립니다"
            Push-Location (Join-Path $Root 'frontend')
            try { Invoke-Native { npm ci } "npm ci 실패" } finally { Pop-Location }
        }
    }
    if ($Selected | Where-Object { $_.Kind -eq 'ai' }) {
        if (-not (Test-Path (Join-Path $Root 'ai\ai-service\.venv'))) {
            Write-Info "ai-service 의존성 설치 (uv sync)"
            Push-Location (Join-Path $Root 'ai\ai-service')
            try { Invoke-Native { uv sync } "uv sync 실패" } finally { Pop-Location }
        }
    }
}

function Wait-AppHealthy {
    param($Selected, [int]$TimeoutSec = 240)

    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    $left = [System.Collections.Generic.List[object]]::new()
    $Selected | ForEach-Object { $left.Add($_) }

    while ($left.Count -gt 0 -and (Get-Date) -lt $deadline) {
        foreach ($app in @($left)) {
            $url = "http://localhost:$(Get-AppPort $app)$($app.Health)"
            try {
                $null = Invoke-WebRequest -Uri $url -TimeoutSec 3 -UseBasicParsing
                Write-Ok "$($app.Name)  $url"
                $left.Remove($app) | Out-Null
            } catch { }
        }
        if ($left.Count -gt 0) { Start-Sleep -Seconds 5 }
    }

    foreach ($app in $left) {
        Write-Warn "$($app.Name) 이 아직 응답하지 않습니다 - logs\$($app.Name).err.log 를 확인하세요"
    }
    return ($left.Count -eq 0)
}

function Invoke-Up {
    Assert-Docker
    Import-DotEnv
    New-Item -ItemType Directory -Force -Path $LogDir | Out-Null
    # -Force 를 파일에 쓰지 않는다. 이미 있으면 내용을 지우는데, 어차피 비어 있어야 하지만
    # 습관이 다른 파일로 번지면 로그를 날린다. 없을 때만 만든다.
    if (-not (Test-Path $NullInput)) { New-Item -ItemType File -Path $NullInput | Out-Null }

    Write-Step "인프라 기동 (PostgreSQL · Redis · Kafka · MinIO)"
    Invoke-Native { docker compose -f $Compose up -d } "docker compose up 실패"

    Write-Step "healthy 대기"
    Wait-InfraHealthy

    Write-Step "Kafka 토픽 확인/생성"
    New-KafkaTopic

    if ($InfraOnly) {
        Write-Step "인프라만 띄웠습니다"
        Write-Host "   앱은 IDE 에서 SPRING_PROFILES_ACTIVE=local 로 실행하세요." -ForegroundColor DarkGray
        return
    }

    $selected = @($Apps | Where-Object { $Services -contains $_.Name })

    # 이미 떠 있는 포트에 다시 띄우면 앱이 조용히 죽고 로그에만 남는다. 먼저 막는다.
    $busy = @()
    foreach ($app in $selected) {
        $port = Get-AppPort $app
        foreach ($owner in Get-PortOwner $port) {
            $busy += "$($app.Name)($port <- $($owner.Name) PID $($owner.Id))"
        }
    }
    if ($busy.Count -gt 0) {
        throw "이미 사용 중인 포트가 있습니다: $($busy -join ', ')`n   우리 앱이면 .\scripts\dev.ps1 down 으로 정리하세요.`n   다른 프로그램(ssh 터널 등)이면 그것을 끄거나 .env 에서 포트를 바꾸세요."
    }

    Install-AppDependency $selected

    Write-Step "앱 기동 ($($selected.Count)개)"
    $jvmCount = @($selected | Where-Object { $_.Kind -eq 'gradle' }).Count
    if ($jvmCount -ge 3) {
        Write-Warn "JVM $jvmCount 개를 동시에 띄웁니다. 담당 서비스만 띄우려면 -Services 를 쓰세요."
    }

    Remove-Item $PidFile -ErrorAction SilentlyContinue
    foreach ($app in $selected) { Start-App $app }

    Write-Step "기동 확인 (최대 4분 — Gradle 첫 빌드가 오래 걸립니다)"
    $allUp = Wait-AppHealthy $selected

    Write-Step "완료"
    foreach ($app in $selected) {
        Write-Host ("   {0,-22} http://localhost:{1}" -f $app.Name, (Get-AppPort $app))
    }
    Write-Host "   로그 보기 : Get-Content logs\gateway-api.log -Wait" -ForegroundColor DarkGray
    Write-Host "   종료      : .\scripts\dev.ps1 down" -ForegroundColor DarkGray

    if (-not $allUp) { exit 1 }
}

function Invoke-Down {
    Write-Step "앱 종료"
    Import-DotEnvQuietly

    # PID 파일만으로는 부족하다. gradlew.bat 은 Gradle 데몬을 거쳐 앱 JVM 을 따로 fork 하므로
    # 우리가 띄운 프로세스를 죽여도 앱은 포트를 잡은 채 살아남는다. 포트 기준으로도 정리한다.
    $killed = 0

    if (Test-Path $PidFile) {
        foreach ($line in Get-Content $PidFile) {
            $parts = $line -split "`t"
            if ($parts.Count -lt 2) { continue }
            $proc = Get-Process -Id ([int]$parts[1]) -ErrorAction SilentlyContinue
            if ($proc) { Stop-ProcessTree $proc.Id; $killed++ }
        }
        Remove-Item $PidFile -ErrorAction SilentlyContinue
    }

    foreach ($app in $Apps) {
        $port = Get-AppPort $app
        foreach ($owner in Get-PortOwner $port) {
            if ($AppProcessNames -notcontains $owner.Name) {
                Write-Warn "$port 는 $($owner.Name) (PID $($owner.Id)) 가 쓰고 있습니다 — 우리 앱이 아니라 건드리지 않습니다"
                continue
            }
            Write-Info "$($app.Name) 종료 (PID $($owner.Id) / $($owner.Name))"
            Stop-ProcessTree $owner.Id
            $killed++
        }
    }
    Write-Ok "$killed 개 프로세스 종료"

    Write-Step "컨테이너 중지"
    if ($Clean) {
        Write-Warn "-Clean: 볼륨까지 삭제합니다. DB 데이터 · Kafka 토픽 · MinIO 버킷이 사라집니다."
        Invoke-Native { docker compose -f $Compose down -v }
    } else {
        Invoke-Native { docker compose -f $Compose down }
    }
    Write-Ok "완료"
}

function Invoke-Status {
    Import-DotEnvQuietly

    Write-Step "컨테이너"
    Invoke-Native { docker compose -f $Compose ps }

    Write-Step "앱 포트"
    foreach ($app in $Apps) {
        $owners = Get-PortOwner (Get-AppPort $app)
        $state = if ($owners.Count -gt 0) {
            ($owners | ForEach-Object { "LISTEN $($_.Name) (PID $($_.Id))" }) -join ', '
        } else { '-' }
        Write-Host ("   {0,-22} {1,-6} {2}" -f $app.Name, (Get-AppPort $app), $state)
    }
}

try {
    switch ($Command) {
        'up'     { Invoke-Up }
        'down'   { Invoke-Down }
        'status' { Invoke-Status }
    }
} catch {
    Write-Host "`n실패: $($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
