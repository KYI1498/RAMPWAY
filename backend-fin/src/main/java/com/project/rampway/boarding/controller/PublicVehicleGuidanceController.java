package com.project.rampway.boarding.controller;

import com.project.rampway.boarding.service.PublicVehicleGuidanceService;
import com.project.rampway.boarding.service.DemoBoardingBroadcastService;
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
    private final DemoBoardingBroadcastService demo;

    public PublicVehicleGuidanceController(PublicVehicleGuidanceService guidance, DemoBoardingBroadcastService demo) {
        this.guidance = guidance;
        this.demo = demo;
    }

    @GetMapping("/demo-boarding-call")
    public ResponseEntity<PublicVehicleGuidanceService.Boarding> demoBoarding(@PathVariable long stop) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(demo.current(stop));
    }

    @GetMapping("/boarding-call")
    public ResponseEntity<PublicVehicleGuidanceService.Boarding> boarding(@PathVariable long stop) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(guidance.boarding(stop));
    }

    @GetMapping("/alighting-plan")
    public ResponseEntity<List<PublicVehicleGuidanceService.Alighting>> alighting(@PathVariable long stop) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(guidance.alighting(stop));
    }
}
