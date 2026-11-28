# ==============================================================================
# FoodCore ERP v5.9.0 - Empaquetador Nativo Reproducible jpackage + Inno Setup
# Incluye: fat-JAR, pwa/, keystore.jks.example, scripts/, application.properties.example
# y opcionalmente MySQL 8.0 Portable recortado (-MySqlPortableDir).
# - Si Inno Setup 6 (ISCC.exe) esta instalado: genera FoodCoreERP-<version>-Setup.exe
#   con accesos directos + reglas Firewall 8080/8443/9090 en una sola elevacion UAC.
# - Genera paquete portable FoodCoreERP-<version>-windows-portable.zip cuando no hay Setup/MSI.
# ==============================================================================
param(
    [string]$MySqlPortableDir = "",
    [switch]$SkipDeb
)
$ErrorActionPreference = "Stop"

$ProjectRoot = Split-Path -Parent $PSScriptRoot
[xml]$PomXml = Get-Content (Join-Path $ProjectRoot "pom.xml") -Raw
$RawPomVersion = ([string]$PomXml.project.version).Trim()
if ([string]::IsNullOrWhiteSpace($RawPomVersion)) {
    throw "No se pudo leer <project><version> desde pom.xml."
}
$AppVersion  = ($RawPomVersion -replace '-.*$', '').Trim()
$TargetDir   = Join-Path $ProjectRoot "target"
$DistDir     = Join-Path $ProjectRoot "dist"
$JpkgInput   = Join-Path $TargetDir "jpackage-input"
$JpkgOut     = Join-Path $TargetDir "jpackage-image"

if (-not (Test-Path $DistDir)) {
    New-Item -ItemType Directory -Path $DistDir -Force | Out-Null
}
# Limpiar artefactos previos de dist/ para evitar paquetes duplicados u obsoletos
Get-ChildItem -Path $DistDir -File -ErrorAction SilentlyContinue | Where-Object {
    $_.Name -like "FoodCoreERP-*" -or $_.Name -eq "SHA256SUMS.txt"
} | Remove-Item -Force -ErrorAction SilentlyContinue

if (Test-Path $JpkgInput) {
    Remove-Item -Recurse -Force $JpkgInput
}
if (Test-Path $JpkgOut) {
    Remove-Item -Recurse -Force $JpkgOut
}
New-Item -ItemType Directory -Path $JpkgInput -Force | Out-Null
New-Item -ItemType Directory -Path $JpkgOut -Force | Out-Null

$MainJar = Join-Path $TargetDir "foodcore-erp.jar"
if (-not (Test-Path $MainJar)) {
    throw "No se encontro el artefacto $MainJar. Ejecute mvn package primero."
}
Copy-Item $MainJar -Destination (Join-Path $JpkgInput "foodcore-erp.jar") -Force

# Copiar recursos requeridos al staging (jpackage-input)
# Excluir foodcore.cer (certificado autofirmado de laboratorio) y seed_full_operational.sql
$PwaSrc = Join-Path $ProjectRoot "pwa"
if (Test-Path $PwaSrc) {
    $PwaDest = Join-Path $JpkgInput "pwa"
    Copy-Item $PwaSrc -Destination $PwaDest -Recurse -Force
    Get-ChildItem -Path $PwaDest -Recurse -Filter "*.cer" -File -ErrorAction SilentlyContinue |
        Remove-Item -Force -ErrorAction SilentlyContinue
}

$KeystoreExampleSrc = Join-Path $ProjectRoot "keystore.jks.example"
if (Test-Path $KeystoreExampleSrc) {
    Copy-Item $KeystoreExampleSrc -Destination (Join-Path $JpkgInput "keystore.jks.example") -Force
}

$AppPropsSrc = Join-Path $ProjectRoot "src\main\resources\application.properties"
if (Test-Path $AppPropsSrc) {
    Copy-Item $AppPropsSrc -Destination (Join-Path $JpkgInput "application.properties.example") -Force
}

$ExcludedScripts = @("seed_full_operational.sql")
$ScriptsSrc = Join-Path $ProjectRoot "scripts"
if (Test-Path $ScriptsSrc) {
    $ScriptsDestInput = Join-Path $JpkgInput "scripts"
    New-Item -ItemType Directory -Path $ScriptsDestInput -Force | Out-Null
    Get-ChildItem -Path $ScriptsSrc -File | Where-Object {
        ($_.Extension -in ".ps1", ".sh", ".bat", ".sql") -and ($ExcludedScripts -notcontains $_.Name)
    } | ForEach-Object {
        Copy-Item $_.FullName -Destination (Join-Path $ScriptsDestInput $_.Name) -Force
    }
}

function Copy-TrimmedMySqlPortable {
    param(
        [string]$SourceMysqlDir,
        [string]$DestMysqlDir
    )
    if (-not (Test-Path $SourceMysqlDir)) {
        throw "No existe la ruta -MySqlPortableDir: $SourceMysqlDir"
    }
    $ResolvedSrc = (Resolve-Path $SourceMysqlDir).Path
    $MysqldExe = Join-Path $ResolvedSrc "bin\mysqld.exe"
    if (-not (Test-Path $MysqldExe)) {
        throw "No se encontro bin\mysqld.exe dentro de $ResolvedSrc"
    }

    Write-Host "[mysql-portable] Empaquetando distribucion recortada desde $ResolvedSrc..."
    New-Item -ItemType Directory -Path (Join-Path $DestMysqlDir "bin") -Force | Out-Null
    Copy-Item $MysqldExe -Destination (Join-Path $DestMysqlDir "bin\mysqld.exe") -Force
    $MysqlAdminExe = Join-Path $ResolvedSrc "bin\mysqladmin.exe"
    if (Test-Path $MysqlAdminExe) {
        Copy-Item $MysqlAdminExe -Destination (Join-Path $DestMysqlDir "bin\mysqladmin.exe") -Force
    }
    Get-ChildItem -Path (Join-Path $ResolvedSrc "bin") -Filter "*.dll" -File -ErrorAction SilentlyContinue |
        ForEach-Object { Copy-Item $_.FullName -Destination (Join-Path $DestMysqlDir "bin\$($_.Name)") -Force }

    $LibSrc = Join-Path $ResolvedSrc "lib"
    if (Test-Path $LibSrc) {
        $LibDest = Join-Path $DestMysqlDir "lib"
        New-Item -ItemType Directory -Path $LibDest -Force | Out-Null
        Get-ChildItem -Path $LibSrc -Filter "*.dll" -File -ErrorAction SilentlyContinue |
            ForEach-Object { Copy-Item $_.FullName -Destination (Join-Path $LibDest $_.Name) -Force }
        $PluginSrc = Join-Path $LibSrc "plugin"
        if (Test-Path $PluginSrc) {
            $PluginDest = Join-Path $LibDest "plugin"
            New-Item -ItemType Directory -Path $PluginDest -Force | Out-Null
            Get-ChildItem -Path $PluginSrc -File -ErrorAction SilentlyContinue | Where-Object {
                $_.Extension -ne ".pdb" -and $_.Extension -ne ".lib"
            } | ForEach-Object {
                Copy-Item $_.FullName -Destination (Join-Path $PluginDest $_.Name) -Force
            }
        }
    }

    $ShareSrc = Join-Path $ResolvedSrc "share"
    if (Test-Path $ShareSrc) {
        Copy-Item $ShareSrc -Destination (Join-Path $DestMysqlDir "share") -Recurse -Force
    }
    Write-Host "[mysql-portable] MySQL 8.0 Portable recortado copiado a $DestMysqlDir"
}

function Find-InnoSetupCompiler {
    $cmd = Get-Command iscc.exe -ErrorAction SilentlyContinue
    if ($null -ne $cmd) {
        return $cmd.Source
    }
    $candidates = @(
        "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe",
        "${env:ProgramFiles}\Inno Setup 6\ISCC.exe"
    )
    foreach ($candidate in $candidates) {
        if (Test-Path $candidate) {
            return $candidate
        }
    }
    return $null
}

function Test-WixToolsetInstalled {
    if ($null -ne (Get-Command wix.exe -ErrorAction SilentlyContinue)) {
        return $true
    }
    $candle = Get-Command candle.exe -ErrorAction SilentlyContinue
    $light  = Get-Command light.exe -ErrorAction SilentlyContinue
    if ($null -ne $candle -and $null -ne $light) {
        return $true
    }
    $wixDirs = @(
        "${env:ProgramFiles(x86)}\WiX Toolset*",
        "${env:ProgramFiles}\WiX Toolset*"
    )
    foreach ($pattern in $wixDirs) {
        $matches = Get-ChildItem -Path $pattern -Directory -ErrorAction SilentlyContinue
        foreach ($dir in $matches) {
            $binDir = Join-Path $dir.FullName "bin"
            if ((Test-Path (Join-Path $binDir "candle.exe")) -and (Test-Path (Join-Path $binDir "light.exe"))) {
                return $true
            }
            if (Test-Path (Join-Path $binDir "wix.exe")) {
                return $true
            }
        }
    }
    return $false
}

$SetupExePath    = Join-Path $DistDir "FoodCoreERP-$AppVersion-Setup.exe"
$MsiPath         = Join-Path $DistDir "FoodCoreERP-$AppVersion.msi"
$PortableZipPath = Join-Path $DistDir "FoodCoreERP-$AppVersion-windows-portable.zip"
$DebPath         = Join-Path $DistDir "FoodCoreERP-$AppVersion.deb"
$ShaEntries      = @()

Write-Host "[jpackage] Generando runtime image nativa FoodCoreERP $AppVersion (app-image)..."
& jpackage --type app-image `
    --name "FoodCoreERP" `
    --app-version $AppVersion `
    --vendor "FoodCore S.A.C." `
    --input $JpkgInput `
    --main-jar "foodcore-erp.jar" `
    --main-class "com.foodcore.Launcher" `
    --dest $JpkgOut

if ($LASTEXITCODE -ne 0) {
    throw "jpackage --type app-image fallo con codigo de salida $LASTEXITCODE"
}

$AppImageDir = Join-Path $JpkgOut "FoodCoreERP"
if (-not (Test-Path $AppImageDir)) {
    throw "No se genero la imagen esperada en $AppImageDir"
}

if (Test-Path (Join-Path $JpkgInput "pwa")) {
    Copy-Item (Join-Path $JpkgInput "pwa") -Destination (Join-Path $AppImageDir "pwa") -Recurse -Force
}
if (Test-Path $KeystoreExampleSrc) {
    Copy-Item $KeystoreExampleSrc -Destination (Join-Path $AppImageDir "keystore.jks.example") -Force
}
if (Test-Path $AppPropsSrc) {
    Copy-Item $AppPropsSrc -Destination (Join-Path $AppImageDir "application.properties.example") -Force
}
$ScriptsDestImage = Join-Path $AppImageDir "scripts"
if (Test-Path (Join-Path $JpkgInput "scripts")) {
    Copy-Item (Join-Path $JpkgInput "scripts") -Destination $ScriptsDestImage -Recurse -Force
}

if (-not [string]::IsNullOrWhiteSpace($MySqlPortableDir)) {
    Copy-TrimmedMySqlPortable -SourceMysqlDir $MySqlPortableDir -DestMysqlDir (Join-Path $AppImageDir "mysql")
}

$IsccExe = Find-InnoSetupCompiler
$IssScript = Join-Path $PSScriptRoot "installer\FoodCoreERP.iss"
if ($null -ne $IsccExe -and (Test-Path $IssScript)) {
    Write-Host "[inno-setup] Compilando instalador 1-clic con reglas Firewall (8080/8443/9090)..."
    & $IsccExe "/DMyAppVersion=$AppVersion" "/DSourceDir=$AppImageDir" "/DOutputDir=$DistDir" $IssScript
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $SetupExePath)) {
        throw "ISCC.exe fallo generando $SetupExePath (codigo $LASTEXITCODE)"
    }
    $HashSetup = (Get-FileHash -Path $SetupExePath -Algorithm SHA256).Hash.ToLowerInvariant()
    $ShaEntries += "$HashSetup  FoodCoreERP-$AppVersion-Setup.exe"
    Write-Host "[inno-setup] Instalador generado exitosamente: $SetupExePath"
} else {
    Write-Warning "[inno-setup] Inno Setup 6 (ISCC.exe) no detectado. Se omite FoodCoreERP-$AppVersion-Setup.exe."
}

$HasWix = Test-WixToolsetInstalled
if ($HasWix -and [string]::IsNullOrWhiteSpace($MySqlPortableDir)) {
    Write-Host "[jpackage] WiX Toolset detectado. Generando instalador nativo MSI FoodCoreERP $AppVersion..."
    & jpackage --type msi `
        --name "FoodCoreERP" `
        --app-version $AppVersion `
        --vendor "FoodCore S.A.C." `
        --input $JpkgInput `
        --main-jar "foodcore-erp.jar" `
        --main-class "com.foodcore.Launcher" `
        --win-menu `
        --win-shortcut `
        --dest $DistDir

    if ($LASTEXITCODE -ne 0) {
        throw "jpackage --type msi fallo con codigo de salida $LASTEXITCODE"
    }
    if (-not (Test-Path $MsiPath)) {
        $generatedMsi = Get-ChildItem -Path $DistDir -Filter "FoodCoreERP-*.msi" -File | Select-Object -First 1
        if ($null -ne $generatedMsi -and $generatedMsi.FullName -ne $MsiPath) {
            Move-Item -Path $generatedMsi.FullName -Destination $MsiPath -Force
        }
    }
    $HashMsi = (Get-FileHash -Path $MsiPath -Algorithm SHA256).Hash.ToLowerInvariant()
    $ShaEntries += "$HashMsi  FoodCoreERP-$AppVersion.msi"
    Write-Host "[jpackage] Instalador nativo MSI generado exitosamente: $MsiPath"
}

if (-not (Test-Path $SetupExePath)) {
    Compress-Archive -Path "$AppImageDir\*" -DestinationPath $PortableZipPath -Force
    $HashZip = (Get-FileHash -Path $PortableZipPath -Algorithm SHA256).Hash.ToLowerInvariant()
    $ShaEntries += "$HashZip  FoodCoreERP-$AppVersion-windows-portable.zip"
    Write-Host "[jpackage] Paquete Windows portable generado exitosamente: $PortableZipPath"
}

# Generar tambien el paquete .deb nativo via WSL Debian si esta disponible
if (-not $SkipDeb -and (Get-Command wsl -ErrorAction SilentlyContinue)) {
    $WslHasJpackage = $false
    try {
        & wsl -d Debian --exec which jpackage | Out-Null
        if ($LASTEXITCODE -eq 0) {
            $WslHasJpackage = $true
        }
    } catch {
        $WslHasJpackage = $false
    }
    if ($WslHasJpackage) {
        Write-Host "[jpackage] Generando paquete Linux .deb via WSL Debian..."
        & wsl -d Debian --cd "$ProjectRoot" --exec bash scripts/build-deb.sh
        if ($LASTEXITCODE -ne 0) {
            throw "build-deb.sh en WSL Debian fallo con codigo de salida $LASTEXITCODE"
        }
    }
}

if (Test-Path $DebPath) {
    $HashDeb = (Get-FileHash -Path $DebPath -Algorithm SHA256).Hash.ToLowerInvariant()
    $ShaEntries += "$HashDeb  FoodCoreERP-$AppVersion.deb"
}

$ShaFile = Join-Path $DistDir "SHA256SUMS.txt"
[System.IO.File]::WriteAllLines($ShaFile, $ShaEntries, [System.Text.UTF8Encoding]::new($false))

Write-Host "[jpackage] Artefactos de distribucion generados en ${DistDir}:"
foreach ($entry in $ShaEntries) {
    Write-Host "  SHA-256: $entry"
}
