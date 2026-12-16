package com.project.rampway.common.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

// 공지·FAQ·자료실이 공유하는 10건 페이징 및 검색 조건이다.
public record PublicationSearch(@Min(0) Integer page, @Min(ListPaging.SIZE) @Max(ListPaging.SIZE) Integer size,
                                String category, @Size(max = 200) String keyword, SearchField searchField) {
    // FAQ에서는 제목과 본문이 각각 질문과 답변에 해당한다.
    public enum SearchField { TITLE_CONTENT, TITLE, CONTENT }
}
