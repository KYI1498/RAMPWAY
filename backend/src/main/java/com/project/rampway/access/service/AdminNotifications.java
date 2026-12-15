package com.project.rampway.access.service;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.member.domain.MemberRole;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

/** 업무 이벤트를 알림으로 기록하고 수신자 범위에서 조회합니다. */
@Service
public class AdminNotifications {
    private static final String FIELDS = "id, event_type, target_type, target_id, title, message, created_at, read_at";
    private static final String MEMBER_EVENTS = " and event_type in ('REFUND_COMPLETED', 'INQUIRY_ANSWERED')";
    private static final RowMapper<Item> ITEM = (row, index) -> new Item(row.getLong("id"), row.getString("event_type"),
            row.getString("title"), row.getString("message"), new Link(row.getString("target_type"), row.getLong("target_id")),
            row.getObject("created_at", OffsetDateTime.class), row.getObject("read_at", OffsetDateTime.class));
    private final JdbcClient jdbc;

    public AdminNotifications(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 업무 이벤트 저장에 성공한 경우에만 알림을 남깁니다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void send(Event event, long target, Long recipient) {
        jdbc.sql("""
                insert into admin_notifications_records(member_id,event_type,target_type,target_id,title,message)
                select id, :event, :targetType, :target, :title, :message from members
                where status = 'ACTIVE' and role = :role and (cast(:recipient as bigint) is null or id = :recipient)
                order by id
                """).param("event", event.name()).param("targetType", event.targetType).param("target", target)
                .param("title", event.title).param("message", event.message).param("role", event.role.name())
                .param("recipient", recipient, java.sql.Types.BIGINT).update();
    }

    /** 상태 전이를 저장한 트랜잭션에서 해당 업무의 회원 알림을 한 번 기록합니다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void sendToMember(MemberEvent event, long target, long memberId) {
        jdbc.sql("""
                insert into admin_notifications_records(member_id,event_type,target_type,target_id,title,message)
                values (:member, :event, :targetType, :target, :title, :message)
                """).param("member", memberId).param("event", event.name()).param("targetType", event.targetType)
                .param("target", target).param("title", event.title).param("message", event.message).update();
    }

    /** 건수와 목록을 동일한 읽기 스냅샷에서 조회합니다. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminPage<Item> list(long member, boolean unreadOnly, int page, int size) {
        return list(member, unreadOnly, page, size, "");
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminPage<Item> listForMember(long member, boolean unreadOnly, int page, int size) {
        return list(member, unreadOnly, page, size, MEMBER_EVENTS);
    }

    private AdminPage<Item> list(long member, boolean unreadOnly, int page, int size, String eventFilter) {
        String scope = " from admin_notifications_records where member_id = :member and (not :unread or read_at is null)" + eventFilter;
        long total = jdbc.sql("select count(*)" + scope).param("member", member).param("unread", unreadOnly).query(Long.class).single();
        var content = jdbc.sql("select " + FIELDS + scope + " order by created_at desc, id desc limit :size offset :offset")
                .param("member", member).param("unread", unreadOnly).param("size", size).param("offset", (long) page * size)
                .query(ITEM).list();
        return new AdminPage<>(content, page, size, total, (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size));
    }

    public long unread(long member) {
        return unread(member, "");
    }

    public long unreadForMember(long member) {
        return unread(member, MEMBER_EVENTS);
    }

    private long unread(long member, String eventFilter) {
        return jdbc.sql("select count(*) from admin_notifications_records where member_id = :member and read_at is null" + eventFilter)
                .param("member", member).query(Long.class).single();
    }

    /** 본인에게 발송된 알림만 처리하고 재요청에는 최초 읽음 시각을 유지합니다. */
    public Item read(long member, long id) {
        return read(member, id, "");
    }

    public Item readForMember(long member, long id) {
        return read(member, id, MEMBER_EVENTS);
    }

    private Item read(long member, long id, String eventFilter) {
        return jdbc.sql("""
                update admin_notifications_records set read_at = coalesce(read_at, clock_timestamp())
                where id = :id and member_id = :member
                """ + eventFilter + " returning " + FIELDS).param("id", id).param("member", member).query(ITEM).optional()
                .orElseThrow(() -> new AdminRequestException(HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "알림을 찾을 수 없습니다."));
    }

    public enum Event {
        INQUIRY_RECEIVED(MemberRole.ADMIN, "INQUIRY", "새 1:1 문의", "답변을 기다리는 문의가 등록되었습니다."),
        CANCELLATION_REQUESTED(MemberRole.ADMIN, "CANCELLATION_REQUEST", "새 예약 취소 요청", "확인이 필요한 취소 요청이 등록되었습니다."),
        REFUND_REQUESTED(MemberRole.SUPER_ADMIN, "REFUND", "새 환불 요청", "심사가 필요한 환불 요청이 등록되었습니다."),
        VESSEL_ASSIGNED(MemberRole.VESSEL_MANAGER, "VESSEL", "선박 담당 배정", "새 담당 선박이 배정되었습니다."),
        STOP_ASSIGNED(MemberRole.FIELD_MANAGER, "VOYAGE_STOP", "기항지 담당 배정", "새 담당 기항지가 배정되었습니다.");

        private final MemberRole role;
        private final String targetType;
        private final String title;
        private final String message;

        Event(MemberRole role, String targetType, String title, String message) {
            this.role = role;
            this.targetType = targetType;
            this.title = title;
            this.message = message;
        }
    }

    public enum MemberEvent {
        REFUND_COMPLETED("REFUND", "환불 완료", "환불이 완료됐어요."),
        INQUIRY_ANSWERED("INQUIRY", "1:1 문의 답변", "1:1 문의에 답변이 등록됐어요.");

        private final String targetType;
        private final String title;
        private final String message;

        MemberEvent(String targetType, String title, String message) {
            this.targetType = targetType;
            this.title = title;
            this.message = message;
        }
    }

    public record Link(String type, long id) {}
    public record Item(long id, String eventType, String title, String message, Link target,
                       OffsetDateTime createdAt, OffsetDateTime readAt) {}
}
