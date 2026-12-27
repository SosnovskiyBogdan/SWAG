# Windows PowerShell 5.1 with .NET Framework 4.8, or PowerShell 7.
# Only the encrypted PKCS12 goes on disk. Keep its password separately.
[CmdletBinding()]
param([switch]$SelfTest)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repo = 'SosnovskiyBogdan/SWAG'
$folder = Join-Path $env:LOCALAPPDATA 'SWAG-Signing'
function Get-SwagSigningState([switch]$CheckSyntax) {
    $checkFlags = @()
    if ($CheckSyntax) { $checkFlags = @('--help') }
    $names = @(& gh secret list @checkFlags --repo $repo --json name --jq '.[].name')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot access Actions secrets.' }
    $prior = @($names | Where-Object { $_ -in 'SWAG_KEYSTORE_BASE64','SWAG_KEYSTORE_PASSWORD' })
    $variables = & gh variable list @checkFlags --repo $repo --json name,value
    if ($LASTEXITCODE -ne 0) { throw 'Cannot read signing fingerprint.' }
    if ($CheckSyntax) { return }
    $existing = ''
    foreach ($entry in ($variables | ConvertFrom-Json)) {
        if ($entry.name -eq 'SWAG_SIGNING_SHA256') { $existing = $entry.value }
    }
    return $prior, $existing
}

if ($SelfTest) {
    Get-SwagSigningState -CheckSyntax
    $folder = Join-Path $env:TEMP ([guid]::NewGuid().ToString())
    $password = [guid]::NewGuid().ToString('N')
} else {
    $gh = Get-Command gh.exe -ErrorAction SilentlyContinue
    if (!$gh) {
        Write-Host 'Install GitHub CLI: winget install --id GitHub.cli -e'
        throw 'Reopen PowerShell after installation and run this script again.'
    }
    $authOK = $false
    try { & gh auth status --hostname github.com 2>$null | Out-Null; $authOK = ($LASTEXITCODE -eq 0) } catch {}
    if (!$authOK) {
        & gh auth login --hostname github.com --web --git-protocol https
        if ($LASTEXITCODE -ne 0) { throw 'GitHub login failed.' }
    }
    $admin = & gh api "repos/$repo" --jq '.permissions.admin'
    if ($LASTEXITCODE -ne 0 -or $admin -ne 'true') { throw "Admin rights required for $repo." }
    $prior, $existing = Get-SwagSigningState
    if ($prior.Count -and !$existing) { throw 'Existing secrets without a signing fingerprint. Stopping to protect them.' }
    if ($existing -and !(Test-Path (Join-Path $folder 'SWAG.p12'))) { throw 'Restore the existing SWAG.p12 backup before continuing.' }
    Write-Host "Target: $repo. Keep your password in a password manager."
    $secure = Read-Host 'PKCS12 password (20+ ASCII letters and digits)' -AsSecureString
    $password = [System.Net.NetworkCredential]::new('', $secure).Password
    if ($password -cnotmatch '^[A-Za-z0-9]{20,128}$') { throw 'Use 20-128 letters and digits.' }
    $again = Read-Host 'Repeat password' -AsSecureString
    if ($password -cne [System.Net.NetworkCredential]::new('', $again).Password) { throw 'Passwords differ.' }
}
$null = New-Item -ItemType Directory -Force -Path $folder
$file = Join-Path $folder 'SWAG.p12'
try {
    if (!(Test-Path -LiteralPath $file)) {
        $rsa = [System.Security.Cryptography.RSACng]::new(3072)
        $request = [System.Security.Cryptography.X509Certificates.CertificateRequest]::new(
            'CN=SWAG Android Release', $rsa, [System.Security.Cryptography.HashAlgorithmName]::SHA256,
            [System.Security.Cryptography.RSASignaturePadding]::Pkcs1)
        $now = [DateTimeOffset]::UtcNow
        $certificate = $request.CreateSelfSigned($now.AddDays(-1), $now.AddYears(40))
        $data = $certificate.Export([System.Security.Cryptography.X509Certificates.X509ContentType]::Pfx, $password)
        $out = [IO.File]::Open($file, [IO.FileMode]::CreateNew)
        try { $out.Write($data, 0, $data.Length) } finally { $out.Dispose() }
        $certificate.Dispose()
        $rsa.Dispose()
    }
    $cert = [System.Security.Cryptography.X509Certificates.X509Certificate2]::new(
        $file, $password, [System.Security.Cryptography.X509Certificates.X509KeyStorageFlags]::EphemeralKeySet)
    if (!$cert.HasPrivateKey) { throw 'Missing private key.' }
    $sha = [System.Security.Cryptography.SHA256]::Create()
    $fingerprint = [BitConverter]::ToString($sha.ComputeHash($cert.RawData)).Replace('-','').ToLowerInvariant()
    $cert.Dispose()
    $sha.Dispose()
    Write-Host "Certificate SHA-256: $fingerprint"
    if ($SelfTest) {
        $env:SWAG_TEST_PASS = $password
        $details = & keytool '-J-Duser.language=en' -list -v -storetype PKCS12 -keystore $file -storepass:env SWAG_TEST_PASS
        if ($LASTEXITCODE -ne 0 -or !($details -match 'PrivateKeyEntry') -or !(($details -join ' ').Replace(':','').ToLowerInvariant().Contains($fingerprint))) { throw 'Java key check failed.' }
        Write-Host 'Ephemeral key verified by Java.'
        return
    }
    if ($existing -and $existing -ne $fingerprint) { throw 'Signing certificate changed. Refusing to overwrite credentials.' }
    Write-Host "Encrypted backup: $file"
    Write-Host 'Copy it to a safe second location. Never commit or share the file or password.'
    if ((Read-Host 'Type SWAG to store secrets and publish on GitHub') -cne 'SWAG') { throw 'Cancelled.' }
    & gh variable set SWAG_SIGNING_SHA256 --repo $repo --body $fingerprint
    if ($LASTEXITCODE -ne 0) { throw 'Cannot save certificate fingerprint.' }
    [Convert]::ToBase64String([IO.File]::ReadAllBytes($file)) | & gh secret set SWAG_KEYSTORE_BASE64 --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Cannot save keystore.' }
    $password | & gh secret set SWAG_KEYSTORE_PASSWORD --repo $repo
    if ($LASTEXITCODE -ne 0) { throw 'Cannot save password.' }
    & gh workflow run build-swag.yml --repo $repo --ref main -f publish=true
    if ($LASTEXITCODE -ne 0) { throw 'Secrets stored. Start build-swag.yml with publish enabled.' }
    Write-Host "Follow the release: https://github.com/$repo/actions/workflows/build-swag.yml"
} finally {
    $password = $null
    if ($SelfTest) {
        Remove-Item Env:\SWAG_TEST_PASS -ErrorAction SilentlyContinue
        Remove-Item -LiteralPath $folder -Recurse -Force
    }
}
