param(
    [string]$BaseUrl = 'http://localhost:8091/api',
    [switch]$Execute
)
$ErrorActionPreference = 'Stop'
$secret = Read-Host '선박 관리자 access token' -AsSecureString
$token = [System.Net.NetworkCredential]::new('', $secret).Password
$headers = @{ Authorization = "Bearer $token" }
try {
    $base = $BaseUrl.TrimEnd('/')
    $scene = Invoke-RestMethod -Uri "$base/voyage-stops/6216/placement-scene" -Headers $headers
    if ($scene.voyageId -ne 1245 -or $scene.voyageStopId -ne 6216) { throw '대상 운항 불일치' }
    if ($scene.rampFinalized) { throw '램프가 이미 폐쇄되어 해당 기항지 배치를 생성할 수 없습니다. 폐쇄 이력을 확인해 주세요.' }
    $vehicles = @($scene.vehicles)
    foreach ($id in @(11823,11825,11854,11855)) {
        if (@($vehicles | Where-Object id -eq $id).Count -ne 1) { throw "차량 $id 조회 실패" }
    }
    $fixed = $vehicles | Where-Object id -eq 11823
    if ($fixed.status -ne 'LOADED' -or $fixed.actualPosition.xMm -ne 7622 -or $fixed.actualPosition.yMm -ne 23665) {
        throw '11823 고정 좌표가 예상과 다릅니다.'
    }
    $eligible = @($vehicles | Where-Object {
        $_.status -eq 'LOADED' -or ($_.boardingStopOrder -eq $scene.currentStopOrder -and
        $_.status -eq 'CHECKED_IN' -and $null -ne $_.actualWeightKg -and $_.yardState -ne 'TEMP_EXIT')
    })
    $ids = @($eligible | ForEach-Object { [long]$_.id } | Sort-Object)
    if (($ids -join ',') -ne '11823,11825,11854,11855') { throw "대상 차량 불일치: $($ids -join ', ')" }
    $weight = ($eligible | Measure-Object -Property actualWeightKg -Sum).Sum
    if ($weight -ne 14000) { throw "총 실측 중량 불일치: $weight kg" }
    $eligible | Select-Object id,plateNumber,status,allocatedSpacePool,actualWeightKg | Format-Table
    if (-not $Execute) { Write-Host '조회 완료. 초안 생성은 -Execute 옵션을 사용하세요.'; return }
    $job = Invoke-RestMethod -Method Post -Uri "$base/voyage-stops/6216/placement-jobs?mode=FINAL&async=false" -Headers $headers -TimeoutSec 180
    $plan = @($job.candidates | Where-Object status -eq 'DRAFT')[0]
    if (-not $plan) { throw 'DRAFT 후보가 없습니다. 작업 결과를 확인해 주세요.' }
    $detail = Invoke-RestMethod -Uri "$base/placement-plans/$($plan.id)" -Headers $headers
    $placedIds = @($detail.placements | ForEach-Object { [long]$_.reservationVehicleId } | Sort-Object)
    if (($placedIds -join ',') -ne '11823,11825,11854,11855') { throw "생성된 초안 $($plan.id)의 차량이 예상과 다릅니다. 승인하지 마세요." }
    $verdict = Invoke-RestMethod -Method Post -Uri "$base/placement-plans/$($plan.id)/validate" -Headers $headers -ContentType 'application/json' -Body (@{ revision = $detail.revision } | ConvertTo-Json)
    $detail.placements | Select-Object reservationVehicleId,vesselDeckId,xMm,yMm,loadingOrder,isFixed | Format-Table
    Write-Host "새 초안 ID $($plan.id), 검증 결과 $($verdict.valid). 기존 승인안은 변경하지 않았습니다."
} finally {
    $headers.Clear()
    $token = $null
    $secret.Dispose()
}
