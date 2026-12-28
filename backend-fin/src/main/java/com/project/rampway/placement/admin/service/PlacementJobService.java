package com.project.rampway.placement.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.json.JpaJson;
import com.project.rampway.placement.entity.PlacementJob;
import com.project.rampway.placement.repository.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.Optional;

// AI 작업을 대기·진행·완료·실패·취소 상태로 관리하고 여러 워커의 중복 실행을 막는다.
@Service
@Transactional
public class PlacementJobService {
    private final PlacementJobRepository jobs;
    private final JpaJson json;
    // 실패 상세를 작업의 JSONB 컬럼에 저장한다.
    public void rememberFailure(long id, java.util.Map<String, Object> details) {
        if (details.isEmpty()) return;
        var job = jobs.findByIdForUpdate(id).orElseThrow();
        if ("RUNNING".equals(job.getStatus())) job.setErrorDetails(json.persist(json.view(details)));
    }

    public JsonNode failureDetails(long id) {
        var details = jobs.findById(id).orElseThrow().getErrorDetails();
        return details == null ? null : json.view(details);
    }

    public PlacementJobService(PlacementJobRepository jobs, JpaJson json) {
        this.jobs = jobs;
        this.json = json;
    }

    private long insert(
            long stop, long voyage, long actor, JsonNode input, String mode, boolean complete) {
        var job = PlacementJob.createForAdmin();
        job.setVoyageStopId(stop);
        job.setVoyageId(voyage);
        job.setRequestedBy(actor);
        job.setInputSnapshot(json.persist(input));
        job.setRulesVersion("v1");
        job.setExecutionMode(mode);
        job.setStatus(complete ? "SUCCEEDED" : "QUEUED");
        job.setRequestedAt(Instant.now().truncatedTo(MICROS));
        if (complete) {
            job.setStartedAt(Instant.now().truncatedTo(MICROS));
            job.setFinishedAt(Instant.now().truncatedTo(MICROS));
        }
        return jobs.saveAndFlush(job).getId();
    }

    // 동기 추천 결과용 SUCCEEDED 작업과 요청·시작·종료 시각을 저장한다.
    public long insertSucceeded(long stop, long voyage, long actor, JsonNode input, String mode) {
        return insert(stop, voyage, actor, input, mode, true);
    }

    // 비동기 작업의 입력 스냅샷을 QUEUED로 저장한다.
    public long insertQueued(long stop, long voyage, long actor, JsonNode input, String mode) {
        return insert(stop, voyage, actor, input, mode, false);
    }

    // 동기 요청도 같은 기항지의 활성 작업으로 등록한다.
    public long insertRunning(long stop, long voyage, long actor, JsonNode input, String mode) {
        long id = insert(stop, voyage, actor, input, mode, false);
        var job = jobs.findByIdForUpdate(id).orElseThrow();
        job.setStatus("RUNNING");
        job.setStartedAt(Instant.now().truncatedTo(MICROS));
        return id;
    }

    // 작업을 잠가 대기·진행 상태에서만 취소를 허용한다.
    public int cancelPending(long id) {
        var job = jobs.findByIdForUpdate(id).orElseThrow();
        if (!java.util.List.of("QUEUED", "RUNNING").contains(job.getStatus())) return 0;
        job.setStatus("CANCELLED");
        job.setFinishedAt(Instant.now().truncatedTo(MICROS));
        return 1;
    }

    // 완료·취소 경합을 막도록 작업을 잠가 현재 상태를 조회한다.
    public String statusForUpdate(long id) {
        return jobs.findByIdForUpdate(id).orElseThrow().getStatus();
    }

    // 결과 반영을 마친 작업을 SUCCEEDED로 변경한다.
    public void markSucceeded(long id) {
        var job = jobs.findByIdForUpdate(id).orElseThrow();
        job.setStatus("SUCCEEDED");
        job.setFinishedAt(Instant.now().truncatedTo(MICROS));
    }

    // 제한 시간을 넘긴 RUNNING 작업만 잠가 타임아웃 실패로 변경한다.
    public void failTimedOut() {
        for (var job :
                jobs.findAllByStatusAndStartedAtBefore(
                        "RUNNING", Instant.now().truncatedTo(MICROS).minusSeconds(300))) {
            job.setStatus("FAILED");
            job.setErrorCode("PLACEMENT_WORKER_TIMEOUT");
            job.setFinishedAt(Instant.now().truncatedTo(MICROS));
        }
    }

    // 행 잠금과 SKIP LOCKED로 가장 이른 QUEUED 작업 하나를 확보하여 RUNNING으로 전환한다.
    public Optional<QueuedJob> claimNext() {
        return jobs.findFirstByStatusOrderByRequestedAtAscIdAsc("QUEUED")
                .map(
                        job -> {
                            job.setStatus("RUNNING");
                            job.setStartedAt(Instant.now().truncatedTo(MICROS));
                            return new QueuedJob(
                                    job.getId(),
                                    job.getRequestedBy(),
                                    job.getVoyageStopId(),
                                    job.getExecutionMode(),
                                    json.view(job.getInputSnapshot()), job.getRequestSource(), job.getRequestKey());
                        });
    }

    // 아직 RUNNING인 작업에만 실패 코드·종료 시각을 기록한다.
    public void failRunning(long id, String code) {
        var job = jobs.findByIdForUpdate(id).orElseThrow();
        if ("RUNNING".equals(job.getStatus())) {
            job.setStatus("FAILED");
            job.setFinishedAt(Instant.now().truncatedTo(MICROS));
            job.setErrorCode(code);
        }
    }

    // 작업 권한 검사용 기항지 ID를 읽는다.
    public Optional<Long> findStopId(long id) {
        return jobs.findById(id).map(PlacementJob::getVoyageStopId);
    }

    public Optional<Long> findActiveForStop(long stop) {
        return jobs.findFirstByVoyageStopIdAndStatusInAndExecutionModeInOrderByRequestedAtDescIdDesc(
                stop, java.util.List.of("QUEUED", "RUNNING"),
                java.util.List.of("FINAL", "REARRANGEMENT")).map(PlacementJob::getId);
    }

    // 관리자 작업 상태 응답용 정보를 조회한다.
    public JsonNode findRow(long id) {
        return json.view(jobs.findById(id).orElseThrow());
    }

    public record QueuedJob(long id, Long actor, long stop, String mode, JsonNode input,
                            String source, String key) {
        public QueuedJob(long id, Long actor, long stop, String mode, JsonNode input) {
            this(id, actor, stop, mode, input, "STAFF", null);
        }
    }

    // 시스템 작업은 저장된 요청 출처와 키를 잠금 상태에서 다시 확인한다.
    public boolean isRunningSystemJob(long id, long stop, long voyage) {
        var job = jobs.findByIdForUpdate(id).orElseThrow();
        return "RUNNING".equals(job.getStatus())
                && "SYSTEM".equals(job.getRequestSource())
                && job.getRequestedBy() == null
                && "FINAL".equals(job.getExecutionMode())
                && job.getVoyageStopId() == stop && job.getVoyageId() == voyage
                && ("online-close:" + voyage + ":" + stop).equals(job.getRequestKey());
    }

    // 최초 시스템 요청의 정책 스냅샷을 실제 엔진 입력으로 확장해 보관한다.
    public void saveSystemInput(long id, JsonNode input) {
        var job = jobs.findByIdForUpdate(id).orElseThrow();
        if ("RUNNING".equals(job.getStatus())) job.setInputSnapshot(json.persist(input));
    }
}
