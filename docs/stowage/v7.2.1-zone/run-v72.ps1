param([string]$Output=(Join-Path $PSScriptRoot ('run-'+(Get-Date -Format yyyyMMdd-HHmmss))))
$ErrorActionPreference='Stop'
if(Test-Path -LiteralPath $Output){throw 'Choose a new output directory'}
$lock=Join-Path $PSScriptRoot 'fixture'
$sha='db69ac8b884255c5b168cf4fd2cc3e350cee74687d0bde762c5f5494d4df0531'
if((Get-FileHash "$lock/normal-lock.tsv" -Algorithm SHA256).Hash -ne $sha){throw 'LOCK_SHA256'}
New-Item -ItemType Directory -Path $Output|Out-Null
$Output=(Resolve-Path -LiteralPath $Output).Path
$reg="$Output/regression"
$old="$reg/baseline"
$classes="$Output/classes"
$log="$Output/test-output.txt"
New-Item -ItemType Directory -Path $old,$classes|Out-Null
$utf8=[Text.UTF8Encoding]::new($false)
$version=javac -version
[IO.File]::WriteAllText($log,"$version`n",$utf8)
$files=Get-ChildItem "$PSScriptRoot/src" -Recurse -File -Filter *.java
javac --release 21 -encoding UTF-8 -d $classes $files.FullName
if($LASTEXITCODE){throw 'javac failed'}
[IO.File]::AppendAllText($log,"Compilation PASS ($($files.Count) Java files)`n",$utf8)
function Invoke-RampwayTest([string]$Name,[string[]]$Parameters,[string]$Transcript) {
    $lines=java -Xmx1600m -cp $classes "com.project.rampway.stowage.$Name" @Parameters
    if($LASTEXITCODE){throw "$Name failed"}
    if($Transcript){[IO.File]::WriteAllLines($Transcript,[string[]]$lines,$utf8)}
    [IO.File]::AppendAllLines($log,[string[]]$lines,$utf8)
    Write-Output $lines[-1]
}
Invoke-RampwayTest 'V711Archive' @($lock) ''
Invoke-RampwayTest 'V72Inputs' @($lock,"$Output/cache") "$Output/baseline.log"
Invoke-RampwayTest 'V681Experiment' @("$old/regression") "$old/regression.log"
Invoke-RampwayTest 'V7Tests' @($old) "$old/test-output.txt"
Invoke-RampwayTest 'V71Tests' @($reg) "$reg/test-output.txt"
Invoke-RampwayTest 'V72Tests' @($lock,"$Output/cache",$Output) ''
Invoke-RampwayTest 'V72Summary' @($Output) ''
Copy-Item "$PSScriptRoot/layout-config.json" -Destination $Output
$rows=Import-Csv "$Output/strategy-summary.csv"|Where-Object dimension -eq 'ALL'
$report=@('# V7.2 reproduced results','Each row shows complete routes and the mean of route maxima.')
$report+=$rows|ForEach-Object {"- $($_.mode) $($_.strategy) K=$($_.K) budget=$($_.budget) $($_.complete)/$($_.requested) peak Ew $($_.avg_maxEw)"}
[IO.File]::WriteAllLines("$Output/test-results.md",[string[]]$report,$utf8)

