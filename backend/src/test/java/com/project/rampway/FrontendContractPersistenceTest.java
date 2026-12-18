package com.project.rampway;

import com.project.rampway.notices.repository.NoticeRepository;
import com.project.rampway.notices.service.NoticeService;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

// 스키마가 설치된 검증용 PostgreSQL에서 실제 페이지 쿼리를 실행한다.
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RAMPWAY_CONTRACT_DB", matches = "true")
@Transactional
class FrontendContractPersistenceTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;
    @Autowired NoticeRepository notices;
    @Autowired NoticeService noticeService;

    @Test
    void pagesMemberActivityAndPublicNotices() {
        // 두 회원의 JSONB 데이터를 분리하고 알림 목록보다 큰 전체 미읽음 개수를 검증한다.
        Long owner = member("contract-owner");
        Long other = member("contract-other");
        jdbc.update("""
                update members set inquiries = cast(? as jsonb), notifications = cast(? as jsonb) where id = ?
                """, """
                [{"id":"c","status":"RECEIVED","createdAt":"2026-01-02T01:00:00+09:00"},
                 {"id":"b","status":"ANSWERED","createdAt":"2026-01-03T00:00:00Z"},
                 {"id":"a","status":"RECEIVED","createdAt":"2026-01-01T15:00:00Z"}]
                """, """
                [{"id":"c","createdAt":"2026-01-02T01:00:00+09:00","readAt":null},
                 {"id":"b","createdAt":"2026-01-01T17:00:00Z","readAt":"2026-01-02T00:00:00Z"},
                 {"id":"a","createdAt":"2026-01-01T15:00:00Z","readAt":null}]
                """, owner);
        var first = members.pageOwnInquiries(owner, "RECEIVED", PageRequest.of(0, 1));
        assertEquals(2, first.getTotalElements());
        assertTrue(first.getContent().getFirst().contains("\"c\""));
        assertTrue(members.pageOwnInquiries(owner, "RECEIVED", PageRequest.of(1, 1))
                .getContent().getFirst().contains("\"a\""));
        assertTrue(members.pageOwnInquiries(owner, "ANSWERED", PageRequest.of(0, 10))
                .getContent().getFirst().contains("\"b\""));
        assertTrue(members.pageOwnInquiries(other, null, PageRequest.of(0, 10)).isEmpty());
        assertTrue(members.findOwnInquiry(other, "a").isEmpty());
        var unread = members.pageOwnNotifications(owner, true, PageRequest.of(0, 1));
        assertEquals(2, unread.getTotalElements());
        assertTrue(unread.getContent().getFirst().contains("\"c\""));
        assertTrue(members.pageOwnNotifications(owner, false, PageRequest.of(0, 10))
                .getContent().getFirst().contains("\"b\""));
        assertTrue(members.pageOwnNotifications(other, false, PageRequest.of(0, 10)).isEmpty());
        assertEquals(2, members.countUnreadNotifications(owner));
        assertEquals(0, members.countUnreadNotifications(other));

        // 게시 시각과 검색 범위가 일치하는 공개 공지만 DB에서 페이지 처리한다.
        jdbc.update("""
                insert into notices(author_id, title, content, status, published_at)
                values (?, 'Contract title', 'Content', 'PUBLISHED', now()),
                       (?, 'Contract hidden', 'Content', 'HIDDEN', now())
                """, owner, owner);
        var publicPage = notices.searchPublished("ko", null, "contract", true, false, Instant.now(), PageRequest.of(0, 1));
        assertEquals(1, publicPage.getTotalElements());
        assertEquals("Contract title", publicPage.getContent().getFirst().getTitle());
    }

    // 게시된 공지의 상세와 증가한 조회수가 실제 DB에 반영되는지 검증한다.
    @Test
    void readsOnlyPublishedNoticeAndIncrementsViews() {
        Long author = member("notice-detail-author");
        Long published = jdbc.queryForObject("""
                insert into notices(author_id, title, content, status, published_at, view_count)
                values (?, 'Public title', 'Public body', 'PUBLISHED', now() - interval '1 minute', 2)
                returning id
                """, Long.class, author);
        Long scheduled = jdbc.queryForObject("""
                insert into notices(author_id, title, content, status, published_at)
                values (?, 'Scheduled title', 'Scheduled body', 'PUBLISHED', now() + interval '1 day')
                returning id
                """, Long.class, author);

        var detail = noticeService.detail(published, "ko");

        assertEquals("Public title", detail.title());
        assertEquals("Public body", detail.content());
        assertEquals("Fixture", detail.authorName());
        assertNotNull(detail.publishedAt());
        assertEquals(3, detail.viewCount());
        assertEquals(3, jdbc.queryForObject("select view_count from notices where id = ?", Integer.class, published));
        assertEquals(0, jdbc.queryForObject("select view_count from notices where id = ?", Integer.class, scheduled));
        assertEquals("NOTICE_NOT_FOUND", assertThrows(ApiException.class, () -> noticeService.detail(scheduled, "ko")).getCode());
    }

    // 테스트 종료 시 롤백되는 최소 회원 데이터를 준비한다.
    private Long member(String loginId) {
        return jdbc.queryForObject("""
                insert into members(login_id, password_hash, name, email, phone_number)
                values (?, 'fixture', 'Fixture', ?, '01000000000') returning id
                """, Long.class, loginId, loginId + "@example.test");
    }
}
