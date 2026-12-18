param([Parameter(Mandatory=$true)][string]$Output)
$ErrorActionPreference='Stop'
if (Test-Path -LiteralPath $Output) { throw 'Choose a new output directory' }
New-Item -ItemType Directory -Path $Output | Out-Null
$Output=(Resolve-Path -LiteralPath $Output).Path
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'fixture') -Destination $Output -Recurse
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'archive-input') -Destination $Output -Recurse
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'baseline-layout-config.json') -Destination $Output
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'build-results.py') -Destination $Output
New-Item -ItemType Directory -Path (Join-Path $Output 'classes') | Out-Null
$files=Get-ChildItem (Join-Path $PSScriptRoot 'src') -Filter *.java -File -Recurse
javac --release 21 -encoding UTF-8 -d (Join-Path $Output 'classes') $files.FullName
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
$cp=Join-Path $Output 'classes'; $fixture=Join-Path $Output 'fixture'; $archive=Join-Path $Output 'archive-input'
function Invoke-Check([string]$Class,[string[]]$Parameters) {
    java -Xmx1300m -cp $cp "com.project.rampway.stowage.$Class" @Parameters
    if ($LASTEXITCODE -ne 0) { throw "$Class failed" }
}
Invoke-Check 'V722Boundary' @((Join-Path $Output 'boundary-rows.txt'))
Invoke-Check 'V722PlannerTest' @($fixture,$archive)
Invoke-Check 'V722S2Probe' @($fixture,$archive,(Join-Path $Output 's2-symmetric-probe.csv'))
Invoke-Check 'V722Experiment' @($fixture,$archive,$Output,'BLIND')
Invoke-Check 'V722Experiment' @($fixture,$archive,(Join-Path $Output 'warm'),'WARM')
Invoke-Check 'V722EvidenceAudit' @($fixture,$Output)
Invoke-Check 'V722EvidenceAudit' @($fixture,(Join-Path $Output 'warm'))
python (Join-Path $Output 'build-results.py')
if ($LASTEXITCODE -ne 0) { throw 'Result generation failed' }
