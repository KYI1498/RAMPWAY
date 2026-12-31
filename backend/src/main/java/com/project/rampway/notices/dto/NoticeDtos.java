package com.project.rampway.notices.dto;

import java.time.Instant;

// notices 도메인의 공개 응답 계약이다.
public final class NoticeDtos {
    private NoticeDtos() {}

    // 공지 목록 항목에는 본문을 포함하지 않는다.
    public record NoticeItem(Long id, String category, String title, boolean isPinned, Instant publishedAt, int viewCount) {}

    // 공지 상세에는 작성자 표시명과 본문을 제공한다.
    public record NoticeDetail(Long id, String category, String title, boolean isPinned,
                               Instant publishedAt, int viewCount, String content, String authorName) {}
}
