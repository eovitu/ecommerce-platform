param(
    [ValidateSet('up', 'down', 'status', 'logs', 'test', 'smoke', 'race', 'failures', 'events', 'redis', 'lock', 'cache', 'search', 'replay', 'reset')]
    [string]$Command = 'up',
    [Alias('Service')]
    [string]$Target
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8
Set-Location $PSScriptRoot
# Vale mais que o .env, para um .env de fase anterior também subir a busca.
if (-not $env:COMPOSE_PROFILES) { $env:COMPOSE_PROFILES = 'essencial,busca' }

function New-Password {
    $bytes = New-Object byte[] 18
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    $random.GetBytes($bytes)
    # O sufixo garante os grupos exigidos pela regra de senha.
    ([Convert]::ToBase64String($bytes) -replace '[+/=]', 'x') + 'A1!'
}

function Write-Text([string]$Path, [string]$Text) {
    [IO.File]::WriteAllText((Join-Path $PSScriptRoot $Path), $Text, (New-Object Text.UTF8Encoding $false))
}

function Initialize-Secrets {
    if (-not (Test-Path '.env')) {
        $lines = Get-Content '.env.example' -Encoding UTF8 | Select-Object -Skip 1 | ForEach-Object {
            if ($_ -match '^(\w*PASSWORD)=$') { "$($Matches[1])=$(New-Password)" } else { $_ }
        }
        Write-Text '.env' (($lines -join "`n") + "`n")
        Write-Host 'Criei o .env com senhas aleatórias.'
    }
    # Um .env copiado à mão ou de uma fase anterior ganha só as senhas que faltam.
    $current = Get-Content '.env' -Raw -Encoding UTF8
    foreach ($line in Get-Content '.env.example' -Encoding UTF8) {
        if ($line -notmatch '^(\w*PASSWORD)=$') { continue }
        $name = $Matches[1]
        if ($current -notmatch "(?m)^$name=[ \t]*[^\s]") {
            $current = ($current -replace "(?m)^$name=[ \t]*\r?\n?", '').TrimEnd() + "`n$name=$(New-Password)`n"
            Write-Text '.env' $current
        }
    }
    if (-not (Test-Path '.secrets/jwt-private.pem')) {
        New-Item -ItemType Directory -Force '.secrets' | Out-Null
        if ($PSVersionTable.PSVersion.Major -ge 7) {
            $key = [Security.Cryptography.RSA]::Create(2048).ExportPkcs8PrivateKey()
        } else {
            $rsa = New-Object Security.Cryptography.RSACng 2048
            $key = $rsa.Key.Export([Security.Cryptography.CngKeyBlobFormat]::Pkcs8PrivateBlob)
        }
        $body = [Convert]::ToBase64String($key, 'InsertLineBreaks') -replace "`r", ''
        Write-Text '.secrets/jwt-private.pem' "-----BEGIN PRIVATE KEY-----`n$body`n-----END PRIVATE KEY-----`n"
        Write-Host 'Criei a chave que assina os tokens.'
    }
    Protect-Secrets
}

# Sem isto, valem as permissões da pasta de cima, que pode estar aberta a outras contas da máquina.
function Protect-Secrets {
    if ($env:OS -eq 'Windows_NT') {
        $me = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
        icacls .env /inheritance:r /grant:r "*${me}:F" '*S-1-5-18:F' '*S-1-5-32-544:F' /q | Out-Null
        Assert-LastExit 'Não consegui restringir o acesso ao .env.'
        icacls .secrets /inheritance:r /grant:r "*${me}:(OI)(CI)F" '*S-1-5-18:(OI)(CI)F' '*S-1-5-32-544:(OI)(CI)F' /q | Out-Null
        Assert-LastExit 'Não consegui restringir o acesso à pasta .secrets.'
    } else {
        # A chave em si continua legível para o usuário do contêiner; quem fecha o acesso é a pasta.
        chmod 600 .env
        chmod 700 .secrets
    }
}

function Assert-LastExit([string]$Message) {
    if ($LASTEXITCODE -ne 0) { throw $Message }
}

switch ($Command) {
    'up' {
        Initialize-Secrets
        docker compose build
        Assert-LastExit 'A construção das imagens falhou.'
        docker compose up -d --wait --wait-timeout 240
        Assert-LastExit 'Algum serviço não ficou pronto. Veja: ./dev.ps1 logs'
        docker compose run --rm --no-deps -T connectors
        Assert-LastExit 'O Debezium não ficou pronto. Veja: ./dev.ps1 logs connect'
        docker compose ps
        Write-Host "`nLoja: http://localhost:3000"
        Write-Host 'Painel: http://localhost:3000/admin'
        Write-Host 'API: http://localhost:8080/api/v1/status'
        Write-Host 'As contas de administrador e de cliente estão no .env.'
    }
    'down' { docker compose down }
    'status' { docker compose ps; docker stats --no-stream $(docker compose ps -q) }
    'logs' { if ($Target) { docker compose logs --tail 200 $Target } else { docker compose logs --tail 80 } }
    'test' { if ($env:OS -eq 'Windows_NT') { ./mvnw.cmd -B verify } else { sh ./mvnw -B verify }; Assert-LastExit 'Há testes falhando.' }
    'smoke' { node tests/smoke/smoke.mjs; Assert-LastExit 'O teste de ponta a ponta falhou.' }
    'race' {
        # Reserva curta e duas instâncias só durante a prova.
        $env:ORDERS_RESERVATION_DURATION = '20s'
        try {
            docker compose up -d --wait --scale order=2 order
            Assert-LastExit 'O order não subiu com duas instâncias.'
            # Só o que a prova usa, e pelo ambiente, para a senha não aparecer na linha de comando.
            foreach ($line in Get-Content '.env' -Encoding UTF8) {
                if ($line -match '^(ADMIN_\w+)=(.*)$') { Set-Item "Env:$($Matches[1])" $Matches[2] }
            }
            docker run --rm --network "$(if ($env:COMPOSE_PROJECT_NAME) { $env:COMPOSE_PROJECT_NAME } else { 'ecommerce-platform' })_apps" -e ADMIN_EMAIL -e ADMIN_PASSWORD -v "${PSScriptRoot}/tests:/tests:ro" node:24-alpine node /tests/concurrency/last-unit.mjs
            $result = $LASTEXITCODE
        } finally {
            Remove-Item Env:ORDERS_RESERVATION_DURATION, Env:ADMIN_EMAIL, Env:ADMIN_PASSWORD -ErrorAction SilentlyContinue
            docker compose up -d --wait --scale order=1 order
        }
        if ($result -ne 0) { throw 'A prova de concorrência falhou.' }
    }
    'failures' { node tests/failures/service-down.mjs; Assert-LastExit 'A prova de falhas não terminou.' }
    'events' { node tests/events/prove.mjs $(if ($Target) { $Target }); Assert-LastExit 'A prova de eventos falhou.' }
    'redis' { node tests/redis/prove.mjs $(if ($Target) { $Target }); Assert-LastExit 'A prova do Redis falhou.' }
    'search' { node tests/search/prove.mjs $(if ($Target) { $Target }); Assert-LastExit 'A prova da busca falhou.' }
    { $_ -in 'lock', 'cache' } { node tests/load/compare.mjs $Command; Assert-LastExit 'A medição não terminou.' }
    'replay' {
        if ($Target -notmatch '\.(order|catalog|search)\.dlt$') { throw 'Informe o dead letter topic, por exemplo: ./dev.ps1 replay catalog.product.v1.order.dlt' }
        docker compose run --rm --no-deps --entrypoint java $Matches[1] -cp 'app.jar:lib/*' com.ecommerce.platform.events.DltReplay $Target
        Assert-LastExit 'O reenvio falhou.'
    }
    'reset' {
        $answer = Read-Host 'Isto apaga todos os dados locais do projeto. Digite APAGAR para continuar'
        if ($answer -ceq 'APAGAR') { docker compose down --volumes }
    }
}
