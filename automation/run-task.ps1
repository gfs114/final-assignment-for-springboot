param(
    [Parameter(Mandatory)][string]$Task,
    [string]$Param
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'lib\desktop.ps1')

$taskFile = Join-Path $PSScriptRoot ('tasks\{0}.ps1' -f $Task)
if (-not (Test-Path $taskFile)) {
    Write-AutoLog -Task $Task -Message "任务不存在: $taskFile"
    exit 1
}

$splat = @{}
foreach ($item in $Param.Split(';')) {
    if (-not $item.Trim()) { continue }
    if ($item -match '^\s*([^=\s]+)\s*=\s*(.*)$') {
        $key = $matches[1]
        $value = $matches[2].Trim()
        if ($value -eq '') { $splat[$key] = $true } else { $splat[$key] = $value }
    }
    else {
        Write-AutoLog -Task $Task -Message "忽略无法解析的参数: $item"
    }
}

try {
    Write-AutoLog -Task $Task -Message '开始执行'
    & $taskFile @splat
    Write-AutoLog -Task $Task -Message '执行完成'
    exit 0
}
catch {
    Write-AutoLog -Task $Task -Message ("执行失败: {0}" -f $_.Exception.Message)
    exit 1
}
