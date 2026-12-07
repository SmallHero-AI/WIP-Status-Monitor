<#
.SYNOPSIS
    一鍵自動設定可攜式 JDK 17 / Gradle 8.7 / Android SDK 34（安裝於 E:\AndroidToolchain，不佔用 C 槽）並自動測試與產出 APK。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\build_apk.ps1
#>
[CmdletBinding()]
param(
    [string]$ToolchainRoot = "E:\AndroidToolchain",
    [switch]$GenerateWrapper
)

$ErrorActionPreference = "Stop"
$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path

function Ensure-Directory([string]$Path) {
    if (-not (Test-Path $Path)) {
        New-Item -ItemType Directory -Path $Path -Force | Out-Null
    }
}

function Download-File([string]$Url, [string]$Dest) {
    Write-Host "下載中: $Url" -ForegroundColor Cyan
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    $ProgressPreference = 'SilentlyContinue'
    Invoke-WebRequest -Uri $Url -OutFile $Dest -UseBasicParsing
}

Ensure-Directory $ToolchainRoot
$DownloadsDir = Join-Path $ToolchainRoot "downloads"
Ensure-Directory $DownloadsDir

# 1. Portable JDK 17 (Adoptium Temurin)
$JdkHome = Join-Path $ToolchainRoot "jdk17"
$JavaExe = Get-ChildItem -Path $JdkHome -Filter "java.exe" -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $JavaExe) {
    $JdkZip = Join-Path $DownloadsDir "temurin17.zip"
    if (-not (Test-Path $JdkZip)) {
        Download-File "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse" $JdkZip
    }
    Write-Host "解壓縮 JDK 17 至 $JdkHome ..." -ForegroundColor Yellow
    Ensure-Directory $JdkHome
    Expand-Archive -Path $JdkZip -DestinationPath $JdkHome -Force
    $JavaExe = Get-ChildItem -Path $JdkHome -Filter "java.exe" -Recurse | Select-Object -First 1
}
$env:JAVA_HOME = Split-Path (Split-Path $JavaExe.FullName -Parent) -Parent
Write-Host "使用 JAVA_HOME = $($env:JAVA_HOME)" -ForegroundColor Green

# 2. Portable Gradle 8.7
$GradleRoot = Join-Path $ToolchainRoot "gradle"
$GradleBin = Join-Path $GradleRoot "gradle-8.7\bin\gradle.bat"
if (-not (Test-Path $GradleBin)) {
    $GradleZip = Join-Path $DownloadsDir "gradle-8.7-bin.zip"
    if (-not (Test-Path $GradleZip)) {
        Download-File "https://services.gradle.org/distributions/gradle-8.7-bin.zip" $GradleZip
    }
    Write-Host "解壓縮 Gradle 8.7 至 $GradleRoot ..." -ForegroundColor Yellow
    Ensure-Directory $GradleRoot
    Expand-Archive -Path $GradleZip -DestinationPath $GradleRoot -Force
}

$env:GRADLE_USER_HOME = Join-Path $ToolchainRoot "gradle-home"
Ensure-Directory $env:GRADLE_USER_HOME

# 3. Android SDK Command-line Tools + Platform 34 + Build-Tools 34.0.0
$AndroidSdk = Join-Path $ToolchainRoot "android-sdk"
$CmdLineToolsLatest = Join-Path $AndroidSdk "cmdline-tools\latest"
$SdkManager = Join-Path $CmdLineToolsLatest "bin\sdkmanager.bat"

if (-not (Test-Path $SdkManager)) {
    $CmdZip = Join-Path $DownloadsDir "commandlinetools-win.zip"
    if (-not (Test-Path $CmdZip)) {
        Download-File "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip" $CmdZip
    }
    Write-Host "安裝 Android Command-line Tools 至 $CmdLineToolsLatest ..." -ForegroundColor Yellow
    $TempExtract = Join-Path $DownloadsDir "cmdline-temp"
    if (Test-Path $TempExtract) { Remove-Item $TempExtract -Recurse -Force }
    Expand-Archive -Path $CmdZip -DestinationPath $TempExtract -Force
    Ensure-Directory (Split-Path $CmdLineToolsLatest -Parent)
    if (Test-Path $CmdLineToolsLatest) { Remove-Item $CmdLineToolsLatest -Recurse -Force }
    Move-Item -Path (Join-Path $TempExtract "cmdline-tools") -Destination $CmdLineToolsLatest
    Remove-Item $TempExtract -Recurse -Force
}

$env:ANDROID_HOME = $AndroidSdk
$env:ANDROID_SDK_ROOT = $AndroidSdk
$env:PATH = "$($env:JAVA_HOME)\bin;$($CmdLineToolsLatest)\bin;$($AndroidSdk)\platform-tools;$($env:PATH)"

$Platform34 = Join-Path $AndroidSdk "platforms\android-34"
$BuildTools34 = Join-Path $AndroidSdk "build-tools\34.0.0"
if (-not (Test-Path $Platform34) -or -not (Test-Path $BuildTools34)) {
    Write-Host "接受 Android SDK 授權並安裝 android-34 / build-tools;34.0.0 ..." -ForegroundColor Yellow
    $YesLines = (@("y") * 20) -join "`n"
    $YesLines | & $SdkManager "--sdk_root=$AndroidSdk" --licenses | Out-Null
    & $SdkManager "--sdk_root=$AndroidSdk" "platform-tools" "platforms;android-34" "build-tools;34.0.0"
    if ($LASTEXITCODE -ne 0) {
        throw "sdkmanager 安裝失敗 (ExitCode=$LASTEXITCODE)"
    }
}

# 4. Write local.properties
$LocalPropsPath = Join-Path $ProjectDir "local.properties"
$EscapedSdk = $AndroidSdk.Replace("\", "/")
Set-Content -Path $LocalPropsPath -Value "sdk.dir=$EscapedSdk" -Encoding ASCII

# 5. Build & Run Unit Tests
Push-Location $ProjectDir
try {
    if ($GenerateWrapper -and -not (Test-Path (Join-Path $ProjectDir "gradlew.bat"))) {
        Write-Host "產生 Gradle Wrapper (8.7) ..." -ForegroundColor Cyan
        & $GradleBin wrapper --gradle-version 8.7 --no-daemon
        if ($LASTEXITCODE -ne 0) { throw "產生 Gradle Wrapper 失敗" }
    }

    Write-Host "執行單元測試與建置 Debug APK ..." -ForegroundColor Cyan
    & $GradleBin testDebugUnitTest assembleDebug --no-daemon
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle 建置失敗 (ExitCode=$LASTEXITCODE)"
    }

    $ApkSource = Join-Path $ProjectDir "app\build\outputs\apk\debug\app-debug.apk"
    if (-not (Test-Path $ApkSource)) {
        throw "找不到產出的 APK：$ApkSource"
    }

    $OutputDir = Join-Path $ProjectDir "output"
    Ensure-Directory $OutputDir
    $ApkDest = Join-Path $OutputDir "BilliardPathPractice-debug.apk"
    Copy-Item -Path $ApkSource -Destination $ApkDest -Force

    $SizeMB = [math]::Round((Get-Item $ApkDest).Length / 1MB, 2)
    Write-Host "`nAPK 建置成功！" -ForegroundColor Green
    Write-Host "輸出檔案：$($ApkDest) ($($SizeMB) MB)" -ForegroundColor Green
}
finally {
    Pop-Location
}
