$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$managerType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
$propertiesType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties, Windows.Media.Control, ContentType = WindowsRuntime]
$thumbnailType = [Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType = WindowsRuntime]
$streamType = [Windows.Storage.Streams.IRandomAccessStream, Windows.Storage.Streams, ContentType = WindowsRuntime]
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.IsGenericMethodDefinition -and
    $_.GetParameters().Length -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1

function Complete-Operation($operation, [Type] $resultType) {
    $task = $asTask.MakeGenericMethod($resultType).Invoke($null, @($operation))
    if (-not $task.Wait(5000)) { throw 'Windows media operation timed out' }
    return $task.Result
}

$manager = Complete-Operation ($managerType::RequestAsync()) $managerType
$session = $null
$deadline = [DateTime]::UtcNow.AddSeconds(15)
do {
    foreach ($candidate in $manager.GetSessions()) {
        $properties = Complete-Operation ($candidate.TryGetMediaPropertiesAsync()) $propertiesType
        if ($properties.Artist -eq 'PixelPlayerOSS' -and $properties.AlbumTitle -eq 'Windows smoke') {
            $session = $candidate
            break
        }
    }
    if (-not $session) { Start-Sleep -Milliseconds 250 }
} while (-not $session -and [DateTime]::UtcNow -lt $deadline)
if (-not $session) { throw 'PixelPlayerOSS SMTC smoke session was not published' }
if ($properties.Title -ne (-join (0x0421,0x0438,0x0441,0x0442,0x0435,0x043C,0x043D,0x0430,0x044F,0x20,0x043F,0x0430,0x043D,0x0435,0x043B,0x044C,0x20,0xB7,0x20,0x691C,0x8A3C | ForEach-Object { [char]$_ }))) {
    throw 'Windows media title did not preserve the Unicode metadata'
}
if ($session.GetPlaybackInfo().PlaybackStatus.ToString() -ne 'Playing') {
    throw 'Windows media controls did not report playback as active'
}
$thumbnail = Complete-Operation ($properties.Thumbnail.OpenReadAsync()) $thumbnailType
if (-not $thumbnail -or $streamType.GetProperty('Size').GetValue($thumbnail) -le 0) {
    throw 'Windows media artwork was empty'
}
[void][System.Runtime.InteropServices.Marshal]::ReleaseComObject($thumbnail)
if (-not (Complete-Operation ($session.TryPauseAsync()) ([bool]))) { throw 'Pause failed' }
$pauseDeadline = [DateTime]::UtcNow.AddSeconds(3)
while ($session.GetPlaybackInfo().PlaybackStatus.ToString() -ne 'Paused') {
    if ([DateTime]::UtcNow -gt $pauseDeadline) { throw 'Windows did not receive the paused state' }
    Start-Sleep -Milliseconds 50
}
if (-not (Complete-Operation ($session.TryPlayAsync()) ([bool]))) { throw 'Play failed' }
if (-not (Complete-Operation ($session.TrySkipNextAsync()) ([bool]))) { throw 'Next failed' }
if (-not (Complete-Operation ($session.TrySkipPreviousAsync()) ([bool]))) { throw 'Previous failed' }
Write-Output 'Windows published title, artist, album, artwork and playback state. It accepted Pause, Play, Next and Previous.'
