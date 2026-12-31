# Sign the release built by :sample:assembleRelease. apksigner prompts unless the
# two password variables are supplied by the caller's environment.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $KeyStore,
    [string] $KeyAlias,
    [string] $PreviousApk,
    [string] $BuildTools = "$env:ANDROID_HOME/build-tools/35.0.0"
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$release = Join-Path $root 'sample/build/outputs/apk/release'
$metadata = Get-Content -Raw -Encoding UTF8 -LiteralPath "$release/output-metadata.json" | ConvertFrom-Json
if ($metadata.variantName -ne 'release' -or $metadata.elements.Count -ne 1) {
    throw 'Expected a single release APK. Run :sample:assembleRelease first.'
}
$version = $metadata.elements[0].versionName
if ($version -notmatch '^[0-9]+(\.[0-9]+)+$') { throw 'Unexpected release version' }
$unsigned = Join-Path $release $metadata.elements[0].outputFile
$dest = Join-Path $root "build/dist/v$version"
$signer = Join-Path $BuildTools 'apksigner.bat'
$align = Join-Path $BuildTools 'zipalign.exe'

function Get-MetroSignerDigest([string] $Path) {
    $result = & $signer verify --print-certs $Path
    $match = [regex]::Match(($result -join "`n"), 'Signer #1 certificate SHA-256 digest: ([0-9a-fA-F]{64})')
    if ($LASTEXITCODE -ne 0 -or !$match.Success) { throw "Signature verification failed for $Path" }
    return $match.Groups[1].Value
}

$signOptions = @('--ks', (Resolve-Path -LiteralPath $KeyStore).Path)
if ($KeyAlias) { $signOptions += @('--ks-key-alias', $KeyAlias) }
if ($env:METRO_STORE_PASSWORD) { $signOptions += @('--ks-pass', 'env:METRO_STORE_PASSWORD') }
if ($env:METRO_KEY_PASSWORD) { $signOptions += @('--key-pass', 'env:METRO_KEY_PASSWORD') }

$temp = New-Item -ItemType Directory -Path "$root/build/sign-$([guid]::NewGuid())"
try {
    & $align -P 16 4 $unsigned "$temp/aligned.apk"
    if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }
    & $signer sign @signOptions --v4-signing-enabled false --out "$temp/signed.apk" "$temp/aligned.apk"
    if ($LASTEXITCODE -ne 0) { throw 'APK signing failed' }
    & $align -c -P 16 4 "$temp/signed.apk"
    if ($LASTEXITCODE -ne 0) { throw 'APK alignment verification failed' }
    $digest = Get-MetroSignerDigest "$temp/signed.apk"
    if ($PreviousApk -and $digest -ne (Get-MetroSignerDigest $PreviousApk)) {
        throw 'Signing certificate differs from the previous release'
    }
    New-Item -ItemType Directory -Force -Path $dest | Out-Null
    Move-Item -LiteralPath "$temp/signed.apk" -Destination "$dest/sample-release.apk" -Force
    Get-FileHash -Algorithm SHA256 -LiteralPath "$dest/sample-release.apk"
} finally {
    Remove-Item -LiteralPath "$temp/aligned.apk", "$temp/signed.apk" -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $temp.FullName -ErrorAction SilentlyContinue
}
