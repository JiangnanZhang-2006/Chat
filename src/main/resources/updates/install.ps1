$ErrorActionPreference = 'Stop'
$work = Split-Path -Parent $env:CHAT_OTA_FILE
$parentExited = $false
$relaunch = $true
try {
    New-Item -ItemType File -Path (Join-Path $work 'helper.ready') | Out-Null
    $original = Get-Process -Id ([int]$env:CHAT_OTA_PARENT) -ErrorAction SilentlyContinue
    if ($original -and -not $original.WaitForExit(30000)) { throw 'Chat did not exit' }
    $parentExited = $true

    if ($env:CHAT_OTA_SERVER) {
        $ready = Join-Path $env:CHAT_OTA_SERVER 'server.ready'
        if (Test-Path -LiteralPath $ready) {
            Copy-Item -LiteralPath $ready -Destination (Join-Path $env:CHAT_OTA_SERVER 'server.stop')
            $deadline = [DateTime]::UtcNow.AddSeconds(15)
            while ((Test-Path -LiteralPath $ready) -and [DateTime]::UtcNow -lt $deadline) {
                Start-Sleep -Milliseconds 100
            }
            if (Test-Path -LiteralPath $ready) { throw 'Offline Chat service did not exit' }
        }
    }

    $file = [IO.File]::OpenRead($env:CHAT_OTA_FILE)
    $sha256 = [Security.Cryptography.SHA256]::Create()
    try {
        $hash = [BitConverter]::ToString($sha256.ComputeHash($file)).Replace('-', '')
    } finally {
        $sha256.Dispose()
        $file.Dispose()
    }
    if ($hash -ne $env:CHAT_OTA_SHA256) {
        throw 'Installer hash mismatch'
    }
    $log = Join-Path $env:CHAT_OTA_STATE 'msi.log'
    $arguments = '/i "{0}" /passive /norestart /l*v "{1}"' -f $env:CHAT_OTA_FILE, $log
    $installer = Start-Process (Join-Path $env:SystemRoot 'System32\msiexec.exe') -ArgumentList $arguments -PassThru -Wait
    if ($installer.ExitCode -eq 3010) {
        Set-Content -LiteralPath (Join-Path $env:CHAT_OTA_STATE 'result.txt') -Value 'restart' -Encoding ASCII
        $relaunch = $false
        Add-Type -AssemblyName System.Windows.Forms
        [void][Windows.Forms.MessageBox]::Show('Restart Windows to finish updating Chat.', 'Chat')
    } elseif ($installer.ExitCode -ne 0) {
        throw "Windows Installer exit code $($installer.ExitCode)"
    }
} catch {
    Write-Output $_
    if ($parentExited) {
        Set-Content -LiteralPath (Join-Path $env:CHAT_OTA_STATE 'result.txt') -Value "failed $env:CHAT_OTA_VERSION" -Encoding ASCII
    }
} finally {
    if ($env:CHAT_OTA_SERVER) {
        Remove-Item -LiteralPath (Join-Path $env:CHAT_OTA_SERVER 'server.stop') -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath (Join-Path $env:CHAT_OTA_STATE 'installing') -ErrorAction SilentlyContinue
    if ($parentExited -and $relaunch) {
        Start-Process -FilePath $env:CHAT_OTA_LAUNCHER
    }
    Remove-Item -LiteralPath $env:CHAT_OTA_FILE, (Join-Path $work 'helper.ready') -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $work -ErrorAction SilentlyContinue
}
