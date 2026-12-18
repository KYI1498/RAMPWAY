package com.project.rampway.placement.repository;

<<<<<<< HEAD
import com.project.rampway.placement.entity.PlacementJob;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

// placement_jobs 영속 데이터에 접근한다.
public interface PlacementJobRepository extends JpaRepository<PlacementJob, Long>, JpaSpecificationExecutor<PlacementJob> {

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from PlacementJob e where e.id = :id")
    Optional<PlacementJob> findByIdForUpdate(@Param("id") Long id);

    List<PlacementJob> findByVoyageStopId(Long voyageStopId);

    Page<PlacementJob> findByVoyageStopId(Long voyageStopId, Pageable page);

    List<PlacementJob> findByVoyageId(Long voyageId);

    Page<PlacementJob> findByVoyageId(Long voyageId, Pageable page);

    List<PlacementJob> findByStatusOrderByRequestedAt(String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.QueryHints(
            @jakarta.persistence.QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    Optional<PlacementJob> findFirstByStatusOrderByRequestedAtAscIdAsc(String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<PlacementJob> findAllByStatusAndStartedAtBefore(String status, java.time.Instant before);
=======
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;

/** 배치 작업의 확보·취소·완료와 작업 상태 조회를 관리합니다. */
@Repository
public class PlacementJobRepository {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public PlacementJobRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public long insertSucceeded(long stopId, long voyageId, long actor, JsonNode input, String mode) {
        return jdbc.sql("""
                insert into placement_jobs (voyage_stop_id, voyage_id, requested_by, status, input_snapshot,
                    rules_version, started_at, finished_at, execution_mode)
                values (:stop, :voyage, :actor, 'SUCCEEDED', cast(:input as jsonb), 'v1', now(), now(), :mode)
                returning id
                """).param("stop", stopId).param("voyage", voyageId).param("actor", actor)
                .param("input", input.toString()).param("mode", mode).query(Long.class).single();
    }

    public long insertQueued(long stopId, long voyageId, long actor, JsonNode input, String mode) {
        return jdbc.sql("""
                insert into placement_jobs (voyage_stop_id, voyage_id, requested_by, input_snapshot,
                    rules_version, execution_mode)
                values (:stop, :voyage, :actor, cast(:input as jsonb), 'v1', :mode) returning id
                """).param("stop", stopId).param("voyage", voyageId).param("actor", actor)
                .param("input", input.toString()).param("mode", mode).query(Long.class).single();
    }

    public int cancelPending(long id) {
        return jdbc.sql("""
                update placement_jobs set status = 'CANCELLED', finished_at = clock_timestamp()
                where id = :id and status in ('QUEUED', 'RUNNING')
                """).param("id", id).update();
    }

    public String statusForUpdate(long job) {
        return jdbc.sql("select status from placement_jobs where id = :id for update")
                .param("id", job).query(String.class).single();
    }

    public void markSucceeded(long job) {
        jdbc.sql("update placement_jobs set status = 'SUCCEEDED', finished_at = clock_timestamp() where id = :id")
                .param("id", job).update();
    }

    public void failTimedOut() {
        jdbc.sql("""
                update placement_jobs set status = 'FAILED', finished_at = clock_timestamp(),
                    error_code = 'PLACEMENT_WORKER_TIMEOUT'
                where status = 'RUNNING' and started_at < clock_timestamp() - interval '5 minutes'
                """).update();
    }

    public Optional<QueuedJob> claimNext() {
        // 한 SQL 문으로 작업을 가져와 다른 워커와의 중복 실행을 막습니다.
        return jdbc.sql("""
                update placement_jobs set status = 'RUNNING', started_at = clock_timestamp()
                where id = (select id from placement_jobs where status = 'QUEUED'
                    order by requested_at, id limit 1 for update skip locked)
                returning id, requested_by, voyage_stop_id, execution_mode, input_snapshot
                """).query((row, index) -> new QueuedJob(row.getLong(1), row.getLong(2), row.getLong(3),
                        row.getString(4), json.readTree(row.getString(5)))).optional();
    }

    public void failRunning(long job, String code) {
        jdbc.sql("""
                update placement_jobs set status = 'FAILED', finished_at = clock_timestamp(), error_code = :code
                where id = :id and status = 'RUNNING'
                """).param("id", job).param("code", code).update();
    }

    public record QueuedJob(long id, long actor, long stop, String mode, JsonNode input) {}

    public Optional<Long> findStopId(long id) {
        return jdbc.sql("select voyage_stop_id from placement_jobs where id = :id")
                .param("id", id).query(Long.class).optional();
    }

    public JsonNode findRow(long job) {
        return jdbc.sql("select to_jsonb(j) from placement_jobs j where id = :id")
                .param("id", job).query((row, index) -> json.readTree(row.getString(1))).single();
    }
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
}
