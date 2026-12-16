package com.project.rampway.common.dto;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import org.springframework.data.domain.PageRequest;

// 화면 목록의 공통 페이지 크기는 10건이다.
public final class ListPaging {
    public static final int SIZE = 10;

    private ListPaging() {}

    // 페이지는 0부터 시작하고 생략하면 첫 페이지를 조회한다.
    public static PageRequest request(Integer page) {
        if (page != null && page < 0) {
            throw new ApiException(ErrorCode.INVALID_PAGE);
        }
        return PageRequest.of(page == null ? 0 : page, SIZE);
    }
}
