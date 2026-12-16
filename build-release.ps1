[CmdletBinding()]
param([switch]$Check, [switch]$NoVersionBump)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$android = Join-Path $root 'android-app'
$band = Join-Path $root 'band-app'
$localConfig = Join-Path $android 'local.properties'
$certificatePath = Join-Path $band 'sign\release\certificate.pem'
$privateKeyPath = Join-Path $band 'sign\release\private.pem'
$sdkLibrary = Join-Path $android 'app\libs\xms-wearable-lib_1.4_release.aar'
$gradleFile = Join-Path $android 'app\build.gradle.kts'
$manifestFile = Join-Path $band 'src\manifest.json'
$resourceFile = Join-Path $root 'manifest_v2.json'
$originalGradle = [IO.File]::ReadAllText($gradleFile)
$originalManifest = [IO.File]::ReadAllText($manifestFile)
$originalResource = [IO.File]::ReadAllText($resourceFile)
$manifest = $originalManifest | ConvertFrom-Json
$resource = $originalResource | ConvertFrom-Json
$oldCode = $manifest.versionCode
$oldName = $manifest.versionName

if ($originalGradle -cnotmatch 'applicationId\s*=\s*"([^"]+)"' -or $Matches[1] -cne $manifest.package -or
    $resource.item.id -cne $manifest.package) {
  throw 'Android applicationId, Vela package and AstroBox resource ID must match.'
}
if ($oldName -notmatch '^\d+\.\d+\.\d+$' -or $originalGradle -notmatch 'versionName\s*=\s*"([^"]+)"' -or
    $Matches[1] -ne $oldName -or $originalGradle -notmatch 'versionCode\s*=\s*(\d+)' -or [int]$Matches[1] -ne $oldCode) {
  throw 'Android and Vela versions must match before building.'
}
$downloads = @($resource.downloads.xmb10p, $resource.ext.trialDownloads.xmb10p)
foreach ($entry in $downloads) {
  if ($entry.version -ne $oldName -or $entry.versionCode -ne $oldCode -or
      $entry.file_name -cnotin @("downloads/基金看板-手环-$oldName.rpk", "downloads/trial/基金看板-手环-$oldName.rpk")) {
    throw 'AstroBox downloads must match the current app version.'
  }
}

function Invoke-Build([string]$Executable, [string[]]$BuildArguments) {
  & $Executable @BuildArguments
  if ($LASTEXITCODE -ne 0) { throw "$(Split-Path $Executable -Leaf) failed (exit $LASTEXITCODE)." }
}

foreach ($file in @($localConfig, $certificatePath, $privateKeyPath, $sdkLibrary)) {
  if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Required build file is missing: $file" }
}

$properties = Get-Content -LiteralPath $localConfig
function Get-BuildProperty([string]$Name) {
  $prefix = '^\s*' + [regex]::Escape($Name) + '\s*='
  $line = $properties | Where-Object { $_ -match $prefix } | Select-Object -Last 1
  if ($line) { ($line -split '=', 2)[1].Trim() -replace '\\([\\:= ])', '$1' }
}

foreach ($name in @('fundBandStoreFile', 'fundBandStorePassword', 'fundBandKeyAlias', 'fundBandKeyPassword')) {
  if (-not (Get-BuildProperty $name)) { throw "Set $name in android-app/local.properties." }
}
$store = Get-BuildProperty 'fundBandStoreFile'
if (![IO.Path]::IsPathRooted($store)) { $store = Join-Path $android $store }
if (!(Test-Path -LiteralPath $store -PathType Leaf)) { throw 'The Android signing keystore does not exist.' }

$sdk = Get-BuildProperty 'sdk.dir'
if (!$sdk) { $sdk = $env:ANDROID_HOME }
if (!$sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (!$sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$buildTools = Join-Path $sdk 'build-tools'
$apksigner = Get-ChildItem -LiteralPath $buildTools -Directory -ErrorAction SilentlyContinue |
  Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'apksigner.bat') -PathType Leaf } |
  Sort-Object { [version]($_.Name -replace '-.*$', '') } -Descending |
  Select-Object -First 1 -ExpandProperty FullName
if (!$apksigner) { throw 'Android SDK Build-Tools and apksigner are required. Check sdk.dir or ANDROID_HOME.' }
$apksigner = Join-Path $apksigner 'apksigner.bat'

$npm = (Get-Command npm.cmd -ErrorAction Stop).Source
$java = Get-Command java.exe -ErrorAction SilentlyContinue
$javaHomes = @($env:JAVA_HOME)
if ($env:JAVA_HOME_17_X64) { $javaHomes += $env:JAVA_HOME_17_X64 }
if ($java) { $javaHomes += Split-Path (Split-Path $java.Source) }
$studio = Get-ItemProperty -Path 'HKCU:\SOFTWARE\Android Studio', 'HKLM:\SOFTWARE\Android Studio' -ErrorAction SilentlyContinue |
  Where-Object Path | Select-Object -First 1 -ExpandProperty Path
$studioJava = if ($studio -and (Test-Path -LiteralPath (Join-Path $studio 'jbr\bin\java.exe'))) {
  Join-Path $studio 'jbr'
}
$javaHomes = @($javaHomes | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'bin\java.exe')) } | Select-Object -Unique)
if (!$javaHomes.Count -and !$studioJava) { throw 'Install a JDK or set JAVA_HOME.' }

$gradle = Join-Path $android 'gradlew.bat'
$cache = Join-Path $root '.temp_fund-build'
$wrapper = Get-Content -LiteralPath (Join-Path $android 'gradle\wrapper\gradle-wrapper.properties') -Raw
if ($wrapper -match 'gradle-([0-9.]+)-bin\.zip') {
  $cachedGradle = Join-Path $cache "gradle-$($Matches[1])\bin\gradle.bat"
  if (Test-Path -LiteralPath $cachedGradle -PathType Leaf) { $gradle = $cachedGradle }
}

$pem = Get-Content -LiteralPath $certificatePath -Raw
if ($pem -notmatch '(?s)-----BEGIN CERTIFICATE-----\s*(.*?)\s*-----END CERTIFICATE-----') {
  throw 'The hand-band signing certificate is not a PEM certificate.'
}
$certificate = [Convert]::FromBase64String($Matches[1])
if ($Check) {
  Write-Host "Build inputs found. Gradle: $gradle"
  Write-Host "Android SDK: $sdk"
  Write-Host 'Check completed without building.'
  return
}

# ---- 版本号自增：每次打包 +1，Android 与手环两侧同步 ----
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

if (-not $NoVersionBump) {
  $newCode = $oldCode + 1
  $segments = $oldName.Split('.')
  $segments[$segments.Length - 1] = [string]([int]$segments[$segments.Length - 1] + 1)
  $newName = $segments -join '.'

  $newGradle = $originalGradle -replace 'versionCode\s*=\s*\d+', "versionCode = $newCode"
  $newGradle = $newGradle -replace 'versionName\s*=\s*"[0-9][0-9.]*"', "versionName = `"$newName`""
  $newManifest = $originalManifest -replace '"versionCode"\s*:\s*\d+', "`"versionCode`": $newCode"
  $newManifest = $newManifest -replace '"versionName"\s*:\s*"[^"]*"', "`"versionName`": `"$newName`""

  $manifest = $newManifest | ConvertFrom-Json
  Write-Host "Version: $oldName ($oldCode) -> $newName ($newCode)"
} else {
  Write-Host 'Version bump skipped (-NoVersionBump).'
}

$rpkName = "$($manifest.package).release.$($manifest.versionName).rpk"
$rpk = Join-Path $band "dist\$rpkName"
$previousRpkTime = (Get-Item -LiteralPath $rpk -ErrorAction SilentlyContinue).LastWriteTimeUtc
$previousEnv = @{}
foreach ($name in @('JAVA_HOME', 'GRADLE_USER_HOME', 'NODE_OPTIONS')) {
  $previousEnv[$name] = [Environment]::GetEnvironmentVariable($name)
}

try {
  if (-not $NoVersionBump) {
    [IO.File]::WriteAllText($gradleFile, $newGradle, $utf8NoBom)
    [IO.File]::WriteAllText($manifestFile, $newManifest, $utf8NoBom)
  }
  if ($studioJava -and $env:GITHUB_ACTIONS -ne 'true') {
    $env:JAVA_HOME = $studioJava
    $javaHomes += $studioJava
  } elseif ($javaHomes.Count) {
    $env:JAVA_HOME = $javaHomes[0]
  }
  if (!$env:GRADLE_USER_HOME -and (Test-Path -LiteralPath (Join-Path $cache 'gradle') -PathType Container)) {
    $env:GRADLE_USER_HOME = Join-Path $cache 'gradle'
  }
  $gradleArgs = @(':app:assembleRelease', '--console=plain')
  if ($javaHomes.Count) { $gradleArgs += '-Porg.gradle.java.installations.paths=' + ($javaHomes -join ',') }
  Push-Location -LiteralPath $android
  try { Invoke-Build $gradle $gradleArgs } finally { Pop-Location }

  Push-Location -LiteralPath $band
  try {
    $env:NODE_OPTIONS = $null
    $installed = Get-Item -LiteralPath 'node_modules\.package-lock.json' -ErrorAction SilentlyContinue
    if (!$installed -or !(Test-Path -LiteralPath 'node_modules\.bin\aiot.cmd') -or
        $installed.LastWriteTimeUtc -lt (Get-Item -LiteralPath 'package-lock.json').LastWriteTimeUtc) {
      Invoke-Build $npm @('ci')
    }
    Invoke-Build $npm @('run', 'release')
  } finally { Pop-Location }

  $builtRpk = Get-Item -LiteralPath $rpk -ErrorAction SilentlyContinue
  if (!$builtRpk -or ($previousRpkTime -and $builtRpk.LastWriteTimeUtc -le $previousRpkTime)) {
    throw 'AIoT Toolkit did not produce a new release RPK. Check its build log.'
  }

  $apkDir = Join-Path $android 'app\build\outputs\apk\release'
  $apkInfo = Get-Content -LiteralPath (Join-Path $apkDir 'output-metadata.json') -Raw | ConvertFrom-Json
  $apkOutput = @($apkInfo.elements)
  if ($apkInfo.applicationId -cne $manifest.package -or $apkInfo.variantName -ne 'release' -or $apkOutput.Count -ne 1 -or
      $apkOutput[0].versionName -ne $manifest.versionName -or $apkOutput[0].versionCode -ne $manifest.versionCode) {
    throw 'The Android release metadata does not match the band app.'
  }
  $apk = Join-Path $apkDir $apkOutput[0].outputFile
  # apksigner 会在 stderr 打 JDK native-access 警告。$ErrorActionPreference='Stop' 下原生命令的
  # stderr 会被包装成 NativeCommandError，所以这次调用临时放宽；只看退出码和证书摘要。
  $savedPreference = $ErrorActionPreference
  $ErrorActionPreference = 'Continue'
  try {
    $verification = & $apksigner verify --print-certs $apk 2>$null
  } finally {
    $ErrorActionPreference = $savedPreference
  }
  if ($LASTEXITCODE -ne 0) { throw 'The Android APK signature is invalid.' }
  $signerLine = $verification | Where-Object { $_ -match '^Signer #1 certificate SHA-256 digest: ' } | Select-Object -First 1
  $hash = [Security.Cryptography.SHA256]::Create()
  try { $expected = [BitConverter]::ToString($hash.ComputeHash($certificate)).Replace('-', '') } finally { $hash.Dispose() }
  if (($signerLine -replace '^Signer #1 certificate SHA-256 digest: ', '') -ne $expected) {
    throw 'The APK signer differs from the band release certificate.'
  }

  Add-Type -AssemblyName System.IO.Compression.FileSystem
  $zip = [IO.Compression.ZipFile]::OpenRead($rpk)
  try {
    foreach ($entry in 'manifest.json', 'META-INF/CERT', 'app.js', 'pages/index/index.js', 'pages/detail/detail.js') {
      if (!$zip.GetEntry($entry)) { throw "The RPK is missing $entry." }
    }
    $reader = [IO.StreamReader]::new($zip.GetEntry('manifest.json').Open())
    try { $rpkInfo = $reader.ReadToEnd() | ConvertFrom-Json } finally { $reader.Dispose() }
    if ($rpkInfo.package -cne $apkInfo.applicationId -or $rpkInfo.versionName -ne $manifest.versionName -or
        $rpkInfo.versionCode -ne $manifest.versionCode) {
      throw 'The RPK identity does not match the expected release.'
    }
  } finally { $zip.Dispose() }
  $rpkHex = [BitConverter]::ToString([IO.File]::ReadAllBytes($rpk))
  if (!$rpkHex.Contains([BitConverter]::ToString($certificate))) { throw 'The RPK does not include the band release certificate.' }

  $dist = New-Item -ItemType Directory -Force -Path (Join-Path $root 'dist')
  if ($dist.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'dist must be a local project directory.' }
  $release = New-Item -ItemType Directory -Path (Join-Path $dist.FullName (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
  $apkTarget = Join-Path $release.FullName "基金看板-$($apkOutput[0].versionName).apk"
  $rpkTarget = Join-Path $release.FullName "基金看板-手环-$($manifest.versionName).rpk"
  $added = @()
  try {
    Copy-Item -LiteralPath $apk -Destination $apkTarget
    Copy-Item -LiteralPath $rpk -Destination $rpkTarget
    if (-not $NoVersionBump) {
      $updated = $originalResource
      foreach ($entry in $downloads) {
        $relative = $entry.file_name.Replace("$oldName.rpk", "$newName.rpk")
        $target = Join-Path $root $relative
        [IO.File]::Copy($rpk, $target)
        $added += $target
        $updated = $updated.Replace($entry.file_name, $relative)
      }
      $updated = $updated -replace '"version"\s*:\s*"[^"]*"', "`"version`": `"$newName`""
      $updated = $updated -replace '"versionCode"\s*:\s*\d+', "`"versionCode`": $newCode"
      [IO.File]::WriteAllText($resourceFile, $updated, $utf8NoBom)
    }
  } catch {
    foreach ($file in $added) { Remove-Item -LiteralPath $file -ErrorAction SilentlyContinue }
    Remove-Item -LiteralPath $apkTarget, $rpkTarget -ErrorAction SilentlyContinue
    if (!(Get-ChildItem -LiteralPath $release.FullName -Force)) {
      Remove-Item -LiteralPath $release.FullName -ErrorAction SilentlyContinue
    }
    throw
  }
  Write-Host 'Both release packages use the same signing certificate.'
  if ($env:GITHUB_OUTPUT) { "directory=$($release.FullName)" | Out-File $env:GITHUB_OUTPUT -Encoding utf8 -Append }
  $apkTarget
  $rpkTarget
} catch {
  # 构建失败就把版本号写回去，避免白白跳号
  if (-not $NoVersionBump) {
    [IO.File]::WriteAllText($gradleFile, $originalGradle, $utf8NoBom)
    [IO.File]::WriteAllText($manifestFile, $originalManifest, $utf8NoBom)
    [IO.File]::WriteAllText($resourceFile, $originalResource, $utf8NoBom)
    Write-Host "Build failed, version rolled back to $oldName ($oldCode)."
  }
  throw
} finally {
  foreach ($name in $previousEnv.Keys) { [Environment]::SetEnvironmentVariable($name, $previousEnv[$name]) }
}
