package com.project.rampway.members.service;

import com.project.rampway.auth.repository.RefreshSessionRepository;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.dto.MemberActivityDtos;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberConsentRepository;
import com.project.rampway.members.repository.MemberRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 문의가 활성 회원에게만 접수되고 기존 문의를 보존하는지 확인한다.
class MemberInquiryTest {
    private final MemberRepository members = mock(MemberRepository.class);
    private final MemberService service = new MemberService(members, mock(MemberConsentRepository.class),
            mock(RefreshSessionRepository.class), new ObjectMapper());

    // 답변 전에는 null을 응답에 유지하고 답변이 등록되면 내용과 작성 시각을 반환한다.
    @Test
    void readsInquiryBeforeAndAfterAnswer() {
        var member = new Member("customer", "hash", "고객", "customer@example.test", "01012345678",
                null, null, null, Instant.now());
        var id = UUID.randomUUID();
        when(members.findById(7L)).thenReturn(Optional.of(member));
        when(members.findOwnInquiry(7L, id.toString())).thenReturn(Optional.of("""
                {"id":"%s","status":"RECEIVED","answer":null}
                """.formatted(id))).thenReturn(Optional.of("""
                {"id":"%s","status":"ANSWERED","answer":{"content":"답변입니다.","createdAt":"2026-12-14T06:00:00Z"}}
                """.formatted(id)));

        var pending = service.getMyInquiry(7L, id);
        var answered = service.getMyInquiry(7L, id);

        var json = new ObjectMapper().valueToTree(pending);
        assertTrue(json.has("answer"));
        assertTrue(json.get("answer").isNull());
        assertEquals("답변입니다.", answered.answer().content());
        assertEquals(Instant.parse("2026-12-14T06:00:00Z"), answered.answer().createdAt());
    }

    // 다른 회원에게만 있는 문의는 현재 회원의 범위에서 찾지 못한다.
    @Test
    void returnsNotFoundForInquiryOutsideMemberScope() {
        var member = new Member("customer", "hash", "고객", "customer@example.test", "01012345678",
                null, null, null, Instant.now());
        var id = UUID.randomUUID();
        when(members.findById(7L)).thenReturn(Optional.of(member));
        when(members.findOwnInquiry(7L, id.toString())).thenReturn(Optional.empty());

        var error = assertThrows(ApiException.class, () -> service.getMyInquiry(7L, id));

        assertEquals(404, error.getStatus().value());
        assertEquals("INQUIRY_NOT_FOUND", error.getCode());
        verify(members).findOwnInquiry(7L, id.toString());
    }

    // 문의 조회는 지정된 회원과 상태만 요청하고 페이지 크기는 항상 10으로 고정한다.
    @Test
    void pagesOnlyTheRequestedMemberAndStatus() {
        var member = new Member("customer", "hash", "고객", "customer@example.test", "01012345678",
                null, null, null, Instant.now());
        var page = PageRequest.of(2, 10);
        when(members.findById(7L)).thenReturn(Optional.of(member));
        when(members.pageOwnInquiries(7L, "ANSWERED", page)).thenReturn(Page.empty(page));

        var result = service.getMyInquiries(7L,
                new MemberActivityDtos.InquirySearch(2, null, MemberActivityDtos.InquiryStatus.ANSWERED));

        assertEquals(2, result.page());
        assertEquals(10, result.size());
        verify(members).pageOwnInquiries(7L, "ANSWERED", page);
    }

    // 접수 상태와 UUID, 시각을 서버에서 만들고 기존 문의 배열에 추가한다.
    @Test
    void appendsNewInquiryWithReceivedStatus() {
        var member = new Member("customer", "hash", "고객", "customer@example.test", "01012345678",
                null, null, null, Instant.now());
        when(members.lockById(7L)).thenReturn(Optional.of(member));

        var first = service.createInquiry(7L, new MemberActivityDtos.InquiryRequest(" GENERAL ", "첫 문의", "처음 내용"));
        var second = service.createInquiry(7L, new MemberActivityDtos.InquiryRequest("BOOKING", "두 번째 문의", "안내 요청"));

        assertNotEquals(first.id(), second.id());
        assertEquals("GENERAL", first.category());
        assertEquals(MemberActivityDtos.InquiryStatus.RECEIVED, second.status());
        assertNull(second.answer());
        assertEquals(2, member.getInquiries().size());
        var saved = member.getInquiries().get(1);
        assertEquals(second.id().toString(), saved.get("id").asText());
        assertEquals("안내 요청", saved.get("content").asText());
        assertEquals("RECEIVED", saved.get("status").asText());
        assertEquals(second.createdAt().toString(), saved.get("createdAt").asText());
        assertTrue(saved.get("answer").isNull());
    }

    // 탈퇴한 회원은 조회되더라도 신규 문의가 추가되지 않는다.
    @Test
    void rejectsWithdrawnMember() {
        var member = new Member("customer", "hash", "고객", "customer@example.test", "01012345678",
                null, null, null, Instant.now());
        member.withdraw(Instant.now());
        when(members.lockById(7L)).thenReturn(Optional.of(member));

        assertEquals(401, assertThrows(ApiException.class, () -> service.createInquiry(
                7L, new MemberActivityDtos.InquiryRequest("BOOKING", "제목", "본문"))).getStatus().value());
        assertTrue(member.getInquiries().isEmpty());
    }
}
