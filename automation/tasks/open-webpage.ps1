param(
    [string]$Url = 'https://example.com',
    [int]$WaitSeconds = 5,
    [switch]$NoScreenshot,
    [string]$OutputDir = (Join-Path (Split-Path -Parent $PSScriptRoot) 'output\screenshots')
)

$ErrorActionPreference = 'Stop'
. (Join-Path (Split-Path -Parent $PSScriptRoot) 'lib\desktop.ps1')

Write-AutoLog -Task 'open-webpage' -Message "打开网页: $Url"
Open-Url -Url $Url -WaitSeconds $WaitSeconds

if (-not $NoScreenshot) {
    $path = Join-Path $OutputDir ('webpage-{0}.png' -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
    Save-Screenshot -Path $path
    Write-AutoLog -Task 'open-webpage' -Message "截图已保存: $path"
}
