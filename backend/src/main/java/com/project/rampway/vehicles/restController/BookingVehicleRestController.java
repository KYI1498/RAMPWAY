package com.project.rampway.vehicles.restController;

import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.dto.VehicleDtos;
import com.project.rampway.vehicles.service.VehicleService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 고객 예매 화면에서 번호판으로 차종과 운임 분류를 조회한다.
@RestController
@RequestMapping("/api/booking")
public class BookingVehicleRestController {
    private final VehicleService vehicles;

    // 차량 모델 조회와 본인 차량 범위 확인은 차량 서비스에 위임한다.
    public BookingVehicleRestController(VehicleService vehicles) {
        this.vehicles = vehicles;
    }

    // 조회 결과는 캐시에 저장하지 않으며 실제 운임 계산은 견적 API에서 처리한다.
    @PostMapping("/vehicle-lookup")
    public ResponseEntity<VehicleDtos.LookupResult> lookup(
            @AuthenticationPrincipal SessionPrincipal actor, @Valid @RequestBody VehicleDtos.Lookup request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(vehicles.lookupForBooking(actor, request));
    }
}
