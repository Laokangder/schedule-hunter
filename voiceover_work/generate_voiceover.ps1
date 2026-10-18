$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech

$scriptDirectory = if ($PSScriptRoot) { $PSScriptRoot } else { Join-Path (Get-Location).Path 'voiceover_work' }
$outputDirectory = Join-Path $scriptDirectory 'audio'
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null

$items = @(
    @{ Name = 'Screenrecording_20261018_193504'; Text = '首先进入设置页，配置电脑端的后端服务器地址，并完成连接测试。应用支持本地日程提醒、系统通知监听和系统日历同步。开启通知监听后，来自扣扣、微信和短信的新消息，会先在手机本地完成隐私过滤，再交给人工智能识别。所有识别结果都会进入候选区，等待用户确认，不会擅自创建日程。' },
    @{ Name = 'Screenrecording_20261018_193554'; Text = '在首页直接输入，明天下午八点在食堂吃饭。系统会从自然语言中提取日期、时间、地点和行为，并生成候选日程。确认后，日程立即写入应用。切换到日历页，可以在十月十九日看到晚上八点的吃饭安排，地点也被正确识别为食堂。接下来还可以继续输入相对时间表达，整个过程不需要手动填写表单。' },
    @{ Name = 'Screenrecording_20261018_194021'; Text = '日程猎人同样支持相对时间。输入，十分钟后去睡觉，系统会以当前时间为基准完成精确换算，并识别睡觉这一行为。确认后，任务马上进入今日日程，并显示即将开始。随后可以继续输入新的会议安排，系统会保持前一条日程不受影响，为后续的冲突检测做好准备。' },
    @{ Name = 'Screenrecording_20261018_194414'; Text = '当新日程与已有安排发生时间重叠时，系统会立即给出冲突警告，而不是直接写入。这里先创建项目会议和答辩，再输入同一时段的党员会议。候选卡片会明确标记有冲突，同时列出可以使用的替代时间。用户可以选择修改、查找空档、稍后处理或忽略。确认前，原有日程不会被改变，从而避免错误覆盖和重复安排。' },
    @{ Name = 'Screenrecording_20261018_194616'; Text = '除了手动输入，应用还支持从备忘录直接分享文本。选中，后天下午三点在图书馆展开讲座，通过系统分享菜单发送到日程猎人。应用会自动读取分享内容，识别出讲座、下午三点和图书馆，生成待确认候选。确认后，十月二十日的日历中就会出现这条讲座日程。' },
    @{ Name = 'Screenrecording_20261018_195900'; Text = '应用退到后台后，通知监听仍能工作。扣扣收到包含明确时间和行为的消息，日程猎人会自动生成候选提醒。确认后，班会安排立即写入日历；普通聊天和敏感信息不会被处理。' },
    @{ Name = 'Screenrecording_20261018_200517'; Text = '所有来自通知的识别结果，都会集中进入候选日程页面。每张卡片都会显示事件名称、时间、来源和置信度。用户可以直接确认，也可以修改标题、日期、时间和地点。暂时不想处理时，可以选择十分钟后或一小时后再次提醒。无关内容则可以忽略。候选机制让自动识别保持高效率，同时把最终决定权留给用户。' },
    @{ Name = 'Screenrecording_20261018_202224'; Text = '收到包含班会时间和地点的扣扣通知后，应用自动生成候选卡片。用户可以先核对解析结果，再点击确认添加。确认完成后，候选会转为正式日程，并立即出现在对应日期的时间线上，整个页面无需手动刷新。' },
    @{ Name = 'Screenrecording_20261018_202517'; Text = '已创建的日程可以随时编辑。打开详情后，可以修改标题、开始时间、结束时间和地点。保存时，应用会重新建立本地提醒，并同步更新相关数据。日历页会立即反映改期后的结果。如果将日程移到其他日期，原日期中的记录也会同步消失。' },
    @{ Name = 'Screenrecording_20261018_202700'; Text = '日程猎人还可以与安卓系统日历联动。应用内确认的吃饭日程会同步写入系统日历，包含开始时间和提醒。这样即使不打开日程猎人，也能在手机自带日历中查看安排，并继续使用系统级提醒能力。' },
    @{ Name = 'Screenrecording_20261018_202736'; Text = '超过结束时间并且没有完成的任务，会自动移动到已过期日程，避免继续占用今天的时间线。用户可以单独查看历史任务，也可以点击清空全部，一键删除所有过期记录。清理完成后，页面会实时更新，不需要刷新应用。' },
    @{ Name = 'video_20261018_203238'; Text = '完成任务后，在详情中点击完成，状态会立即更新，并取消后续提醒。日程猎人由此形成从智能解析、候选确认，到通知、日历与归档的完整闭环。' }
)

foreach ($item in $items) {
    $destination = Join-Path $outputDirectory ($item.Name + '.wav')
    $speaker = New-Object System.Speech.Synthesis.SpeechSynthesizer
    try {
        $speaker.SelectVoice('Microsoft Huihui Desktop')
        $speaker.Rate = 0
        $speaker.Volume = 100
        $speaker.SetOutputToWaveFile($destination)
        $speaker.Speak($item.Text)
    } finally {
        $speaker.Dispose()
    }
}
