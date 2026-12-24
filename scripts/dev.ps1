# Levanta el entorno de desarrollo de Mananta web en Windows (equivalente a scripts/dev.sh).
# Requiere PowerShell 7+, Docker Desktop y git. Ver docs/DESARROLLO.md.
#
#   pwsh scripts/dev.ps1            levanta (o actualiza) el entorno y espera a que esté sano
#   pwsh scripts/dev.ps1 -Parar     para los contenedores sin borrar datos
#   pwsh scripts/dev.ps1 -Borrar    borra contenedores y volúmenes (bases, ficheros y siembra)
param([switch]$Parar, [switch]$Borrar)
$ErrorActionPreference = 'Stop'

$Raiz = Resolve-Path (Join-Path $PSScriptRoot '..')
Set-Location $Raiz
$Compose = @('compose', '--env-file', '.env', '-f', 'deploy/dev/compose.yaml')

foreach ($cmd in 'docker', 'git') {
  if (-not (Get-Command $cmd -ErrorAction SilentlyContinue)) { throw "Falta $cmd." }
}
docker compose version *> $null
if ($LASTEXITCODE -ne 0) { throw "Falta Docker Compose v2 ('docker compose')." }

if ($Parar) { docker @Compose stop; exit $LASTEXITCODE }
if ($Borrar) { docker @Compose down -v --remove-orphans; Write-Host 'Entorno borrado.'; exit $LASTEXITCODE }

# 1. auth-server en el commit fijado por el submódulo.
if (-not (Test-Path 'externo/auth-server/deploy/dev/semilla.mjs')) {
  Write-Host 'Descargando auth-server (submódulo)...'
  git submodule update --init externo/auth-server
  if ($LASTEXITCODE -ne 0) { throw 'No se pudo descargar el submódulo.' }
}

# 2. .env con credenciales de desarrollo: solo se rellenan las que falten o estén vacías.
function Aleatorio { [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24)).ToLower() }
if (-not (Test-Path '.env')) { Copy-Item '.env.example' '.env'; Write-Host 'Creado .env a partir de .env.example.' }
function Leer([string]$Nombre) {
  $linea = Get-Content '.env' | Where-Object { $_ -match "^$Nombre=" } | Select-Object -Last 1
  if ($linea) { return $linea.Substring($Nombre.Length + 1) } else { return '' }
}
function Asegurar([string]$Nombre, [string]$Valor) {
  if (Leer $Nombre) { return }
  $lineas = @(Get-Content '.env')
  if ($lineas -match "^$Nombre=") {
    $lineas = $lineas | ForEach-Object { if ($_ -match "^$Nombre=") { "$Nombre=$Valor" } else { $_ } }
  } else { $lineas += "$Nombre=$Valor" }
  # LF y sin BOM: docker compose y los scripts bash leen el mismo fichero.
  [IO.File]::WriteAllText((Join-Path $Raiz '.env'), (($lineas -join "`n") + "`n"))
}
Asegurar 'MANANTA_DB_PASSWORD' 'mananta-dev-only'
Asegurar 'AUTH_DB_PASSWORD' "auth-$(Aleatorio)"
Asegurar 'MANANTA_S3_ACCESS_KEY' 'mananta-dev'
Asegurar 'MANANTA_S3_SECRET_KEY' "s3-$(Aleatorio)"
function Clave32 { [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)) }
Asegurar 'MANANTA_CLAVES_CIFRADO' "v1=$(Clave32)"
Asegurar 'MANANTA_CLAVE_CIFRADO_ACTIVA' 'v1'
Asegurar 'MANANTA_CLAVE_HUELLA' (Clave32)
Asegurar 'DEV_USERS_PASSWORD' "Dev-$(Aleatorio)-A1!"
Asegurar 'DEV_CLIENT_SECRET' "dev-$(Aleatorio)"
Asegurar 'MANANTA_AUTH_CLIENT_SECRET' (Leer 'DEV_CLIENT_SECRET')
Asegurar 'MANANTA_AUTH_MAQUINA_SECRET' (Leer 'DEV_CLIENT_SECRET')
$AuthPort = if (Leer 'AUTH_PORT') { Leer 'AUTH_PORT' } else { '9000' }

# 3. Arranque. auth-server se compila la primera vez (varios minutos).
# Docker Hub y Maven Central limitan las descargas anónimas (HTTP 429): se reintenta con espera.
function Reintentar([string]$Desc, [string[]]$Argumentos) {
  for ($intento = 1; $intento -le 4; $intento++) {
    docker @Compose @Argumentos
    if ($LASTEXITCODE -eq 0) { return }
    if ($intento -lt 4) {
      Write-Warning "Falló $Desc (intento $intento de 4); se reintenta en $($intento * 30) s..."
      Start-Sleep -Seconds ($intento * 30)
    }
  }
  throw "$Desc ha fallado 4 veces. Si es un 429, espera unos minutos o usa 'docker login'."
}
Write-Host 'Descargando imágenes y compilando auth-server...'
Reintentar 'la descarga de imágenes' @('pull', '--quiet', '--ignore-buildable')
Reintentar 'la compilación de auth-server' @('build')
Write-Host 'Levantando contenedores...'
docker @Compose up -d --remove-orphans
if ($LASTEXITCODE -ne 0) { throw 'docker compose up ha fallado.' }

# 4. Espera activa.
function Esperar([string]$Desc, [int]$Limite, [scriptblock]$Listo) {
  Write-Host -NoNewline "Esperando $Desc"
  for ($i = 0; $i -lt $Limite; $i++) {
    try { if (& $Listo) { Write-Host ' listo'; return } } catch { }
    Write-Host -NoNewline '.'; Start-Sleep -Seconds 1
  }
  Write-Host; docker @Compose ps -a
  throw "$Desc no está listo tras ${Limite}s (mira: docker compose -f deploy/dev/compose.yaml logs)."
}
function Estado([string]$Servicio, [string]$Formato) {
  $id = docker @Compose ps -aq $Servicio
  if (-not $id) { return '' }
  return (docker inspect -f $Formato $id)
}
Esperar 'a la base de Mananta' 120 { (Estado 'mananta-db' '{{.State.Health.Status}}') -eq 'healthy' }
Esperar 'al bucket S3' 180 { (Estado 's3-init' '{{.State.Status}}:{{.State.ExitCode}}') -eq 'exited:0' }
Esperar 'a la siembra de auth-server' 120 { (Estado 'auth-seed' '{{.State.Status}}:{{.State.ExitCode}}') -eq 'exited:0' }
Esperar 'a la marca de Mananta en auth-server' 60 { (Estado 'auth-marca' '{{.State.Status}}:{{.State.ExitCode}}') -eq 'exited:0' }
Esperar 'a auth-server' 300 {
  (Invoke-WebRequest -UseBasicParsing -TimeoutSec 3 "http://localhost:$AuthPort/auth-server/.well-known/openid-configuration").StatusCode -eq 200
}

Write-Host @"

Entorno de desarrollo listo:
  auth-server   http://localhost:$AuthPort/auth-server   (emisor OIDC)
  Mailpit       http://localhost:8025          (correos enviados)
  S3            http://localhost:8333          (bucket mananta)
  PostgreSQL    localhost:5432                 (base mananta, usuario mananta)

Usuarios sintéticos (contraseña: DEV_USERS_PASSWORD de .env):
"@
docker @Compose exec -T auth-server cat /seed/usuarios.txt | Where-Object { $_ -notmatch '^#' } | ForEach-Object { "  $_" }
Write-Host "`nLa prueba de humo (scripts/dev-comprobar.sh) se ejecuta con Git Bash o WSL."
