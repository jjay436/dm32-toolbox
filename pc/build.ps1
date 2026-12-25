# DM32 工具箱 PC 版 · 构建（Windows PowerShell）
# 用法: $env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-17'; .\build.ps1
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

$javahome = $env:JAVA_HOME
if (-not $javahome) { throw '请先设置 JAVA_HOME 指向 JDK 17' }
$javac = Join-Path $javahome 'bin\javac.exe'
$jar   = Join-Path $javahome 'bin\jar.exe'

if (Test-Path out) { Remove-Item out -Recurse -Force }
if (Test-Path build) { Remove-Item build -Recurse -Force }
if (Test-Path dist) { Remove-Item dist -Recurse -Force }
New-Item -ItemType Directory out, dist | Out-Null

$src = Get-ChildItem -Path src -Filter *.java -Recurse | ForEach-Object { $_.FullName }
& $javac -encoding UTF-8 -cp 'lib\jSerialComm-2.11.0.jar' -d out @src
if ($LASTEXITCODE -ne 0) { throw 'javac 失败了，没有出 jar' }

New-Item -ItemType Directory build | Out-Null
Copy-Item -Path 'out\*' -Destination build -Recurse -Force
New-Item -ItemType Directory 'build\assets\firmware','build\assets\i18n' -Force | Out-Null
Copy-Item 'assets\firmware\catalog.json' 'build\assets\firmware\' -Force
Copy-Item 'assets\i18n\*.tsv' 'build\assets\i18n\' -Force
# 0.28: serial-update loader for OpenDMR 0x91 (3496 bytes into RAM)
if (Test-Path 'assets\updater.bin') { Copy-Item 'assets\updater.bin' 'build\assets\' -Force }
# 0.28.3: 关于页的赞赏码图（打成 /assets/tip_jay.png）
if (Test-Path 'assets\tip_jay.png') { Copy-Item 'assets\tip_jay.png' 'build\assets\' -Force }

Push-Location build
& $jar xf '..\lib\jSerialComm-2.11.0.jar'
Remove-Item 'META-INF\*.SF','META-INF\*.RSA','META-INF\*.DSA','META-INF\MANIFEST.MF' -Force -ErrorAction SilentlyContinue
Pop-Location

& $jar cfm 'dist\dm32-pc.jar' MANIFEST.MF -C build .
Remove-Item build -Recurse -Force
Write-Host 'OK -> dist\dm32-pc.jar'
