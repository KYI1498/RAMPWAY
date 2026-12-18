param([string]$Root='C:\jh\rampway',[string]$Output=(Join-Path $PSScriptRoot ('run-'+(Get-Date -Format yyyyMMdd-HHmmss))))
$ErrorActionPreference='Stop'
$main=Join-Path $Root 'backend\src\main\java\com\project\rampway\stowage'
$tests=$main.Replace('\main\','\test\')
if(Test-Path -LiteralPath $Output){throw 'Choose a new output directory'}
New-Item -ItemType Directory -Path $Output | Out-Null
$classes=Join-Path $Output 'classes'
$log=Join-Path $Output 'test-output.txt'
$utf8=[Text.UTF8Encoding]::new($false)
$version=javac -version
[IO.File]::WriteAllText($log,"$version`n",$utf8)
javac -encoding UTF-8 --release 21 -d $classes (Get-ChildItem $main,$tests -Filter *.java).FullName
if($LASTEXITCODE){throw 'Compilation failed'}
[IO.File]::AppendAllText($log,"Compilation PASS`n",$utf8)
$regression=java -Xmx1500m -cp $classes com.project.rampway.stowage.V681Experiment "$Output/regression"
if($LASTEXITCODE){throw 'Regression failed'}
[IO.File]::WriteAllLines("$Output/regression.log",[string[]]$regression,$utf8)
[IO.File]::AppendAllText($log,"$($regression[-1])`n",$utf8)
java -Xmx1200m -cp $classes com.project.rampway.stowage.V7Tests $Output | ForEach-Object {
    [IO.File]::AppendAllText($log,"$_`n",$utf8)
    Write-Output $_
}
if($LASTEXITCODE){throw 'V7 failed'}
Copy-Item -LiteralPath "$PSScriptRoot/layout-config.json" -Destination $Output
$summary=Import-Csv "$Output/lookahead-comparison.csv" | ForEach-Object {"- $($_.scenario) $($_.profile) $($_.strategy) $($_.accepted)/$($_.requested)"}
[IO.File]::WriteAllLines("$Output/test-results.md",[string[]](@('# V7 simulation','Counts include diagnostic continuations after HOLD. See stop-results.csv for status.')+$summary),$utf8)
