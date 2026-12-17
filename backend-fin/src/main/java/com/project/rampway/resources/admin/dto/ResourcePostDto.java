package com.project.rampway.resources.admin.dto;

import jakarta.validation.constraints.Size;

// 자료실 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public final class ResourcePostDto {
    private ResourcePostDto() {}

    public record Write(
            @Size(min = 1, max = 200) String title,
            @Size(min = 1, max = 50000) String content,
            @Size(min = 1, max = 30) String category,
            Status status) {}

    public enum Status {
        DRAFT,
        PUBLISHED,
        HIDDEN
    }
}
