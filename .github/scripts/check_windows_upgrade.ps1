$ErrorActionPreference = 'Stop'
if ($env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or $env:RUNNER_OS -ne 'Windows') {
    throw 'Only run on a disposable GitHub-hosted Windows runner'
}

function Get-ToneShelfInstallation {
    Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*' |
        Where-Object DisplayName -eq 'ToneShelf'
}

function Invoke-ToneShelfInstaller($path, $arguments) {
    $result = Start-Process -FilePath $path -ArgumentList "$arguments /qn /norestart" -WindowStyle Hidden -Wait -PassThru
    if ($result.ExitCode -notin 0, 3010) { throw "$path returned $($result.ExitCode)" }
}

function Assert-ToneShelfVersion($version) {
    $apps = @(Get-ToneShelfInstallation)
    if ($apps.Count -ne 1 -or $apps[0].DisplayVersion -ne $version) {
        throw "Expected a single ToneShelf $version, found $($apps.DisplayVersion -join ', ')"
    }
    if (!(Test-Path -LiteralPath "$env:ProgramFiles\ToneShelf\ToneShelf.exe")) { throw 'Launcher missing' }
    if ((Get-Content -LiteralPath $marker) -ne 'keep') { throw 'Profile lost during upgrade' }
    Write-Host "Verified ToneShelf $version and profile marker"
}

$profileDir = "$env:LOCALAPPDATA\ToneShelf"
if ((Get-ToneShelfInstallation) -or (Test-Path -LiteralPath $profileDir)) { throw 'Runner is not clean' }
$marker = "$profileDir\upgrade-test.txt"
New-Item -ItemType Directory -Path $profileDir | Out-Null
Set-Content -LiteralPath $marker -Value 'keep'
$stage = "$env:RUNNER_TEMP\toneshelf-windows"
$base = 'https://github.com/Lucky1376/ToneShelf/releases/download/ToneShelf-v1.0.0/ToneShelf-1.0.0'
$hashes = @{
    exe = '81496c1bceff9f95f3e97a696da527907cf101a74da11831305a370399d01ac6'
    msi = '0bf84c4be920b8a4b164fb2c8e141724fe47f82dc8947df8e522515074b06dbb'
}
foreach ($type in 'exe', 'msi') {
    $old = "$env:RUNNER_TEMP\ToneShelf-1.0.0.$type"
    Invoke-WebRequest "$base.$type" -OutFile $old
    if ((Get-FileHash -LiteralPath $old).Hash -ne $hashes[$type]) { throw "Invalid 1.0.0 $type digest" }
    if ($type -eq 'exe') {
        Invoke-ToneShelfInstaller $old ''
        Assert-ToneShelfVersion '1.0.0'
        Invoke-ToneShelfInstaller 'msiexec.exe' ('/i "{0}\ToneShelf-1.1.0.msi"' -f $stage)
        Assert-ToneShelfVersion '1.1.0'
        Invoke-ToneShelfInstaller 'msiexec.exe' ('/x "{0}\ToneShelf-1.1.0.msi"' -f $stage)
        if (Get-ToneShelfInstallation) { throw 'Previous installation remains' }
    } else {
        Invoke-ToneShelfInstaller 'msiexec.exe' ('/i "{0}"' -f $old)
        Assert-ToneShelfVersion '1.0.0'
        Invoke-ToneShelfInstaller "$stage\ToneShelf-1.1.0.exe" ''
        Assert-ToneShelfVersion '1.1.0'
    }
}
