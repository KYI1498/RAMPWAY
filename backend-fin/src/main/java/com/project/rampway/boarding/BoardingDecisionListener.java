package com.project.rampway.boarding;

import com.project.rampway.placement.admin.service.PlacementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class BoardingDecisionListener {
    private static final Logger log = LoggerFactory.getLogger(BoardingDecisionListener.class);
    private final BoardingCallService calls;
    private final PlacementService placement;

    public BoardingDecisionListener(BoardingCallService calls, PlacementService placement) {
        this.calls = calls;
        this.placement = placement;
    }

    @TransactionalEventListener
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void afterDecision(BoardingCallService.DecisionRecorded decision) {
        try {
            if (decision.noShow()) {
                // 실제 승선 차량은 고정하고 미탑승 차량은 입력에서 제외한다.
                placement.recommend(decision.vesselActor(), decision.stop(), PlacementService.Mode.REARRANGEMENT);
                calls.notifyReplan(decision.stop(), decision.vesselActor(), true);
            } else {
                calls.start(decision.vesselActor(), decision.stop());
            }
        } catch (RuntimeException failure) {
            log.error("기항지 {} 승선 결정 후 후속 처리 실패", decision.stop(), failure);
            if (decision.noShow()) calls.notifyReplan(decision.stop(), decision.vesselActor(), false);
        }
    }
}
