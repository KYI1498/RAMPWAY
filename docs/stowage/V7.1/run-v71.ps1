param([string]$Root='C:\jh\rampway',[string]$Output=(Join-Path $PSScriptRoot ('run-'+(Get-Date -Format yyyyMMdd-HHmmss))))
$ErrorActionPreference='Stop'
if(Test-Path -LiteralPath $Output){throw 'Use a new directory'}
New-Item -ItemType Directory -Path $Output | Out-Null
$Output=(Resolve-Path -LiteralPath $Output).Path
$src=Join-Path $Root 'backend\src\main\java\com\project\rampway\stowage'
$tests=$src.Replace('\main\','\test\')
$base=Join-Path $Output 'baseline'
& "$Root\docs\stowage\V7\run-v7.ps1" -Root $Root -Output $base
$log=Join-Path $Output 'test-output.txt'
Copy-Item "$base/test-output.txt" -Destination $log
$utf8=[Text.UTF8Encoding]::new($false)
java -Xmx1600m -cp "$base/classes" com.project.rampway.stowage.V71Tests $Output | ForEach-Object {
    [IO.File]::AppendAllText($log,"$_`n",$utf8)
    Write-Output $_
}
if($LASTEXITCODE){throw 'V71 tests failed'}
Copy-Item "$PSScriptRoot/layout-config.json" -Destination $Output
New-Item -ItemType Directory -Path "$Output/source" | Out-Null
Copy-Item "$src/FutureSpaceBeam.java","$tests/V71Tests.java" -Destination "$Output/source"
$rows=Import-Csv "$Output/lookahead-comparison.csv"
if($rows.Count -ne 36){throw 'Missing runs'}
$totals=foreach($group in ($rows | Group-Object strategy,K,regime)){
    $items=$group.Group
    $first=$items[0]
    $expected=switch($first.strategy){'REACTIVE'{154} 'LOOKAHEAD_1'{161} default{162}}
    $count=($items|Measure-Object accepted -Sum).Sum
    if($count -ne $expected){throw 'Admission mismatch'}
    [pscustomobject]@{
        strategy=$first.strategy; K=$first.K; regime=$first.regime; budget=$first.budget
        admittedIncludingDiagnostic=$count; completeVoyages=@($items|Where-Object allAccepted -eq 'true').Count
        meanSearchMs=[Math]::Round(($items|Measure-Object searchMs -Average).Average,2)
        meanPlusBaselineMs=[Math]::Round(($items|Measure-Object searchPlusV7FullMs -Average).Average,2)
        meanWallMs=[Math]::Round(($items|Measure-Object wallMs -Average).Average,2)
        forecastMisses=($items|Measure-Object forecastMisses -Sum).Sum
        unexpectedMiss=($items|Measure-Object unexpectedMiss -Sum).Sum
        changes=($items|Measure-Object changedSnapshots -Sum).Sum
    }
}
$totals | Export-Csv -NoTypeInformation -Encoding UTF8 "$Output/performance.csv"
$fixed=Import-Csv "$Output/fixed-placement-validation.csv"
if(@($fixed | Where-Object {$_.same -ne 'true' -or $_.missing -ne 0 -or $_.duplicate -ne 0}).Count){throw 'Invariant failed'}
$report=@('# V7.1 replay','Totals include HOLD diagnostics. Only allAccepted=true is a complete voyage.',
'See capacity-proof.csv for the S1 straight-lane bound.',"Fixed checks $($fixed.Count)")
$report+= $totals | ForEach-Object {"- $($_.strategy) $($_.K) $($_.regime) $($_.admittedIncludingDiagnostic)/164, $($_.meanSearchMs) ms"}
[IO.File]::WriteAllLines("$Output/test-results.md",[string[]]$report,$utf8)
