# Installs the built TheClient.exe on a build computer, looks at everything it made, starts it once and removes it again.
$ErrorActionPreference = 'Stop'
$new = "$(Split-Path $PSScriptRoot)\build\app\TheClient.exe"; $exe = "$env:LOCALAPPDATA\Programs\TheClient\TheClient.exe"
$link = "$env:APPDATA\Microsoft\Windows\Start Menu\Programs\TheClient.lnk"; $key = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\TheClient'; $id = 'TimeBlazedDragon.TheClient'
function Assert($ok, $what) { if ($ok) { "ok      $what" } else { throw "FAILED  $what" } }
$p = Start-Process $new -ArgumentList '--install', '--quiet' -PassThru -Wait
Assert ($p.ExitCode -eq 0) 'installing ends well'
Assert (Test-Path $exe) 'the app is in its place'
Assert (Test-Path $link) 'the Start menu entry is there'
Assert ((Get-ItemProperty $key).DisplayName -eq 'TheClient') 'Settings > Apps lists it'
$item = (New-Object -ComObject Shell.Application).NameSpace((Split-Path $link)).ParseName('TheClient.lnk')
Assert ($item.ExtendedProperty('System.AppUserModel.ID') -eq $id) 'the entry carries the name for the taskbar'
Start-Process $link
$w = $null; for ($i = 0; $i -lt 180 -and -not $w; $i++) { Start-Sleep 1; $w = Get-Process javaw -ErrorAction SilentlyContinue | Where-Object MainWindowTitle -eq 'TheClient' }
Assert $w 'the window opens'
Start-Sleep 3; Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes; $A = [Windows.Automation.AutomationElement]
$bar = $A::RootElement.FindFirst('Children', (New-Object Windows.Automation.PropertyCondition($A::ClassNameProperty, 'Shell_TrayWnd')))
if ($bar) { $bar.FindAll('Descendants', [Windows.Automation.Condition]::TrueCondition) | Where-Object { "$($_.Current.Name)$($_.Current.AutomationId)" -match 'TheClient' } | ForEach-Object { "taskbar $($_.Current.AutomationId) = $($_.Current.Name)" } } else { 'taskbar: this computer has none' }
$w | ForEach-Object { $null = $_.CloseMainWindow(); $null = $_.WaitForExit(10000) }
$p = Start-Process $exe -ArgumentList '--uninstall', '--quiet' -PassThru -Wait; Start-Sleep 6
Assert ($p.ExitCode -eq 0) 'removing ends well'
Assert (-not (Test-Path $exe) -and -not (Test-Path $link) -and -not (Test-Path $key)) 'nothing of the app is left'
Assert (Test-Path "$env:APPDATA\TheClient") 'the folder with the worlds stays'