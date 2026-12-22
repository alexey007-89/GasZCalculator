[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$BuildToolsDir,
    [Parameter(Mandatory)][string]$UnsignedApk,
    [Parameter(Mandatory)][string]$OutputApk,
    [string]$ExpectedCertificateSha256
)
$ErrorActionPreference = 'Stop'
foreach ($name in @('GASZ_KEYSTORE_PATH', 'GASZ_KEY_ALIAS', 'GASZ_STORE_PASSWORD', 'GASZ_KEY_PASSWORD')) {
    if (-not [Environment]::GetEnvironmentVariable($name, 'Process')) { throw "Set $name in this process before signing." }
}
$signer = Join-Path (Resolve-Path -LiteralPath $BuildToolsDir).Path 'apksigner.bat'
$aligner = Join-Path (Resolve-Path -LiteralPath $BuildToolsDir).Path 'zipalign.exe'
$inputPath = (Resolve-Path -LiteralPath $UnsignedApk).Path
$outPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputApk)
$keyPath = (Resolve-Path -LiteralPath $env:GASZ_KEYSTORE_PATH).Path
if ($inputPath -eq $outPath -or (Test-Path -LiteralPath $outPath)) { throw 'Output must be a new file.' }
if ($ExpectedCertificateSha256 -and $ExpectedCertificateSha256 -notmatch '^[0-9a-fA-F]{64}$') {
    throw 'ExpectedCertificateSha256 must be a 64-digit SHA-256 digest.'
}
& $aligner -c 4 $inputPath
if ($LASTEXITCODE -ne 0) { throw 'APK must be aligned before signing. Build it with :app:assembleRelease.' }
$stage = Join-Path (Split-Path -Parent $outPath) ('.gasz-signed-' + [guid]::NewGuid().ToString('N') + '.apk')
try {
    & $signer sign --ks $keyPath --ks-key-alias $env:GASZ_KEY_ALIAS --ks-pass env:GASZ_STORE_PASSWORD --key-pass env:GASZ_KEY_PASSWORD --out $stage $inputPath
    if ($LASTEXITCODE -ne 0) { throw 'APK signing failed.' }
    $verification = & $signer verify --print-certs $stage
    if ($LASTEXITCODE -ne 0) { throw 'Signed APK verification failed.' }
    $digests = @($verification | Select-String '^Signer #\d+ certificate SHA-256 digest:\s*([0-9a-fA-F]{64})\s*$' |
        ForEach-Object { $_.Matches[0].Groups[1].Value })
    if ($digests.Count -ne 1) { throw 'Expected exactly one verified signer.' }
    if ($ExpectedCertificateSha256 -and $digests[0] -ne $ExpectedCertificateSha256) {
        throw 'Wrong certificate: this APK must not be used as an in-place update.'
    }
    Move-Item -LiteralPath $stage -Destination $outPath -ErrorAction Stop
    [pscustomobject]@{
        Apk = $outPath
        CertificateSha256 = $digests[0]
        ApkSha256 = (Get-FileHash -LiteralPath $outPath -Algorithm SHA256).Hash
    }
} finally {
    if (Test-Path -LiteralPath $stage) { Remove-Item -LiteralPath $stage -Force }
    if (Test-Path -LiteralPath ($stage + '.idsig')) { Remove-Item -LiteralPath ($stage + '.idsig') -Force }
}
