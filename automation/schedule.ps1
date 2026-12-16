[CmdletBinding()]
param(
    [ValidateSet('menu', 'list', 'add', 'remove', 'run')]
    [string]$Action = 'menu',

    [string]$Task,
    [string]$Name,
    [ValidateSet('Daily', 'Weekly')]
    [string]$Frequency = 'Daily',
    [string]$At,
    [string[]]$DaysOfWeek,
    [string]$Param
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$taskRoot = Join-Path $root 'tasks'
$runTask = Join-Path $root 'run-task.ps1'
$prefix = 'LocalAuto-'

function Get-AutoTask {
    Get-ChildItem -Path $taskRoot -Filter '*.ps1' | ForEach-Object {
        $ast = (Get-Command $_.FullName).ScriptBlock.Ast
        $parameters = if ($ast.ParamBlock) {
            $ast.ParamBlock.Parameters | ForEach-Object {
                if ($_.StaticType -eq [switch]) {
                    $default = '(开关)'
                }
                elseif ($_.DefaultValue) {
                    $default = $_.DefaultValue.Extent.Text
                }
                else {
                    $default = '(必填)'
                }
                '{0}={1}' -f $_.Name.VariablePath.UserPath, $default
            }
        }
        [pscustomobject]@{
            Name       = $_.BaseName
            Parameters = ($parameters -join '; ')
        }
    }
}

function Get-AutoSchedule {
    Get-ScheduledTask | Where-Object { $_.Actions.Arguments -like "*$runTask*" } | ForEach-Object {
        $info = $_ | Get-ScheduledTaskInfo
        [pscustomobject]@{
            Name       = $_.TaskName
            State      = $_.State
            NextRun    = $info.NextRunTime
            LastRun    = $info.LastRunTime
            LastResult = $info.LastTaskResult
        }
    }
}

function ConvertTo-DayOfWeek {
    param([Parameter(Mandatory)][string[]]$Days)

    $map = @{
        '1' = 'Monday';    '2' = 'Tuesday';   '3' = 'Wednesday'; '4' = 'Thursday'
        '5' = 'Friday';    '6' = 'Saturday';  '7' = 'Sunday'
        '周一' = 'Monday'; '周二' = 'Tuesday'; '周三' = 'Wednesday'; '周四' = 'Thursday'
        '周五' = 'Friday'; '周六' = 'Saturday'; '周日' = 'Sunday'
    }
    $names = [System.Enum]::GetNames([System.DayOfWeek])

    foreach ($day in ($Days -split '[,，]')) {
        $key = $day.Trim()
        if (-not $key) { continue }
        if ($map.ContainsKey($key)) {
            $map[$key]
        }
        else {
            $matched = $names | Where-Object { $_ -eq $key }
            if (-not $matched) { throw "无法识别的星期: $day" }
            $matched
        }
    }
}

function Register-AutoSchedule {
    param(
        [Parameter(Mandatory)][string]$Task,
        [string]$Name,
        [Parameter(Mandatory)][ValidateSet('Daily', 'Weekly')][string]$Frequency,
        [Parameter(Mandatory)][string]$At,
        [string[]]$DaysOfWeek,
        [string]$Param
    )

    if (-not (Test-Path (Join-Path $taskRoot "$Task.ps1"))) {
        throw "任务不存在: $Task"
    }

    $time = [datetime]::MinValue
    $format = [System.Globalization.CultureInfo]::InvariantCulture
    if (-not [datetime]::TryParseExact($At, 'HH:mm', $format, [System.Globalization.DateTimeStyles]::None, [ref]$time)) {
        throw "时间格式应为 HH:mm，例如 09:30（当前输入: $At）"
    }
    if ($Frequency -eq 'Weekly') {
        if (-not $DaysOfWeek) { throw '每周计划必须指定星期' }
        $trigger = New-ScheduledTaskTrigger -Weekly -DaysOfWeek (ConvertTo-DayOfWeek $DaysOfWeek) -At $time
    }
    else {
        $trigger = New-ScheduledTaskTrigger -Daily -At $time
    }

    $arguments = @(
        '-NoProfile', '-ExecutionPolicy', 'Bypass', '-WindowStyle', 'Hidden'
        '-File', "`"$runTask`"", '-Task', $Task
    )
    if ($Param) {
        if ($Param -match '"') { throw "参数不能包含双引号: $Param" }
        $arguments += @('-Param', "`"$Param`"")
    }

    $action = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument ($arguments -join ' ') -WorkingDirectory $root
    # 桌面操作必须跑在当前登录用户的交互会话里，不能用 SYSTEM 或后台会话
    $principal = New-ScheduledTaskPrincipal -UserId ([System.Security.Principal.WindowsIdentity]::GetCurrent().Name) -LogonType Interactive -RunLevel Limited
    $settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries

    if (-not $Name) { $Name = "$prefix$Task" }
    Register-ScheduledTask -TaskName $Name -Action $action -Trigger $trigger -Settings $settings -Principal $principal -Force | Out-Null
    Write-Host "已注册计划任务: $Name ($Frequency $At)"
}

function Unregister-AutoSchedule {
    param([Parameter(Mandatory)][string]$Name)

    Unregister-ScheduledTask -TaskName $Name -Confirm:$false
    Write-Host "已删除计划任务: $Name"
}

function Invoke-AutoTask {
    param(
        [Parameter(Mandatory)][string]$Task,
        [string]$Param
    )

    $arguments = @{ Task = $Task }
    if ($Param) { $arguments['Param'] = $Param }
    & $runTask @arguments
}

function Add-ScheduleFromPrompt {
    $tasks = @(Get-AutoTask)
    if (-not $tasks) {
        Write-Host 'tasks 目录下没有任务'
        return
    }

    for ($i = 0; $i -lt $tasks.Count; $i++) {
        Write-Host ('{0}. {1}   {2}' -f ($i + 1), $tasks[$i].Name, $tasks[$i].Parameters)
    }
    $index = [int](Read-Host '选择任务编号')
    if ($index -lt 1 -or $index -gt $tasks.Count) { throw '无效的任务编号' }
    $task = $tasks[$index - 1].Name

    $frequency = if ((Read-Host '频率: 1=每天 2=每周') -eq '2') { 'Weekly' } else { 'Daily' }
    $at = Read-Host '时间 (HH:mm)'
    $days = if ($frequency -eq 'Weekly') { (Read-Host '星期 (如 周一,周三 或 1,3)').Split(',') } else { $null }
    $paramText = Read-Host '参数 (key=value;key2=value2，直接回车用默认值)'
    $name = Read-Host "计划名称 (默认 $prefix$task)"

    Register-AutoSchedule -Task $task -Name $name -Frequency $frequency -At $at -DaysOfWeek $days -Param $paramText
}

function Remove-ScheduleFromPrompt {
    $schedules = @(Get-AutoSchedule)
    if (-not $schedules) {
        Write-Host '没有已注册的计划'
        return
    }

    for ($i = 0; $i -lt $schedules.Count; $i++) {
        Write-Host ('{0}. {1}  下次: {2}' -f ($i + 1), $schedules[$i].Name, $schedules[$i].NextRun)
    }
    $index = [int](Read-Host '选择要删除的编号')
    if ($index -lt 1 -or $index -gt $schedules.Count) { throw '无效的编号' }

    Unregister-AutoSchedule -Name $schedules[$index - 1].Name
}

function Run-TaskFromPrompt {
    $tasks = @(Get-AutoTask)
    for ($i = 0; $i -lt $tasks.Count; $i++) {
        Write-Host ('{0}. {1}   {2}' -f ($i + 1), $tasks[$i].Name, $tasks[$i].Parameters)
    }
    $index = [int](Read-Host '选择任务编号')
    if ($index -lt 1 -or $index -gt $tasks.Count) { throw '无效的任务编号' }

    $paramText = Read-Host '参数 (key=value;key2=value2，直接回车用默认值)'
    Invoke-AutoTask -Task $tasks[$index - 1].Name -Param $paramText
}

function Show-Menu {
    while ($true) {
        Write-Host ''
        Write-Host '===== 本地自动化 ====='
        Write-Host '1. 查看可用任务'
        Write-Host '2. 查看已注册的定时计划'
        Write-Host '3. 新增定时计划'
        Write-Host '4. 删除定时计划'
        Write-Host '5. 立即执行任务'
        Write-Host '0. 退出'

        $choice = Read-Host '请选择'
        if ($choice -eq '0') { return }
        if (-not $choice -and [Console]::IsInputRedirected) { return }

        try {
            switch ($choice) {
                '1' { Get-AutoTask | Format-Table -AutoSize }
                '2' { Get-AutoSchedule | Format-Table -AutoSize }
                '3' { Add-ScheduleFromPrompt }
                '4' { Remove-ScheduleFromPrompt }
                '5' { Run-TaskFromPrompt }
                default { Write-Host '无效选项' }
            }
        }
        catch {
            Write-Host "错误: $($_.Exception.Message)"
        }
    }
}

switch ($Action) {
    'menu' { Show-Menu }
    'list' {
        Write-Host '--- 可用任务 ---'
        Get-AutoTask | Format-Table -AutoSize
        Write-Host '--- 已注册计划 ---'
        Get-AutoSchedule | Format-Table -AutoSize
    }
    'add' { Register-AutoSchedule -Task $Task -Name $Name -Frequency $Frequency -At $At -DaysOfWeek $DaysOfWeek -Param $Param }
    'remove' { Unregister-AutoSchedule -Name $Name }
    'run' { Invoke-AutoTask -Task $Task -Param $Param }
}
