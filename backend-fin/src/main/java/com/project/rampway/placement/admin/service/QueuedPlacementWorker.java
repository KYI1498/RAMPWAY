package com.project.rampway.placement.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.placement.admin.service.PlacementEngineClient;
import com.project.rampway.placement.admin.service.PlacementJobService;
import com.project.rampway.placement.admin.service.PlacementJobService.QueuedJob;
import com.project.rampway.placement.admin.service.PlacementService;
import com.project.rampway.placement.admin.service.PlacementService.Mode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 대기 중인 AI 작업을 하나씩 확보해 실행하고 취소·실패·시간 초과 상태를 반영한다.
@Component
@EnableScheduling
@ConditionalOnProperty(name = "rampway.placement.queue-enabled", havingValue = "true")
class QueuedPlacementWorker {
    private static final Logger LOGGER = LoggerFactory.getLogger(QueuedPlacementWorker.class);
    private final PlacementJobService jobs;
    private final PlacementEngineClient engine;
    private final PlacementService placement;

    QueuedPlacementWorker(
            PlacementJobService jobs, PlacementEngineClient engine, PlacementService placement) {
        this.jobs = jobs;
        this.engine = engine;
        this.placement = placement;
    }

    // 실행 중 멈춘 작업을 정리한 뒤 다른 워커가 확보하지 않은 대기 작업 하나를 실행한다.
    @Scheduled(fixedDelay = 1000)
    public void runNext() {
        jobs.failTimedOut();
        jobs.claimNext().ifPresent(this::execute);
    }

    private void execute(QueuedJob job) {
        try {
            // 작업 확보를 먼저 커밋하고 AI 호출은 DB 잠금 없이 진행한다. 결과를 저장할 때 작업 상태를 다시 확인한다.
            if ("SYSTEM".equals(job.source())) {
                var input = placement.prepareSystem(job);
                var candidates = engine.request("recommend", input).path("candidates");
                placement.finishSystem(job, input, candidates);
                return;
            }
            if (!"STAFF".equals(job.source()) || job.actor() == null)
                throw new IllegalStateException("배치 요청 출처 또는 관리자 정보가 올바르지 않습니다.");
            var candidates = engine.request("recommend", job.input()).path("candidates");
            placement.finishQueued(
                    job.actor(),
                    job.stop(),
                    Mode.valueOf(job.mode()),
                    job.id(),
                    job.input(),
                    candidates);
        } catch (AdminRequestException error) {
            jobs.rememberFailure(job.id(), error.properties());
            jobs.failRunning(job.id(), error.code());
        } catch (RuntimeException error) {
            LOGGER.warn("Placement job {} failed", job.id(), error);
            jobs.failRunning(job.id(), "PLACEMENT_JOB_FAILED");
        }
    }
}
