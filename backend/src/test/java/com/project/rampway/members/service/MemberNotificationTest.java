package com.project.rampway.members.service;

import com.project.rampway.auth.repository.RefreshSessionRepository;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.dto.MemberActivityDtos;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberConsentRepository;
import com.project.rampway.members.repository.MemberRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 알림 페이지와 전체 미읽음 집계가 같은 회원 범위를 사용하는지 확인한다.
class MemberNotificationTest {
    private final MemberRepository members = mock(MemberRepository.class);
    private final MemberService service = new MemberService(members, mock(MemberConsentRepository.class),
            mock(RefreshSessionRepository.class), new ObjectMapper());

    // 미읽음 알림만 같은 시각으로 처리하고 재요청에서는 변경 건수가 0이 된다.
    @Test
    void readsAllUnreadAndKeepsExistingReadTime() {
        var member = new Member("customer", "hash", "고객", "customer@example.test", "01012345678",
                null, null, null, Instant.now());
        String originalReadAt = "2026-12-14T04:00:00Z";
        var notifications = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        notifications.addObject().put("id", UUID.randomUUID().toString()).put("readAt", originalReadAt);
        notifications.addObject().put("id", UUID.randomUUID().toString()).putNull("readAt");
        notifications.addObject().put("id", UUID.randomUUID().toString());
        ReflectionTestUtils.setField(member, "notifications", notifications);
        when(members.lockById(7L)).thenReturn(Optional.of(member));

        var first = service.readAllMyNotifications(7L);
        var repeated = service.readAllMyNotifications(7L);

        assertEquals(new MemberActivityDtos.ReadAll(2, 0), first);
        assertEquals(new MemberActivityDtos.ReadAll(0, 0), repeated);
        assertEquals(originalReadAt, member.getNotifications().get(0).get("readAt").asText());
        assertTrue(member.getNotifications().get(1).hasNonNull("readAt"));
        assertEquals(member.getNotifications().get(1).get("readAt"), member.getNotifications().get(2).get("readAt"));
        verify(members, times(2)).lockById(7L);
    }

    // 활성 회원을 찾지 못하면 전체 읽음 처리도 수행하지 않는다.
    @Test
    void rejectsReadAllWithoutAnActiveMember() {
        when(members.lockById(7L)).thenReturn(Optional.empty());

        assertEquals(401, assertThrows(ApiException.class,
                () -> service.readAllMyNotifications(7L)).getStatus().value());
    }

    // 최초 요청만 읽은 시각을 기록하고 전체 미읽음 수 집계 전에 반영한다.
    @Test
    void keepsOriginalReadTimeOnRepeatedRequest() {
        var member = new Member("customer", "hash", "고객", "customer@example.test", "01012345678",
                null, null, null, Instant.now());
        UUID id = UUID.randomUUID();
        var notifications = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        notifications.addObject().put("id", id.toString()).putNull("readAt");
        notifications.addObject().put("id", UUID.randomUUID().toString()).putNull("readAt");
        ReflectionTestUtils.setField(member, "notifications", notifications);
        when(members.lockById(7L)).thenReturn(Optional.of(member));
        when(members.countUnreadNotifications(7L)).thenReturn(1L);

        var first = service.readMyNotification(7L, id);
        var repeated = service.readMyNotification(7L, id);

        assertEquals(id, first.id());
        assertEquals(first, repeated);
        assertEquals(1L, first.unreadCount());
        assertEquals(first.readAt().toString(), member.getNotifications().get(0).get("readAt").asText());
        assertTrue(member.getNotifications().get(1).get("readAt").isNull());
        var order = inOrder(members);
        order.verify(members).lockById(7L);
        order.verify(members).flush();
        order.verify(members).countUnreadNotifications(7L);
        order.verify(members).lockById(7L);
        order.verify(members).flush();
        order.verify(members).countUnreadNotifications(7L);
    }

    // 자신의 알림 배열에 없는 ID는 404를 반환하고 집계나 저장을 하지 않는다.
    @Test
    void refusesUnknownNotificationInMemberScope() {
        var member = new Member("customer", "hash", "고객", "customer@example.test", "01012345678",
                null, null, null, Instant.now());
        when(members.lockById(7L)).thenReturn(Optional.of(member));

        var error = assertThrows(ApiException.class, () -> service.readMyNotification(7L, UUID.randomUUID()));

        assertEquals(404, error.getStatus().value());
        assertEquals("NOTIFICATION_NOT_FOUND", error.getCode());
        verify(members, never()).flush();
        verify(members, never()).countUnreadNotifications(anyLong());
    }

    // 알림 목록을 읽지 않고 회원 본인의 전체 미읽음 수만 반환한다.
    @Test
    void returnsUnreadCountWithoutLoadingNotifications() {
        var member = new Member("customer", "hash", "고객", "customer@example.test", "01012345678",
                null, null, null, Instant.now());
        when(members.findById(7L)).thenReturn(Optional.of(member));
        when(members.countUnreadNotifications(7L)).thenReturn(13L, 0L);

        assertEquals(13L, service.getMyUnreadNotificationCount(7L).unreadCount());
        assertEquals(0L, service.getMyUnreadNotificationCount(7L).unreadCount());
        verify(members, never()).pageOwnNotifications(anyLong(), anyBoolean(), any());
    }

    // 비활성 회원은 미읽음 집계 전에 거절한다.
    @Test
    void rejectsInactiveMemberBeforeCounting() {
        when(members.findById(7L)).thenReturn(Optional.empty());

        assertEquals(401, assertThrows(ApiException.class,
                () -> service.getMyUnreadNotificationCount(7L)).getStatus().value());
        verify(members, never()).countUnreadNotifications(anyLong());
    }

    // 목록이 미읽음으로 제한되어도 해당 페이지가 아닌 회원 전체의 미읽음 수를 반환한다.
    @Test
    void keepsUnreadCountAcrossBothListFilters() {
        var member = new Member("customer", "hash", "고객", "customer@example.test", "01012345678",
                null, null, null, Instant.now());
        when(members.findById(7L)).thenReturn(Optional.of(member));
        var first = PageRequest.of(0, 10);
        var second = PageRequest.of(1, 10);
        when(members.pageOwnNotifications(7L, false, first)).thenReturn(Page.empty(first));
        when(members.pageOwnNotifications(7L, true, second)).thenReturn(new PageImpl<>(List.of("""
                {"id":"00000000-0000-0000-0000-000000000001","title":"알림",
                 "createdAt":"2026-12-14T05:00:00Z","readAt":null}
                """), second, 11));
        when(members.countUnreadNotifications(7L)).thenReturn(11L);

        var all = service.getMyNotifications(7L, new MemberActivityDtos.NotificationSearch(null, null, null));
        var unread = service.getMyNotifications(7L, new MemberActivityDtos.NotificationSearch(1, null, true));

        assertEquals(0, all.page());
        assertEquals(1, unread.page());
        assertEquals(10, unread.size());
        assertEquals(11L, all.unreadCount());
        assertEquals(11L, unread.unreadCount());
        assertEquals(1, unread.content().size());
        assertNull(unread.content().getFirst().readAt());
        verify(members, times(2)).countUnreadNotifications(7L);
    }
}
