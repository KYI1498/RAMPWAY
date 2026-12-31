package com.project.rampway.reservations.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.vessels.entity.VesselDeck;
import com.project.rampway.vessels.repository.VesselDeckRepository;
import com.project.rampway.voyages.entity.Voyage;
import java.math.BigDecimal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

// 모든 선박의 차량 합계 한도를 갑판 DB 예산과 항차 정책으로 계산한다.
@Service
public class VesselLoadPolicyResolver {
    private static final Logger log = LoggerFactory.getLogger(VesselLoadPolicyResolver.class);
    private final VesselDeckRepository decks;

    public VesselLoadPolicyResolver(VesselDeckRepository decks) {
        this.decks = decks;
    }

    // 새 항차에 기록할 갑판별 차량 예산이다. 갑판 전체 중량 한도를 초과할 수 없다.
    public static BigDecimal deckVehicleLimit(VesselDeck deck) {
        JsonNode layout = deck.getLayoutData();
        JsonNode value = layout == null ? null : layout.path("weight_budget").path("vehicle_limit_kg");
        BigDecimal limit = value != null && value.isNumber() ? value.decimalValue() : null;
        BigDecimal deckLimit = deck.getMaxWeightKg();
        return limit != null && limit.signum() > 0 && deckLimit != null && deckLimit.signum() > 0
                ? limit.min(deckLimit) : null;
    }

    // 신규 항차는 확정 스냅샷을 사용한다. 구형 면적 전용 스냅샷은 동일 면적의 활성 갑판에서 예산을 읽는다.
    public BigDecimal combinedVehicleLimit(Voyage voyage) {
        JsonNode snapshot = voyage.getVehicleSpacePolicySnapshot();
        JsonNode rows = snapshot == null ? null : snapshot.path("decks");
        if (rows != null && rows.isArray() && !rows.isEmpty()) {
            BigDecimal sum = BigDecimal.ZERO;
            boolean complete = true;
            for (JsonNode row : rows) {
                JsonNode limit = row.path("vehicleLimitKg");
                if (!limit.isNumber() || limit.decimalValue().signum() <= 0) {
                    complete = false;
                    break;
                }
                sum = sum.add(limit.decimalValue());
            }
            if (complete) return sum;
        }

        var active = decks.findByVesselId(voyage.getVesselId()).stream()
                .filter(deck -> "ACTIVE".equals(deck.getStatus())).toList();
        if (active.isEmpty()) throw unavailable(voyage, "active-decks");
        long area = 0;
        BigDecimal sum = BigDecimal.ZERO;
        for (var deck : active) {
            BigDecimal limit = deckVehicleLimit(deck);
            if (limit == null || deck.getUsableVehicleAreaMm2() == null || deck.getUsableVehicleAreaMm2() <= 0)
                throw unavailable(voyage, "deck-vehicle-budget");
            area = Math.addExact(area, deck.getUsableVehicleAreaMm2());
            sum = sum.add(limit);
        }
        if (rows != null && rows.isArray() && !rows.isEmpty()) {
            long snapshotArea = 0;
            for (JsonNode row : rows) snapshotArea = Math.addExact(snapshotArea, row.path("usableVehicleAreaMm2").asLong());
            if (snapshotArea != area) throw unavailable(voyage, "legacy-deck-area-changed");
        }
        return sum;
    }

    private ApiException unavailable(Voyage voyage, String field) {
        log.warn("선박 적재 예산 확인 필요: voyageId={}, vesselId={}, field={}",
                voyage.getId(), voyage.getVesselId(), field);
        return new ApiException(ErrorCode.CAPACITY_POLICY_UNAVAILABLE);
    }
}
