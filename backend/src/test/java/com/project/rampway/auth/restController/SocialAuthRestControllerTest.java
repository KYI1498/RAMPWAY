package com.project.rampway.auth.restController;

import com.project.rampway.auth.dto.SocialRedirectDtos;
import com.project.rampway.auth.dto.SocialRedirectDtos.Provider;
import com.project.rampway.auth.service.SocialAccounts;
import com.project.rampway.auth.service.SocialProviderClient;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// OAuth 콜백에서 브라우저의 state를 확인하고 재사용을 막는지 검증한다.
class SocialAuthRestControllerTest {
    @Test
    void allowsValidStateOnceAndRejectsMismatchedState() {
        var providers = mock(SocialProviderClient.class);
        var accounts = mock(SocialAccounts.class);
        var controller = new SocialAuthRestController(providers, accounts, "https://example.test/auth/social/complete");
        var request = new MockHttpServletRequest();
        var state = ArgumentCaptor.forClass(String.class);
        when(providers.authorize(eq(Provider.NAVER), state.capture(), anyString()))
                .thenReturn(URI.create("https://nid.naver.com/oauth2.0/authorize"));
        var identity = new SocialProviderClient.Identity(Provider.NAVER, "sub", "name@example.test", "회원", false);
        when(accounts.next(identity)).thenReturn(SocialRedirectDtos.NextStep.SIGNUP);
        controller.authorize("naver", request);
        when(providers.exchange(eq(Provider.NAVER), eq("code"), eq(state.getValue()), anyString())).thenReturn(identity);

        assertEquals("errorCode=SOCIAL_SESSION_INVALID",
                controller.callback("naver", "code", "wrong", null, request).getHeaders().getLocation().getQuery());
        assertEquals("nextStep=SIGNUP",
                controller.callback("naver", "code", state.getValue(), null, request).getHeaders().getLocation().getQuery());
        assertEquals("errorCode=SOCIAL_SESSION_INVALID",
                controller.callback("naver", "code", state.getValue(), null, request).getHeaders().getLocation().getQuery());
        verify(providers).exchange(eq(Provider.NAVER), eq("code"), eq(state.getValue()), anyString());
    }
}
