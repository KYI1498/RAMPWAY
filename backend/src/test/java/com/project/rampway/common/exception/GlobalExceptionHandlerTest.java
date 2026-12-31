package com.project.rampway.common.exception;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

// 공통 상태 코드와 프론트에 공개되는 JSON 본문의 계약을 검증한다.
class GlobalExceptionHandlerTest {
    @Test
    void translatesUploadLimitWithoutExposingInternalDetails() {
        var bundle = new ResourceBundleMessageSource();
        bundle.setBasename("i18n/messages");
        bundle.setDefaultEncoding("UTF-8");
        var handler = new GlobalExceptionHandler(new LocalizedErrors(bundle));
        var request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", "en");
        request.addPreferredLocale(java.util.Locale.ENGLISH);

        var response = handler.uploadLimit(request);

        assertEquals(413, response.getStatusCode().value());
        assertEquals("FILE_SIZE_EXCEEDED", response.getBody().code());
        assertEquals("The file exceeds the maximum allowed size.", response.getBody().message());
        assertFalse(response.getBody().success());
        assertNull(response.getBody().data());
    }

    @Test
    void keepsAllowHeaderForUnsupportedMethod() {
        var bundle = new ResourceBundleMessageSource();
        bundle.setBasename("i18n/messages");
        var handler = new GlobalExceptionHandler(new LocalizedErrors(bundle));
        var response = handler.unexpected(new HttpRequestMethodNotSupportedException("PUT", java.util.List.of("GET")),
                new MockHttpServletRequest());

        assertEquals(405, response.getStatusCode().value());
        assertEquals("HTTP_405", response.getBody().code());
        assertTrue(response.getHeaders().containsHeader(HttpHeaders.ALLOW));
    }

    @Test
    void doesNotWriteAnotherResponseAfterConfirmedClientDisconnect() {
        var bundle = new ResourceBundleMessageSource();
        bundle.setBasename("i18n/messages");
        bundle.setDefaultEncoding("UTF-8");
        var handler = new GlobalExceptionHandler(new LocalizedErrors(bundle));
        var exception = new HttpMessageNotWritableException(
                "Could not write JSON", new IOException("현재 연결은 사용자의 호스트 시스템의 소프트웨어의 의해 중단되었습니다"));

        var response = handler.responseWriteFailure(exception, new MockHttpServletRequest());

        assertNull(response);
    }

    @Test
    void keepsUnexpectedSerializationFailuresVisible() {
        var bundle = new ResourceBundleMessageSource();
        bundle.setBasename("i18n/messages");
        bundle.setDefaultEncoding("UTF-8");
        var handler = new GlobalExceptionHandler(new LocalizedErrors(bundle));
        var exception = new HttpMessageNotWritableException(
                "Could not write JSON", new IllegalStateException("serializer failed"));

        var response = handler.responseWriteFailure(exception, new MockHttpServletRequest());

        assertNotNull(response);
        assertEquals(500, response.getStatusCode().value());
        assertEquals("INTERNAL_SERVER_ERROR", response.getBody().code());
    }

    @Test
    void recognizesWrappedAsyncAndTomcatDisconnects() {
        var async = new org.springframework.web.context.request.async.AsyncRequestNotUsableException("closed");
        var tomcat = new org.apache.catalina.connector.ClientAbortException(new IOException("closed"));

        assertTrue(GlobalExceptionHandler.isClientDisconnect(async));
        assertTrue(GlobalExceptionHandler.isClientDisconnect(new IllegalStateException(tomcat)));
        assertFalse(GlobalExceptionHandler.isClientDisconnect(new IOException("disk failure")));
    }
}
