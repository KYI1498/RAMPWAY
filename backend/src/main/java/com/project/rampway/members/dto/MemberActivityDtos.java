package com.project.rampway.members.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.dto.ListPaging;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// 회원 본인의 문의와 알림 응답 계약이다.
public final class MemberActivityDtos {
    private MemberActivityDtos() {}

    // 문의 접수와 운영자 답변 상태를 표시한다.
    public enum InquiryStatus { RECEIVED, ANSWERED }
    public record InquirySearch(@Min(0) Integer page, @Min(ListPaging.SIZE) @Max(ListPaging.SIZE) Integer size,
                                InquiryStatus status) {}
    public record InquiryRequest(@NotBlank @Size(max = 30) String category, @NotBlank @Size(max = 200) String title,
                                 @NotBlank @Size(max = 5000) String content) {}

    // 답변 전에는 InquiryDetail.answer가 null이다.
    public record Answer(String content, Instant createdAt) {}
    public record InquiryItem(UUID id, String category, String title, InquiryStatus status, Instant createdAt) {}
    public record InquiryDetail(UUID id, String category, String title, String content, InquiryStatus status,
                                Instant createdAt, @JsonInclude(JsonInclude.Include.ALWAYS) Answer answer) {}

    // 미읽음 알림은 readAt가 null이며 화면 대상이 없으면 두 대상 필드 모두 null이다.
    public record NotificationSearch(@Min(0) Integer page, @Min(ListPaging.SIZE) @Max(ListPaging.SIZE) Integer size,
                                     Boolean unreadOnly) {}
    public record Notification(UUID id, String type, String title, Instant createdAt, Instant readAt,
                               String targetType, String targetId) {}
    public record NotificationPage(List<Notification> content, int page, int size, long totalElements, int totalPages,
                                   boolean first, boolean last, long unreadCount) {
        // 공통 페이지 필드에 전체 미읽음 개수만 추가한다.
        public static NotificationPage from(PageResponse<Notification> page, long unreadCount) {
            return new NotificationPage(page.content(), page.page(), page.size(), page.totalElements(),
                    page.totalPages(), page.first(), page.last(), unreadCount);
        }
    }
    public record UnreadCount(long unreadCount) {}
    public record ReadNotification(UUID id, Instant readAt, long unreadCount) {}
    public record ReadAll(long updatedCount, long unreadCount) {}
}
