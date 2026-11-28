$ErrorActionPreference = "Stop"
$javaExe = "C:\Users\shubh\.jdks\openjdk-27\bin\java.exe"
$javacExe = "C:\Users\shubh\.jdks\openjdk-27\bin\javac.exe"

if (!(Test-Path $javaExe)) {
    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    if ($javaCmd) { $javaExe = $javaCmd.Source } else { throw "Java 27 runtime not found." }
}
if (!(Test-Path $javacExe)) {
    $javacCmd = Get-Command javac -ErrorAction SilentlyContinue
    if ($javacCmd) { $javacExe = $javacCmd.Source } else { throw "Javac compiler not found." }
}

New-Item -ItemType Directory -Force -Path "out" | Out-Null
& $javacExe -d out src\kindlink\*.java
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "Starting KindLink at http://127.0.0.1:8080 ..."
& $javaExe -cp out kindlink.Main
