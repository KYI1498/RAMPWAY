package com.project.rampway.boarding.restController;

import com.project.rampway.boarding.service.PublicVehicleGuidanceService;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/guidance/voyage-stops/{stop}")
public class PublicVehicleGuidanceController {
    private final PublicVehicleGuidanceService guidance;

    public PublicVehicleGuidanceController(PublicVehicleGuidanceService guidance) {
        this.guidance = guidance;
    }

    @GetMapping("/boarding-call")
    public ResponseEntity<PublicVehicleGuidanceService.Boarding> boarding(@PathVariable long stop) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(guidance.boarding(stop));
    }

    @GetMapping("/boarding-notice")
    public ResponseEntity<PublicVehicleGuidanceService.BoardingNotice> boardingNotice(@PathVariable long stop) {
        var notice = guidance.boardingNotice(stop);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(notice);
    }

    @GetMapping("/placement-notice")
    public ResponseEntity<PublicVehicleGuidanceService.PlacementNotice> placementNotice(@PathVariable long stop) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(guidance.placementNotice(stop));
    }

    @GetMapping("/operation-notices")
    public ResponseEntity<List<PublicVehicleGuidanceService.OperationNotice>> operationNotices(@PathVariable long stop) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(guidance.operationNotices(stop));
    }

    @GetMapping("/alighting-plan")
    public ResponseEntity<List<PublicVehicleGuidanceService.Alighting>> alighting(@PathVariable long stop) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(guidance.alighting(stop));
    }
}
