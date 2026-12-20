package com.project.rampway.common.dto;

import java.util.List;
import org.springframework.data.domain.Page;

// 게시판이 직접 읽는 페이지 응답 구조다.
public record PageResponse<T>(
        List<T> content, int page, int size, long totalElements, int totalPages, boolean first, boolean last
) {
    // Spring Data 페이지를 내부 페이징 객체 노출 없이 변환한다.
    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages(), page.isFirst(), page.isLast());
    }
}
