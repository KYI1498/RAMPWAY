package com.project.rampway.faqs.dto;

// faqs 도메인의 공개 응답 계약이다.
public final class FaqDtos {
    private FaqDtos() {}

    // FAQ 목록은 질문과 정렬 정보를 제공한다.
    public record FaqItem(Long id, String category, String question, int displayOrder) {}

    // FAQ 상세에서 답변 본문을 반환한다.
    public record FaqDetail(Long id, String category, String question, String answer, int displayOrder) {}
}
