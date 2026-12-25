# DM32 工具箱 PC 版 · 打 Windows 单文件启动器（自带运行时，目标机不用装 Java）
#
# 需要 JDK 17（不是 JRE）：jpackage / jlink 都在 JDK 里。
# 用法：
#   $env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-17'
#   .\make-exe.ps1
# 产物：dist\DM32-Toolbox\DM32-Toolbox.exe（连同同目录 runtime\ 一起分发，整个文件夹压缩即可）
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

$javahome = $env:JAVA_HOME
if (-not $javahome) { throw '请先设置 JAVA_HOME 指向 JDK 17' }
$jpackage = Join-Path $javahome 'bin\jpackage.exe'
if (-not (Test-Path $jpackage)) { throw "JAVA_HOME 里没有 jpackage：$jpackage（装的是 JRE？要换成 JDK）" }

$jar = Join-Path $PSScriptRoot 'dist\dm32-pc.jar'
if (-not (Test-Path $jar)) {
  Write-Host '先编译出 jar'
  & (Join-Path $PSScriptRoot 'build.ps1')
}

# 只带真正用到的模块，整包约 69 MB；全带是 130 MB
$mods = 'java.base,java.desktop,java.logging,java.prefs,java.xml,java.naming,java.net.http,java.datatransfer,jdk.crypto.ec,jdk.unsupported'

$inp = Join-Path $PSScriptRoot 'dist\jpk-in'
$out = Join-Path $PSScriptRoot 'dist\exe'
if (Test-Path $inp) { Remove-Item $inp -Recurse -Force }
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory $inp, $out | Out-Null
Copy-Item $jar (Join-Path $inp 'dm32-pc.jar')

& $jpackage --type app-image --name 'DM32-Toolbox' --app-version '0.28.3' `
  --input $inp --main-jar 'dm32-pc.jar' --main-class 'Dm32Pc' --dest $out `
  --vendor 'BD7MSL' --description 'DM-32UV 工具箱 PC 版' `
  --add-modules $mods --java-options '-Xmx512m'

$app = Join-Path $out 'DM32-Toolbox'
$mb = [math]::Round(((Get-ChildItem $app -Recurse -File | Measure-Object Length -Sum).Sum / 1MB), 1)
Write-Host "OK -> $app\DM32-Toolbox.exe（整包 $mb MB）"
