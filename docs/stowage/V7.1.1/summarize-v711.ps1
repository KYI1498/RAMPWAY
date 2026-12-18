param([Parameter(Mandatory)][string]$Output)
$ErrorActionPreference='Stop'
$manifest=Import-Csv "$Output/scenario-manifest.csv"
$normal=@($manifest | Where-Object class -eq NORMAL)
$comparison=Import-Csv "$Output/lookahead-comparison.csv"
$fixed=Import-Csv "$Output/fixed-placement-validation.csv"
$legs=Import-Csv "$Output/leg-results.csv"
$events=Import-Csv "$Output/witness-replay-validation.csv"
if($events.Count -ne 5*$normal.Count -or $comparison.Count -ne 8*$normal.Count){throw 'Incomplete evaluation'}
if(@($fixed | Where-Object {$_.before -cne $_.after -or $_.missing -ne '0' -or $_.duplicate -ne '0'}).Count){throw 'Fixed position failure'}
foreach($fixture in $normal){
    $runs=@($comparison | Where-Object fingerprint -eq $fixture.fingerprint)
    if($runs.Count -ne 8 -or @($runs | Where-Object witnessHash -ne $fixture.witnessHash).Count){throw 'Changed comparison set'}
    if(@($runs | Where-Object {$_.complete -eq 'true' -and ($_.unservedIds -ne '[]' -or $_.committed -ne $fixture.requests)}).Count){throw 'False success'}
}
$maxError=0
foreach($leg in $legs){
    $mass=[double]$leg.kg
    $mx=[double]$leg.Mx
    $mz=[double]$leg.Mz
    $ew=[math]::Sqrt([math]::Pow($mx/6.4,2)+[math]::Pow($mz/22.1,2))/175277
    $maxError=[math]::Max($maxError,[math]::Abs($ew-[double]$leg.Ew))
    if($mass -gt 175277 -or [math]::Abs($mass-[double]$leg.leftKg-[double]$leg.rightKg) -gt 0.000001 -or [math]::Abs($mass-[double]$leg.bowKg-[double]$leg.sternKg) -gt 0.000001){throw 'Mass error'}
}
if($maxError -gt 1e-10){throw 'Balance error'}
$summary=foreach($group in ($comparison|Group-Object mode,strategy)){
    $r=$group.Group
    $success=@($r|Where-Object complete -eq 'true')
    $new=@($r|Where-Object fixture -ne 'S2')
    $holdout=@($r|Where-Object seed -eq '91704')
    [pscustomobject]@{
        mode=$r[0].mode;strategy=$r[0].strategy;normal=$r.Count;complete=$success.Count;hold=$r.Count-$success.Count
        newComplete=@($new|Where-Object complete -eq 'true').Count;newTotal=$new.Count
        holdoutComplete=@($holdout|Where-Object complete -eq 'true').Count;holdoutTotal=$holdout.Count
        witnessSelected=@($r|Where-Object source -eq 'WITNESS').Count
        meanSearchMs=[math]::Round(($r|Measure-Object searchMs -Average).Average,2)
        meanAttributedMs=[math]::Round(($r|Measure-Object totalMs -Average).Average,2)
    }
}
$summary | Export-Csv "$Output/strategy-summary.csv" -Encoding UTF8 -NoTypeInformation
$baseline=Import-Csv "$Output/regression/baseline/test-results.csv"
$beam=Import-Csv "$Output/regression/test-results.csv"
if($baseline.Count -ne 60 -or $beam.Count -ne 49){throw 'Regression count'}
$note="PASS export checks normal=$($normal.Count) runs=$($comparison.Count) fixed=$($fixed.Count) legs=$($legs.Count) maxEwError=$maxError"
$note
$lines=@('# V7.1.1 reservation replay',$note,'Warm comparisons include the certified path as a fallback. Incomplete routes are HOLD.')
$lines+=$summary|ForEach-Object {"- $($_.mode) $($_.strategy) $($_.complete)/$($_.normal)"}
[IO.File]::WriteAllLines("$Output/test-results.md",[string[]]$lines,[Text.UTF8Encoding]::new($false))
