param([string]$Root='C:\jh\rampway',[string]$Output=(Join-Path $PSScriptRoot ('run-'+(Get-Date -Format yyyyMMdd-HHmmss))),[switch]$VerifyOnly)
$ErrorActionPreference='Stop'
$src=Join-Path $Root 'backend\src\main\java\com\project\rampway\stowage'
$tests=$src.Replace('\main\','\test\')
if(Test-Path -LiteralPath $Output){throw 'Choose a new output folder'}
New-Item -ItemType Directory -Path $Output | Out-Null
$Output=(Resolve-Path -LiteralPath $Output).Path
if($VerifyOnly){
    javac -encoding UTF-8 --release 21 -d "$Output/classes" (Get-ChildItem $src,$tests -Filter *.java).FullName
    if($LASTEXITCODE){throw 'Compile failed'}
    java -cp "$Output/classes" com.project.rampway.stowage.V711Archive $PSScriptRoot
    if($LASTEXITCODE){throw 'Locked replay failed'}
    return
}
& "$Root\docs\stowage\V7.1\run-v71.ps1" -Root $Root -Output "$Output/regression"
$cp="$Output/regression/baseline/classes"
$log="$Output/test-output.txt"
Copy-Item "$Output/regression/test-output.txt" -Destination $log
$enc=[Text.UTF8Encoding]::new($false)
java -Xmx1700m -cp $cp com.project.rampway.stowage.V711Tests $Output | ForEach-Object {
    [IO.File]::AppendAllText($log,"$_`n",$enc)
    Write-Output $_
}
if($LASTEXITCODE){throw 'Comparison failed'}
java -Xmx1100m -cp $cp com.project.rampway.stowage.V711Archive $Output build | ForEach-Object {
    [IO.File]::AppendAllText($log,"$_`n",$enc)
    Write-Output $_
}
if($LASTEXITCODE){throw 'Lock failed'}
Copy-Item "$PSScriptRoot/layout-config.json","$PSScriptRoot/run-v711.ps1","$PSScriptRoot/summarize-v711.ps1" -Destination $Output
New-Item -ItemType Directory -Path "$Output/source" | Out-Null
Copy-Item "$src/ReservationWitness.java","$tests/V711*.java" -Destination "$Output/source"
& "$Output/summarize-v711.ps1" -Output $Output | ForEach-Object {
    [IO.File]::AppendAllText($log,"$_`n",$enc)
    Write-Output $_
}
