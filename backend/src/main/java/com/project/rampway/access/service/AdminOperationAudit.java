package com.project.rampway.access.service;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** 환불·운항 변경의 수행자와 전후 값을 업무 트랜잭션에 함께 기록합니다. */
@Service
public class AdminOperationAudit {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public AdminOperationAudit(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    // 업무 변경과 감사 기록을 같은 트랜잭션에서 저장합니다.
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(long actor, Target type, long target, String action, Object before, Object after) {
        jdbc.sql("""
                insert into admin_operation_audits_records(actor_id, target_type, target_id, action, before_value, after_value)
                values (:actor, :type, :target, :action, cast(:before as jsonb), cast(:after as jsonb))
                """).param("actor", actor).param("type", type.name()).param("target", target)
                .param("action", action).param("before", json.writeValueAsString(before))
                .param("after", json.writeValueAsString(after)).update();
    }

    public enum Target { REFUND, VOYAGE }
}
