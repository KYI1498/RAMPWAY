package com.project.rampway.common.dto;

import org.springframework.data.domain.Page;

import java.util.List;

// 공통 응답·검증 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record AdminPage<T>(
        List<T> content, int page, int size, long totalElements, int totalPages) {
    public static <T> AdminPage<T> from(Page<T> result) {
        return new AdminPage<>(
                result.getContent(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages());
    }
}
