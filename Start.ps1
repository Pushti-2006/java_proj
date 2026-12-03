param(
    [int]$Port = 8000,
    [string]$DataDirectory = (Join-Path $PSScriptRoot 'data')
)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$javaExecutable = $null
if ($env:JAVA_HOME) {
    $candidate = Join-Path $env:JAVA_HOME 'bin\java.exe'
    if (Test-Path -LiteralPath $candidate) { $javaExecutable = $candidate }
}
if (-not $javaExecutable) {
    $command = Get-Command java -ErrorAction SilentlyContinue
    if ($command) { $javaExecutable = $command.Source }
}
if (-not $javaExecutable) {
    $extensionRuntime = Get-ChildItem -Path "$env:USERPROFILE\.vscode\extensions\redhat.java-*\jre\*\bin\java.exe" -File -ErrorAction SilentlyContinue | Sort-Object FullName -Descending | Select-Object -First 1
    if ($extensionRuntime) { $javaExecutable = $extensionRuntime.FullName }
}
if (-not $javaExecutable) { throw 'Install a JDK version 17 or newer, or set JAVA_HOME.' }
$env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $javaExecutable)
Write-Host 'Building and testing the Java application...'
& "$PSScriptRoot\mvnw.cmd" -q package
if ($LASTEXITCODE -ne 0) { throw 'The Java build did not complete. Review the error above.' }
$env:PORT = [string]$Port
$env:CAMPUSFINDER_DATA = [System.IO.Path]::GetFullPath($DataDirectory)
Write-Host "Opening the Java server at http://127.0.0.1:$Port"
& $javaExecutable --enable-native-access=ALL-UNNAMED -jar "$PSScriptRoot\target\campusfinder.jar"
