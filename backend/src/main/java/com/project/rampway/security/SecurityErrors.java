package com.project.rampway.security;

import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.common.exception.LocalizedErrors;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

// 컨트롤러에 도달하기 전의 보안 오류를 공통 JSON으로 반환한다.
@Component
public class SecurityErrors implements AuthenticationEntryPoint, AccessDeniedHandler {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SecurityErrors.class);
    // MVC에서 사용하는 JSON 매퍼와 설정을 공유한다.
    private final ObjectMapper json;
    private final LocalizedErrors errors;

    public SecurityErrors(ObjectMapper json, LocalizedErrors errors) {
        this.json = json;
        this.errors = errors;
    }

    // 인증하지 않았거나 토큰이 만료·폐기된 요청을 처리한다.
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
            throws IOException {
        unauthorized(request, response);
    }

    // 인증은 됐지만 현재 권한이 맞지 않는 요청을 처리한다.
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception)
            throws IOException {
        // 토큰·요청 본문을 기록하지 않고 보안 필터의 거부임을 구분한다.
        log.warn("보안 필터 접근 거부: method={}, path={}, reason={}",
                request.getMethod(), request.getServletPath(), exception.getClass().getSimpleName());
        write(request, response, ErrorCode.FORBIDDEN);
    }

    // 잘못된 토큰에는 Bearer 인증 헤더를 추가한다.
    void unauthorized(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader("WWW-Authenticate", "Bearer");
        write(request, response, ErrorCode.UNAUTHORIZED);
    }

    // 내부 예외나 토큰 문자열을 응답에 포함하지 않는다.
    private void write(HttpServletRequest request, HttpServletResponse response, ErrorCode error)
            throws IOException {
        response.setStatus(error.status().value());
        response.setContentType("application/json;charset=UTF-8");
        json.writeValue(response.getOutputStream(), errors.response(request, error));
    }
}
