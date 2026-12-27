package com.project.rampway.voyages.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

// 시연 권한은 프로파일이나 클라이언트 표시값으로 결정하지 않고 DB 항차 표식으로 확인한다.
@Component
public class DemoVoyageGuard {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DemoVoyageGuard.class);
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;

    public DemoVoyageGuard(VoyageRepository voyages, VoyageStopRepository stops) {
        this.voyages = voyages;
        this.stops = stops;
    }

    public static boolean isDemoVoyage(Voyage voyage) {
        return voyage != null && "STERN_40_DEMO".equals(voyage.getStatusReason())
                && voyage.getVesselId() != null && !Long.valueOf(1).equals(voyage.getVesselId())
                && !voyage.isAdminTestVoyage();
    }

    // 표식 일부만 있는 항차도 운영 변경에서 제외해 잘못된 표식 입력을 안전하게 차단한다.
    public static boolean hasDemoMarker(Voyage voyage) {
        return voyage != null && ("STERN_40_DEMO".equals(voyage.getStatusReason())
                || "에스트래픽호-20261230-0750".equals(voyage.getVoyageNumber())
                || voyage.isAdminTestVoyage());
    }

    // 목록과 전체 건수에 동일한 DB 필터를 적용한다.
    public static org.springframework.data.jpa.domain.Specification<Voyage> adminMode(String mode) {
        return (v, q, cb) -> {
            if ("DEMO".equals(mode)) return cb.and(cb.equal(v.get("statusReason"), "STERN_40_DEMO"),
                    cb.notEqual(v.get("vesselId"), 1L), cb.notLike(v.get("voyageNumber"), "TEST-V74-DAILY-%"));
            return cb.and(cb.or(cb.isNull(v.get("statusReason")), cb.notEqual(v.get("statusReason"), "STERN_40_DEMO")),
                    cb.notEqual(v.get("voyageNumber"), "에스트래픽호-20261230-0750"),
                    cb.notLike(v.get("voyageNumber"), "TEST-V74-DAILY-%"));
        };
    }

    public void requireDemoStop(long actor, long stop) {
        var target = stops.findById(stop).orElseThrow(() -> rejected(actor, null, stop, "STOP_NOT_FOUND"));
        var voyage = voyages.findById(target.getVoyageId()).orElseThrow(() -> rejected(actor, null, stop, "VOYAGE_NOT_FOUND"));
        if (!isDemoVoyage(voyage)) throw rejected(actor, voyage.getId(), stop, "DEMO_REQUIRED");
    }

    public void requireOperational(long actor, Long voyageId) {
        var voyage = voyages.findById(voyageId).orElseThrow(() -> rejected(actor, voyageId, null, "VOYAGE_NOT_FOUND"));
        if (hasDemoMarker(voyage)) throw rejected(actor, voyageId, null, "OPERATIONAL_REQUIRED");
    }

    public void requireOperationalStop(long actor, long stop) {
        var target = stops.findById(stop).orElseThrow(() -> rejected(actor, null, stop, "STOP_NOT_FOUND"));
        requireOperational(actor, target.getVoyageId());
    }

    private AdminRequestException rejected(long actor, Long voyage, Long stop, String reason) {
        log.warn("운영/시연 항차 경계 차단 actor={}, voyageId={}, stopId={}, reason={}", actor, voyage, stop, reason);
        return new AdminRequestException(HttpStatus.CONFLICT, "VOYAGE_MODE_MISMATCH", "항차와 화면의 운영 모드를 확인해 주세요.");
    }
}
