package com.project.rampway.faqs.admin.dto;

import jakarta.validation.constraints.Size;

// FAQ 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public final class FaqDto {
    private FaqDto() {}

    public record Write(
            @Size(min = 1, max = 200) String question,
            @Size(min = 1, max = 50000) String answer,
            @Size(min = 1, max = 30) String category,
            Status status) {}

    public enum Status {
        PUBLISHED,
        HIDDEN
    }
}
