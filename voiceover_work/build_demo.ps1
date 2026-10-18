param(
    [string]$AudioFolder = 'audio',
    [string]$OutputName = 'ScheduleHunter_Demo_Under5min.mp4'
)

$ErrorActionPreference = 'Stop'
$culture = [System.Globalization.CultureInfo]::InvariantCulture
$root = Split-Path -Parent $PSScriptRoot
$downloads = 'C:\Users\14273\Downloads'
$ffmpeg = 'C:\Users\14273\Downloads\ffmpeg-master-latest-win64-gpl-shared\ffmpeg-master-latest-win64-gpl-shared\bin\ffmpeg.exe'
$ffprobe = 'C:\Users\14273\Downloads\ffmpeg-master-latest-win64-gpl-shared\ffmpeg-master-latest-win64-gpl-shared\bin\ffprobe.exe'
$audioDirectory = Join-Path $PSScriptRoot $AudioFolder
$segmentDirectory = Join-Path $PSScriptRoot 'segments'
$output = Join-Path $root $OutputName

New-Item -ItemType Directory -Path $segmentDirectory -Force | Out-Null

$clips = @(
    @{ File = 'Screenrecording_20261018_193504.mp4'; Audio = 'Screenrecording_20261018_193504.wav'; Target = 29.0; Cuts = @(@{ Start = 3.0; End = 32.0 }) },
    @{ File = 'Screenrecording_20261018_193554.mp4'; Audio = 'Screenrecording_20261018_193554.wav'; Target = 29.0; Cuts = @(@{ Start = 0.0; End = 29.0 }) },
    @{ File = 'Screenrecording_20261018_194021.mp4'; Audio = 'Screenrecording_20261018_194021.wav'; Target = 25.0; Cuts = @(@{ Start = 0.0; End = 25.0 }) },
    @{ File = 'Screenrecording_20261018_194414.mp4'; Audio = 'Screenrecording_20261018_194414.wav'; Target = 37.0; Cuts = @(@{ Start = 0.0; End = 8.0 }, @{ Start = 26.0; End = 38.0 }, @{ Start = 62.0; End = 70.0 }, @{ Start = 79.0; End = 88.0 }) },
    @{ File = 'Screenrecording_20261018_194616.mp4'; Audio = 'Screenrecording_20261018_194616.wav'; Target = 26.0; Cuts = @(@{ Start = 7.0; End = 33.0 }) },
    @{ File = 'Screenrecording_20261018_195900.mp4'; Audio = 'Screenrecording_20261018_195900.wav'; Target = 17.0; Cuts = @(@{ Start = 0.0; End = 17.0 }) },
    @{ File = 'Screenrecording_20261018_200517.mp4'; Audio = 'Screenrecording_20261018_200517.wav'; Target = 32.0; Cuts = @(@{ Start = 0.0; End = 7.0 }, @{ Start = 27.0; End = 39.0 }, @{ Start = 55.0; End = 63.0 }, @{ Start = 70.0; End = 75.0 }) },
    @{ File = 'Screenrecording_20261018_202224.mp4'; Audio = 'Screenrecording_20261018_202224.wav'; Target = 19.0; Cuts = @(@{ Start = 1.0; End = 20.0 }) },
    @{ File = 'Screenrecording_20261018_202517.mp4'; Audio = 'Screenrecording_20261018_202517.wav'; Target = 25.0; Cuts = @(@{ Start = 0.0; End = 25.0 }) },
    @{ File = 'Screenrecording_20261018_202700.mp4'; Audio = 'Screenrecording_20261018_202700.wav'; Target = 19.0; Cuts = @(@{ Start = 3.0; End = 22.0 }) },
    @{ File = 'Screenrecording_20261018_202736.mp4'; Audio = 'Screenrecording_20261018_202736.wav'; Target = 20.0; Cuts = @(@{ Start = 4.0; End = 24.0 }) },
    @{ File = 'video_20261018_203238.mp4'; Audio = 'video_20261018_203238.wav'; Target = 15.0; Cuts = @(@{ Start = 1.0; End = 16.0 }) }
)

$segmentFiles = @()
for ($clipIndex = 0; $clipIndex -lt $clips.Count; $clipIndex++) {
    $clip = $clips[$clipIndex]
    $source = Join-Path $downloads $clip.File
    $audio = Join-Path $audioDirectory $clip.Audio
    $segment = Join-Path $segmentDirectory ('segment_{0:D2}.mp4' -f ($clipIndex + 1))
    $audioDuration = [double](& $ffprobe -v error -show_entries format=duration -of default=nw=1:nk=1 -- $audio)
    $tempo = $audioDuration / [double]$clip.Target
    $tempoText = $tempo.ToString('0.######', $culture)
    $targetText = ([double]$clip.Target).ToString('0.###', $culture)

    $videoFilters = @()
    $videoLabels = @()
    for ($cutIndex = 0; $cutIndex -lt $clip.Cuts.Count; $cutIndex++) {
        $start = ([double]$clip.Cuts[$cutIndex].Start).ToString('0.###', $culture)
        $end = ([double]$clip.Cuts[$cutIndex].End).ToString('0.###', $culture)
        $label = "v$cutIndex"
        $videoLabels += "[$label]"
        $videoFilters += "[0:v]trim=start=$start`:end=$end,setpts=PTS-STARTPTS,fps=30,scale=720:1600:flags=lanczos,format=yuv420p[$label]"
    }
    if ($clip.Cuts.Count -eq 1) {
        $videoFilters += "[v0]null[vout]"
    } else {
        $videoFilters += (($videoLabels -join '') + "concat=n=$($clip.Cuts.Count):v=1:a=0[vout]")
    }
    $videoFilters += "[1:a]atempo=$tempoText,apad,atrim=duration=$targetText,asetpts=PTS-STARTPTS[aout]"
    $filterGraph = $videoFilters -join ';'

    Write-Host ('Building segment {0}/{1}: {2}' -f ($clipIndex + 1), $clips.Count, $clip.File)
    & $ffmpeg -hide_banner -loglevel error -y -i $source -i $audio -filter_complex $filterGraph -map '[vout]' -map '[aout]' -t $targetText -c:v libx264 -preset veryfast -crf 23 -c:a aac -b:a 160k -ar 48000 -movflags +faststart $segment
    if ($LASTEXITCODE -ne 0) { throw "ffmpeg failed for $($clip.File)" }
    $segmentFiles += $segment
}

$concatList = Join-Path $segmentDirectory 'concat.txt'
$concatLines = $segmentFiles | ForEach-Object { "file '$($_.Replace("'", "''").Replace('\', '/'))'" }
[System.IO.File]::WriteAllLines($concatList, $concatLines, [System.Text.UTF8Encoding]::new($false))

Write-Host 'Joining final demo video...'
& $ffmpeg -hide_banner -loglevel error -y -f concat -safe 0 -i $concatList -c copy -movflags +faststart $output
if ($LASTEXITCODE -ne 0) { throw 'Final concat failed' }

$finalDuration = & $ffprobe -v error -show_entries format=duration -of default=nw=1:nk=1 -- $output
Write-Host "Created: $output"
Write-Host "Duration: $finalDuration seconds"
