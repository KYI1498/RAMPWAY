package com.project.rampway.access.dto;

import org.springframework.data.domain.Page;

import java.util.List;

/** 목록과 페이지 정보를 프런트엔드 공통 형식으로 반환합니다. */
public record AdminPage<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
    public static <T> AdminPage<T> from(Page<T> result) {
        return new AdminPage<>(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }
}
