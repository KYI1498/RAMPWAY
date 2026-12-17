package com.project.rampway.voyages.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.ports.repository.PortRepository;
import com.project.rampway.voyages.entity.*;
import com.project.rampway.voyages.repository.*;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.*;

// 운항 기항지의 방문 순서와 시각을 검증하고 연결되는 인접 구간을 함께 구성한다.
@Service
@Transactional(readOnly = true)
public class VoyageStopService {
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;
    private final VoyageSegmentRepository segments;
    private final PortRepository ports;
    private final JpaJson json;

    public VoyageStopService(
            VoyageRepository voyages,
            VoyageStopRepository stops,
            VoyageSegmentRepository segments,
            PortRepository ports,
            JpaJson json) {
        this.voyages = voyages;
        this.stops = stops;
        this.segments = segments;
        this.ports = ports;
        this.json = json;
    }

    // 운항 기항지를 stop_order 순서로 조회한다.
    public List<JsonNode> stops(long voyage) {
        return stops.findByVoyageIdOrderByStopOrder(voyage).stream().map(json::view).toList();
    }

    // 운항 인접 구간을 segment_order 순서로 조회한다.
    public List<JsonNode> segments(long voyage) {
        return segments.findByVoyageIdOrderBySegmentOrder(voyage).stream().map(json::view).toList();
    }

    // SCHEDULED 운항의 기항지·시각을 검사한 뒤 기항지와 인접 구간을 같은 트랜잭션에서 다시 구성한다.
    @Transactional
    public List<JsonNode> configure(long voyageId, JsonNode input) {
        var voyage = voyages.findByIdForUpdate(voyageId).orElseThrow(this::missing);
        if (!"SCHEDULED".equals(voyage.getStatus())) throw conflict();
        if (!input.isArray() || input.size() < 2 || input.size() > 100) throw invalid();
        var savedStops = new ArrayList<VoyageStop>();
        for (int index = 0; index < input.size(); index++) {
            var value = input.get(index);
            if (!value.path("portId").canConvertToLong()
                    || !ports.existsById(value.path("portId").asLong())) throw invalid();
            var stop = VoyageStop.createForAdmin();
            stop.setVoyageId(voyageId);
            stop.setPortId(value.get("portId").asLong());
            stop.setStopOrder(index + 1);
            stop.setBoardingAllowed(value.path("boardingAllowed").asBoolean(false));
            stop.setAlightingAllowed(value.path("alightingAllowed").asBoolean(false));
            stop.setStatus("SCHEDULED");
            stop.setScheduledArrivalAt(time(value, "scheduledArrivalAt"));
            stop.setScheduledDepartureAt(time(value, "scheduledDepartureAt"));
            stop.setReservationDeadlineAt(time(value, "reservationDeadlineAt"));
            stop.setBoardingDeadlineAt(time(value, "boardingDeadlineAt"));
            if (stop.getScheduledArrivalAt() != null
                    && stop.getScheduledDepartureAt() != null
                    && stop.getScheduledArrivalAt().isAfter(stop.getScheduledDepartureAt()))
                throw invalid();
            savedStops.add(stop);
        }
        segments.deleteAll(segments.findByVoyageId(voyageId));
        segments.flush();
        stops.deleteAll(stops.findByVoyageId(voyageId));
        stops.flush();
        stops.saveAllAndFlush(savedStops);
        for (int index = 0; index < savedStops.size() - 1; index++) {
            var segment = VoyageSegment.createForAdmin();
            segment.setVoyageId(voyageId);
            segment.setDepartureStopId(savedStops.get(index).getId());
            segment.setArrivalStopId(savedStops.get(index + 1).getId());
            segment.setSegmentOrder(index + 1);
            segment.setStatus("OPEN");
            segments.save(segment);
        }
        return stops(voyageId);
    }

    private Instant time(JsonNode input, String field) {
        return input.hasNonNull(field)
                ? Instant.parse(
                        java.time.OffsetDateTime.parse(input.get(field).asString())
                                .toInstant()
                                .toString())
                : null;
    }

    private AdminRequestException invalid() {
        return new AdminRequestException(
                HttpStatus.BAD_REQUEST, "INVALID_VOYAGE_CONFIGURATION", "기항지 구성과 시각을 확인해 주세요.");
    }

    private AdminRequestException conflict() {
        return new AdminRequestException(
                HttpStatus.CONFLICT, "VOYAGE_ALREADY_STARTED", "시작한 운항 일정은 변경할 수 없습니다.");
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "VOYAGE_NOT_FOUND", "운항편을 찾을 수 없습니다.");
    }
}
