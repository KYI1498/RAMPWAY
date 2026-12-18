package com.project.rampway.catalog.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.catalog.service.CameraSettingsService;
import com.project.rampway.catalog.service.CameraSettingsService.CameraSettings;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 최고관리자가 항구의 카메라를 등록하고 표시·인식 설정을 관리합니다. */
@RestController
public class CameraSettingsController {
    private final CameraSettingsService cameras;

    public CameraSettingsController(CameraSettingsService cameras) {
        this.cameras = cameras;
    }

    /** 항구별 카메라 설정을 조회합니다. */
    @GetMapping("/api/admin/cameras")
    public ResponseEntity<AdminPage<CameraSettings>> list(@RequestParam(required = false) @Positive Long portId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(cameras.list(portId, page, size));
    }

    /** 새 카메라 식별자와 기본 제어 설정을 등록합니다. */
    @PostMapping("/api/admin/ports/{portId}/cameras")
    public ResponseEntity<CameraSettings> register(@PathVariable @Positive long portId,
            @Valid @RequestBody CameraRegistration request, Principal actor) {
        return ResponseEntity.status(201)
                .body(cameras.register(portId, request.cameraId(), request.name().strip(), Long.parseLong(actor.getName())));
    }

    /** 지정 카메라의 표시명과 활성화 설정을 변경합니다. */
    @PatchMapping("/api/cameras/{cameraId}/settings")
    public ResponseEntity<CameraSettings> update(@PathVariable @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String cameraId,
            @Valid @RequestBody CameraUpdate request, Principal actor) {
        return ResponseEntity.ok(cameras.update(cameraId, request, Long.parseLong(actor.getName())));
    }

    public record CameraRegistration(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String cameraId,
                                     @NotBlank @Size(max = 100) String name) {}
    public record CameraUpdate(@Size(max = 100) String name, Boolean enabled, Boolean recognitionEnabled) {}
}
