package com.project.rampway.voyages.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

// 항차 존재 여부를 확인한다. 담당 선박 권한은 호출부에서 검사한다.
@Component
public class OperationalVoyageGuard {
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;

    public OperationalVoyageGuard(VoyageRepository voyages, VoyageStopRepository stops) {
        this.voyages = voyages;
        this.stops = stops;
    }

    public void requireOperational(long actor, Long voyageId) {
        if (!voyages.existsById(voyageId)) {
            throw new AdminRequestException(HttpStatus.NOT_FOUND, "VOYAGE_NOT_FOUND", "항차를 찾을 수 없습니다.");
        }
    }

    public void requireOperationalStop(long actor, long stop) {
        var target = stops.findById(stop).orElseThrow(() ->
                new AdminRequestException(HttpStatus.NOT_FOUND, "STOP_NOT_FOUND", "기항지를 찾을 수 없습니다."));
        requireOperational(actor, target.getVoyageId());
    }
}
