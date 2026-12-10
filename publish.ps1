#requires -Version 5.1
<#
.SYNOPSIS
    Publish Anti-Printer to GitHub: create the repo, push main, tag a release, upload the jar.

.DESCRIPTION
    One-shot publisher. It never writes your token into git config or any file:
    the authenticated URL is only used for the push itself, and the remote is left
    pointing at the clean https://github.com/<owner>/<repo>.git afterwards.

.EXAMPLE
    .\publish.ps1
    (then paste the token when prompted)

.EXAMPLE
    $env:GH_TOKEN = 'github_pat_...'; .\publish.ps1
#>
[CmdletBinding()]
param(
    [string]$Token = $env:GH_TOKEN,
    [string]$RepoName = 'Anti-Printer',
    [ValidateSet('public', 'private')]
    [string]$Visibility = 'public',
    [string]$Tag = 'v1.0.0',
    [string]$JarName = 'antiprinter-1.0.0.jar'
)

$ErrorActionPreference = 'Continue'
$root = if ($PSCommandPath) { Split-Path -Parent $PSCommandPath } elseif ($MyInvocation.MyCommand.Path) { Split-Path -Parent $MyInvocation.MyCommand.Path } else { (Get-Location).Path }
Set-Location $root
$env:GIT_TERMINAL_PROMPT = '0'

function Step($msg) { Write-Host "==> $msg" -ForegroundColor Cyan }

# ---------------------------------------------------------------- token
$gcmUser = $null
if ([string]::IsNullOrWhiteSpace($Token)) {
    Step 'looking for a stored GitHub credential (Git Credential Manager)'
    $env:GCM_INTERACTIVE = 'never'
    $probe = "protocol=https`nhost=github.com`n`n" | git credential fill 2>$null
    foreach ($line in $probe) {
        if ($line -like 'password=*') { $Token = $line.Substring(9).Trim() }
        if ($line -like 'username=*') { $gcmUser = $line.Substring(9).Trim() }
    }
    if (-not [string]::IsNullOrWhiteSpace($Token)) {
        Write-Host "    found credential for $gcmUser"
    }
}

if ([string]::IsNullOrWhiteSpace($Token)) {
    $sec = Read-Host -Prompt 'GitHub token (repo / Contents+Administration 权限，输入不回显)' -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
    try { $Token = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
}
if ([string]::IsNullOrWhiteSpace($Token)) { throw 'no token supplied' }

$headers = @{
    Authorization          = "Bearer $Token"
    'User-Agent'           = 'antiprinter-publish'
    Accept                 = 'application/vnd.github+json'
    'X-GitHub-Api-Version' = '2022-11-28'
}

# ---------------------------------------------------------------- who am i
Step 'resolving account'
$me = Invoke-RestMethod -Uri 'https://api.github.com/user' -Headers $headers -TimeoutSec 30
$owner = $me.login
Write-Host "    account: $owner"

# ---------------------------------------------------------------- repo
Step "ensuring repository $owner/$RepoName ($Visibility)"
$repoBody = @{
    name        = $RepoName
    private     = ($Visibility -eq 'private')
    description = 'Server-side detection and mitigation for schematic hologram auto-printers (Litematica Printer / Easy Place) on Minecraft 26.3 Fabric.'
    has_issues  = $true
    has_wiki    = $false
    has_projects = $false
} | ConvertTo-Json

$repo = $null
try {
    $repo = Invoke-RestMethod -Method Post -Uri 'https://api.github.com/user/repos' -Headers $headers -Body $repoBody -ContentType 'application/json' -TimeoutSec 30
    Write-Host '    created'
} catch {
    $code = $null
    try { $code = $_.Exception.Response.StatusCode.value__ } catch { }
    if ($code -eq 422 -or $code -eq 409) {
        Write-Host '    already exists, reusing'
        $repo = Invoke-RestMethod -Uri "https://api.github.com/repos/$owner/$RepoName" -Headers $headers -TimeoutSec 30
    } else {
        throw
    }
}

$cleanUrl = "https://github.com/$owner/$RepoName.git"
$pushUrl  = "https://x-access-token:$Token@github.com/$owner/$RepoName.git"

# ---------------------------------------------------------------- push
Step 'pushing main'
try { git remote remove origin 2>$null | Out-Null } catch { }
git remote add origin $cleanUrl
git push origin main
if ($LASTEXITCODE -ne 0) {
    Write-Host '    retrying with explicit credential'
    git push $pushUrl main
    if ($LASTEXITCODE -ne 0) { throw "git push failed ($LASTEXITCODE)" }
}

Step "tagging $Tag"
if (-not (git tag --list $Tag)) { git tag -a $Tag -m "Anti-Printer $Tag" }
git push origin $Tag
if ($LASTEXITCODE -ne 0) {
    git push $pushUrl $Tag
    if ($LASTEXITCODE -ne 0) { throw "git push tag failed ($LASTEXITCODE)" }
}

# leave no credential behind
git remote set-url origin $cleanUrl

# ---------------------------------------------------------------- release
Step "creating release $Tag"
$notes = @"
Server-side Fabric mod for Minecraft **26.3** that detects and blocks schematic hologram auto-printers (Litematica Printer / Easy Place / any forged use-item packet stream).

* seven weighted detection signals: SIGHT, BACKFACE, BURST, TICK_MULTI, CADENCE, STATIC, NOSWING
* three modes: MONITOR / CANCEL / STRICT
* ``/antiprinter status | list | info | reset | mode | reload``
* verified on 26.3 + Loader 0.20.1 + Fabric API 0.169.0

Drop the jar into the server ``mods/`` folder. Requires Java 25.
"@
$relBody = @{
    tag_name   = $Tag
    name       = "Anti-Printer $Tag"
    body       = $notes
    draft      = $false
    prerelease = $false
} | ConvertTo-Json

$release = $null
try {
    $release = Invoke-RestMethod -Method Post -Uri "https://api.github.com/repos/$owner/$RepoName/releases" -Headers $headers -Body $relBody -ContentType 'application/json' -TimeoutSec 30
} catch {
    try {
        $release = Invoke-RestMethod -Uri "https://api.github.com/repos/$owner/$RepoName/releases/tags/$Tag" -Headers $headers -TimeoutSec 30
        Write-Host '    release already exists, reusing'
    } catch { throw }
}

$jar = Join-Path $root $JarName
if (Test-Path $jar) {
    Step "uploading $JarName"
    $uploadUrl = ($release.upload_url -replace '\{.*\}', '') + "?name=$JarName"
    Invoke-RestMethod -Method Post -Uri $uploadUrl -Headers $headers -ContentType 'application/java-archive' -InFile $jar -TimeoutSec 120 | Out-Null
    Write-Host '    uploaded'
} else {
    Write-Warning "jar not found: $jar (skipping asset upload)"
}

Write-Host ''
Write-Host "done -> $($repo.html_url)" -ForegroundColor Green
Write-Host "release -> $($release.html_url)" -ForegroundColor Green
