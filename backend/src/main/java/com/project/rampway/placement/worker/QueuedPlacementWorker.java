package com.project.rampway.placement.worker;

import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.placement.gateway.PlacementEngine;
import com.project.rampway.placement.service.PlacementService;
import com.project.rampway.placement.service.PlacementService.Mode;
import com.project.rampway.placement.repository.PlacementJobRepository;
import com.project.rampway.placement.repository.PlacementJobRepository.QueuedJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 대기 중인 배치 작업을 실행하며 취소된 작업의 결과는 저장하지 않습니다. */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "rampway.placement.queue-enabled", havingValue = "true")
class QueuedPlacementWorker {
    private static final Logger LOGGER = LoggerFactory.getLogger(QueuedPlacementWorker.class);
    private final PlacementJobRepository jobs;
    private final PlacementEngine engine;
    private final PlacementService placement;

    QueuedPlacementWorker(PlacementJobRepository jobs, PlacementEngine engine, PlacementService placement) {
        this.jobs = jobs;
        this.engine = engine;
        this.placement = placement;
    }

    @Scheduled(fixedDelay = 1000)
    public void runNext() {
        jobs.failTimedOut();
        jobs.claimNext().ifPresent(this::execute);
    }

    private void execute(QueuedJob job) {
        try {
            // 작업 확보는 먼저 커밋됩니다. 엔진 호출은 트랜잭션 밖에서 하고 결과 저장 시 상태를 다시 확인합니다.
            var candidates = engine.request("recommend", job.input()).path("candidates");
            placement.finishQueued(job.actor(), job.stop(), Mode.valueOf(job.mode()), job.id(), job.input(), candidates);
        } catch (AdminRequestException error) {
            jobs.failRunning(job.id(), error.code());
        } catch (RuntimeException error) {
            LOGGER.warn("Placement job {} failed", job.id(), error);
            jobs.failRunning(job.id(), "PLACEMENT_JOB_FAILED");
        }
    }
}
