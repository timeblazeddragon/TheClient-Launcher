# Makes build/app/TheClient.exe with the C# compiler that every Windows has.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot; $jar = Get-ChildItem "$root\build\libs" -Filter 'launcher-*.jar' | Select-Object -First 1
New-Item -ItemType Directory -Force "$root\build\app" | Out-Null
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:winexe /optimize "/out:$root\build\app\TheClient.exe" "/win32icon:$PSScriptRoot\icon.ico" "/resource:$($jar.FullName),$($jar.Name)" /r:System.Web.Extensions.dll /r:System.Windows.Forms.dll /r:System.Drawing.dll "$PSScriptRoot\Start.cs"
if ($LASTEXITCODE -ne 0) { throw 'TheClient.exe could not be built' }