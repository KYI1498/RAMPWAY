param([string]$Output=(Join-Path $PSScriptRoot ('run-zone-'+(Get-Date -Format yyyyMMdd-HHmmss))))
$ErrorActionPreference='Stop'
if(Test-Path -LiteralPath $Output){throw 'Use a fresh folder'}
New-Item -ItemType Directory -Path $Output | Out-Null
$Output=(Resolve-Path -LiteralPath $Output).Path
$old=Join-Path $Output 'v72-replay'
& "$PSScriptRoot/run-v72.ps1" -Output $old
$cp="$old/classes"
$log="$Output/test-output.txt"
Copy-Item "$old/test-output.txt" -Destination $log
$utf8=[Text.UTF8Encoding]::new($false)
function Invoke-ZoneReplayTest([string]$Name,[string[]]$Parameters) {
    $lines=java '-Dstdout.encoding=UTF-8' -Xmx1600m -cp $cp "com.project.rampway.stowage.$Name" @Parameters
    if($LASTEXITCODE){throw "$Name failed"}
    [IO.File]::AppendAllLines($log,[string[]]$lines,$utf8)
    Write-Output $lines[-1]
}
Invoke-ZoneReplayTest 'Demo' @()
Invoke-ZoneReplayTest 'V721Audit' @("$PSScriptRoot/fixture",$Output)
Invoke-ZoneReplayTest 'V721Tests' @("$PSScriptRoot/fixture",$old,$Output)
Invoke-ZoneReplayTest 'V721Summary' @($Output)
Copy-Item "$PSScriptRoot/zone-config.json" -Destination $Output
$rows=Import-Csv "$Output/strategy-summary.csv" | Where-Object dimension -eq 'ALL'
$text=@('# Rampway V7.2.1','GEOMETRIC_ACCESS_ONLY. All values are cargo distribution proxies.')
$text+=$rows|ForEach-Object {"- $($_.mode) $($_.strategy) K=$($_.K) budget=$($_.budget) complete=$($_.complete)/$($_.requested) avg peak Ew=$($_.avg_maxEw) avg Ax=$($_.avg_Ax)"}
[IO.File]::WriteAllLines("$Output/test-results.md",[string[]]$text,$utf8)

