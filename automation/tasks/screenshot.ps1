param(
    [string]$OutputDir = (Join-Path (Split-Path -Parent $PSScriptRoot) 'output\screenshots')
)

$ErrorActionPreference = 'Stop'
. (Join-Path (Split-Path -Parent $PSScriptRoot) 'lib\desktop.ps1')

$path = Join-Path $OutputDir ('{0}.png' -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
Save-Screenshot -Path $path
Write-AutoLog -Task 'screenshot' -Message "截图已保存: $path"
