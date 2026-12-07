# Windows Packaging Script for libmpv
# Bundles mpv.dll with the application for distribution

param(
    [string]$OutputDir = "build\windows",
    [string]$JardPath = "build\libs"
)

Write-Host "=== Bundling mpv for Windows ===" -ForegroundColor Green

# Create output directory
New-Item -ItemType Directory -Force -Path "$OutputDir" | Out-Null
New-Item -ItemType Directory -Force -Path "$OutputDir\lib" | Out-Null

# Check for mpv.dll
$mpvSource = Get-ChildItem -Path "C:\Program Files\mpv\mpv.dll" -ErrorAction SilentlyContinue

if ($mpvSource) {
    Write-Host "Found system mpv.dll, copying..." -ForegroundColor Yellow
    Copy-Item -Path $mpvSource.FullName -Destination "$OutputDir\lib\mpv.dll" -Force
} else {
    Write-Host "mpv.dll not found on system, downloading..." -ForegroundColor Yellow
    
    # Download latest release
    $releasePage = Invoke-RestMethod -Uri "https://api.github.com/repos/stax97/mpv-windows-build/releases/latest"
    $asset = $releasePage.assets | Where-Object { $_.name -like "*.zip" -and $_.name -notlike "*dev*" }
    
    if ($asset) {
        $zipPath = "$env:TEMP\mpv-windows.zip"
        Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $zipPath
        
        Expand-Archive -Path $zipPath -DestinationPath "$OutputDir\temp" -Force
        
        # Find mpv.dll in extracted files
        $mpvDll = Get-ChildItem -Path "$OutputDir\temp" -Filter "mpv.dll" -Recurse -ErrorAction SilentlyContinue
        
        if ($mpvDll) {
            Copy-Item -Path $mpvDll[0].FullName -Destination "$OutputDir\lib\mpv.dll" -Force
            Write-Host "✓ mpv.dll extracted and copied" -ForegroundColor Green
        } else {
            Write-Host "ERROR: Could not find mpv.dll in release" -ForegroundColor Red
            exit 1
        }
        
        Remove-Item -Path "$OutputDir\temp" -Recurse -Force
        Remove-Item -Path $zipPath -Force
    } else {
        Write-Host "ERROR: Could not find mpv release" -ForegroundColor Red
        exit 1
    }
}

# Copy JAR file
if (Test-Path "$JardPath\*.jar") {
    Copy-Item -Path "$JardPath\*.jar" -Destination "$OutputDir\csd.jar" -Force
    Write-Host "✓ Application JAR copied" -ForegroundColor Green
}

# Create launcher batch file
$launcherscript = @"
@echo off
set DIR=%~dp0
set PATH=%DIR%lib;%PATH%
java -jar "%DIR%csd.jar" %*
"@
$launcherscript | Out-File -FilePath "$OutputDir\cloudstream.bat" -Encoding UTF8

# Create NSIS installer script template
$installerScript = @"
; CloudStream Desktop Installer
; Run makensis installer.iss to create installer

!define APP_NAME "CloudStream Desktop"
!define APP_VERSION "1.0.0"
!define COMPANY_NAME "CloudStream"
!define DEST_DIR "\$PROGRAMFILES64\$APP_NAME"

OutFile "$OutputDir\CloudStream-Setup.exe"
InstallDir "$DEST_DIR"
RequestExecutionLevel admin

Section "MainSection" SEC01
    SetOutPath "\$INSTDIR"
    File /r "build\windows\*.*"
    File "$OutputDir\csd.jar"
SectionEnd
"@
$installerScript | Out-File -FilePath "$OutputDir\installer.iss" -Encoding UTF8

Write-Host ""
Write-Host "✓ Windows bundling complete!" -ForegroundColor Green
Write-Host ""
Write-Host "Next steps:"
Write-Host "1. Test: $OutputDir\cloudstream.bat"
Write-Host "2. Build installer: cd $OutputDir; makensis installer.iss"
Write-Host "3. Create distribution: ZIP the contents"