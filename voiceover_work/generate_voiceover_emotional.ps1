$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Media.SpeechSynthesis.SpeechSynthesizer, Windows.Media.SpeechSynthesis, ContentType = WindowsRuntime]
$null = [Windows.Media.SpeechSynthesis.SpeechSynthesisStream, Windows.Media.SpeechSynthesis, ContentType = WindowsRuntime]

function Await-WinRtOperation($operation, [Type]$resultType) {
    $method = [System.WindowsRuntimeSystemExtensions].GetMethods() |
        Where-Object { $_.Name -eq 'AsTask' -and $_.IsGenericMethod -and $_.GetParameters().Count -eq 1 } |
        Select-Object -First 1
    $task = $method.MakeGenericMethod($resultType).Invoke($null, @($operation))
    $task.Wait()
    return $task.Result
}

$scriptDirectory = if ($PSScriptRoot) { $PSScriptRoot } else { Join-Path (Get-Location).Path 'voiceover_work' }
$outputDirectory = Join-Path $scriptDirectory 'audio_emotional'
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null

$voice = [Windows.Media.SpeechSynthesis.SpeechSynthesizer]::AllVoices |
    Where-Object { $_.DisplayName -like '*Yaoyao*' } |
    Select-Object -First 1
if (-not $voice) { throw 'Microsoft Yaoyao voice is unavailable.' }

$items = @(
    @{ Name = 'Screenrecording_20261018_193504'; Text = '首先进入设置页，配置电脑端的后端服务器地址，并完成连接测试。应用支持本地日程提醒、系统通知监听和系统日历同步。开启通知监听后，来自扣扣、微信和短信的新消息，会先在手机本地完成隐私过滤，再交给人工智能识别。所有识别结果都会进入候选区，等待用户确认，不会擅自创建日程。'; Rate = '+7%'; Pitch = '+1%' },
    @{ Name = 'Screenrecording_20261018_193554'; Text = '在首页直接输入，明天下午八点在食堂吃饭。系统会从自然语言中提取日期、时间、地点和行为，并生成候选日程。确认后，日程立即写入应用。切换到日历页，可以在十月十九日看到晚上八点的吃饭安排，地点也被正确识别为食堂。接下来还可以继续输入相对时间表达，整个过程不需要手动填写表单。'; Rate = '+6%'; Pitch = '+2%' },
    @{ Name = 'Screenrecording_20261018_194021'; Text = '日程猎人同样支持相对时间。输入，十分钟后去睡觉，系统会以当前时间为基准完成精确换算，并识别睡觉这一行为。确认后，任务马上进入今日日程，并显示即将开始。随后可以继续输入新的会议安排，系统会保持前一条日程不受影响，为后续的冲突检测做好准备。'; Rate = '+6%'; Pitch = '+2%' },
    @{ Name = 'Screenrecording_20261018_194414'; Text = '当新日程与已有安排发生时间重叠时，系统会立即给出冲突警告，而不是直接写入。这里先创建项目会议和答辩，再输入同一时段的党员会议。候选卡片会明确标记有冲突，同时列出可以使用的替代时间。用户可以选择修改、查找空档、稍后处理或忽略。确认前，原有日程不会被改变，从而避免错误覆盖和重复安排。'; Rate = '+5%'; Pitch = '+1%' },
    @{ Name = 'Screenrecording_20261018_194616'; Text = '除了手动输入，应用还支持从备忘录直接分享文本。选中，后天下午三点在图书馆展开讲座，通过系统分享菜单发送到日程猎人。应用会自动读取分享内容，识别出讲座、下午三点和图书馆，生成待确认候选。确认后，十月二十日的日历中就会出现这条讲座日程。'; Rate = '+6%'; Pitch = '+2%' },
    @{ Name = 'Screenrecording_20261018_195900'; Text = '应用退到后台后，通知监听仍能工作。扣扣收到包含明确时间和行为的消息，日程猎人会自动生成候选提醒。确认后，班会安排立即写入日历；普通聊天和敏感信息不会被处理。'; Rate = '+5%'; Pitch = '+1%' },
    @{ Name = 'Screenrecording_20261018_200517'; Text = '所有来自通知的识别结果，都会集中进入候选日程页面。每张卡片都会显示事件名称、时间、来源和置信度。用户可以直接确认，也可以修改标题、日期、时间和地点。暂时不想处理时，可以选择十分钟后或一小时后再次提醒。无关内容则可以忽略。候选机制让自动识别保持高效率，同时把最终决定权留给用户。'; Rate = '+6%'; Pitch = '+1%' },
    @{ Name = 'Screenrecording_20261018_202224'; Text = '当系统收到同一日程的新时间通知时，不会重复创建，而是识别为变更候选。这里原来的班会是下午两点，新消息通知改到下午四点。确认变更后，原日程自动更新到十六点，标题和地点保持不变，页面也会实时刷新。'; Rate = '+6%'; Pitch = '+2%' },
    @{ Name = 'Screenrecording_20261018_202517'; Text = '已创建的日程可以随时编辑。打开详情后，可以修改标题、开始时间、结束时间和地点。保存时，应用会重新建立本地提醒，并同步更新相关数据。日历页会立即反映改期后的结果。如果将日程移到其他日期，原日期中的记录也会同步消失。'; Rate = '+6%'; Pitch = '+1%' },
    @{ Name = 'Screenrecording_20261018_202700'; Text = '日程猎人还可以与安卓系统日历联动。应用内确认的吃饭日程会同步写入系统日历，包含开始时间和提醒。这样即使不打开日程猎人，也能在手机自带日历中查看安排，并继续使用系统级提醒能力。'; Rate = '+5%'; Pitch = '+2%' },
    @{ Name = 'Screenrecording_20261018_202736'; Text = '超过结束时间并且没有完成的任务，会自动移动到已过期日程，避免继续占用今天的时间线。用户可以单独查看历史任务，也可以点击清空全部，一键删除所有过期记录。清理完成后，页面会实时更新，不需要刷新应用。'; Rate = '+6%'; Pitch = '+1%' },
    @{ Name = 'video_20261018_203238'; Text = '完成任务后，在详情中点击完成，状态会立即更新，并取消后续提醒。日程猎人由此形成从智能解析、候选确认，到通知、日历与归档的完整闭环。'; Rate = '+3%'; Pitch = '+2%' }
)

foreach ($item in $items) {
    $escaped = [System.Security.SecurityElement]::Escape($item.Text)
    $phrased = $escaped.Replace('。', "。<break time='260ms'/>").Replace('；', "；<break time='170ms'/>").Replace('，', "，<break time='70ms'/>")
    $ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='zh-CN'><prosody rate='$($item.Rate)' pitch='$($item.Pitch)'>$phrased</prosody></speak>"
    $synth = New-Object Windows.Media.SpeechSynthesis.SpeechSynthesizer
    $synth.Voice = $voice
    try {
        $stream = Await-WinRtOperation ($synth.SynthesizeSsmlToStreamAsync($ssml)) ([Windows.Media.SpeechSynthesis.SpeechSynthesisStream])
        $destination = Join-Path $outputDirectory ($item.Name + '.wav')
        $sourceStream = [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($stream)
        $fileStream = [System.IO.File]::Create($destination)
        try { $sourceStream.CopyTo($fileStream) } finally { $fileStream.Dispose(); $sourceStream.Dispose(); $stream.Dispose() }
        Write-Host ('Generated: ' + $destination)
    } finally {
        $synth.Dispose()
    }
}
