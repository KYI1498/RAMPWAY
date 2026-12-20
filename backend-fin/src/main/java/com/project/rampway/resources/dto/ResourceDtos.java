package com.project.rampway.resources.dto;

import java.time.Instant;
import java.util.List;
import com.project.rampway.attachments.dto.AttachmentItem;

// resources 도메인의 공개 응답 계약이다.
public final class ResourceDtos {
    private ResourceDtos() {}

    // 자료 목록은 다운로드 수와 첨부 여부를 제공한다.
    public record ResourceItem(Long id, String category, String title, Instant publishedAt,
                               int viewCount, int downloadCount, boolean hasAttachments) {}

    // 자료 상세에서 공개 첨부 목록과 본문을 제공한다.
    public record ResourceDetail(Long id, String category, String title, Instant publishedAt,
                                 int viewCount, int downloadCount, String content, String authorName,
                                 List<AttachmentItem> attachments) {}
}
