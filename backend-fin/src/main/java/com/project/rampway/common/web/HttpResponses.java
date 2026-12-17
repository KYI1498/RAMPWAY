package com.project.rampway.common.web;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;

// 조회 결과가 브라우저에 캐시되지 않도록 no-store 응답을 만든다.
public final class HttpResponses {
    private HttpResponses() {}

    public static <T> ResponseEntity<T> noStore(T result) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
