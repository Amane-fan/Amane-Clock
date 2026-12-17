# 只在新版本交付核验后运行，普通构建不触发清理。
[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)]
    [ValidatePattern('^\d+\.\d+\.\d+$')]
    [string] $Version
)

$ErrorActionPreference = 'Stop'
$build = Get-Item -LiteralPath (Join-Path $PSScriptRoot 'build')
$delivery = Get-Item -LiteralPath (Join-Path $build.FullName 'delivery')
foreach ($folder in @($build, $delivery)) {
    if ($folder.Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw "归档路径不能是链接：$folder"
    }
}
$tagType = git -C $PSScriptRoot cat-file -t "refs/tags/v$Version"
if ($LASTEXITCODE -ne 0 -or $tagType -ne 'tag') { throw "缺少附注标签 v$Version" }

$files = Get-ChildItem -LiteralPath $delivery.FullName -File
$current = $files | Where-Object { $_.Name -like "Amane-Clock-$Version-*.apk" -and $_.Length -gt 0 }
if (!$current) { throw "缺少 $Version 的归档 APK" }

foreach ($file in $files) {
    if ($file.Name -notmatch '^Amane-Clock-(\d+\.\d+\.\d+)-.+\.(apk|zip)$') { continue }
    if ([version]$Matches[1] -ge [version]$Version) { continue }
    if ($PSCmdlet.ShouldProcess($file.FullName, '清理旧版归档')) {
        Remove-Item -LiteralPath $file.FullName
    }
}
