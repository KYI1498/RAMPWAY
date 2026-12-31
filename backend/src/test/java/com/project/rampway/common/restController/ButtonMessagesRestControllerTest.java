package com.project.rampway.common.restController;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.GlobalExceptionHandler;
import com.project.rampway.common.exception.LocalizedErrors;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

// 고객 화면에 필요한 모든 버튼이 네 언어에서 제공되는지 확인한다.
class ButtonMessagesRestControllerTest {
    @Test
    void returnsTheSameButtonKeysForEveryLanguage() {
        var controller = new ButtonMessagesRestController(messageSource());

        var korean = controller.getMessages("ko");
        assertEquals(53, korean.buttons().size());
        assertTrue(korean.buttons().keySet().containsAll(List.of("firstPage", "lastPage", "nextPage", "previousPage")));
        for (String language : List.of("en", "ja", "zh")) {
            var catalog = controller.getMessages(language);
            assertEquals(language, catalog.locale());
            assertEquals(korean.buttons().keySet(), catalog.buttons().keySet());
            assertTrue(catalog.buttons().values().stream().noneMatch(String::isBlank));
            assertNotEquals(korean.buttons().get("login"), catalog.buttons().get("login"));
        }
        for (String invalid : new String[] {null, "", "unsupported", "JA"}) {
            var error = assertThrows(ApiException.class, () -> controller.getMessages(invalid));
            assertEquals(400, error.getStatus().value());
            assertEquals("INVALID_LOCALE", error.getCode());
        }
    }

    @Test
    void returnsCatalogAndLocalizedHttpError() throws Exception {
        // 주소의 쿼리는 카탈로그 언어를, 헤더는 오류 응답 언어를 선택한다.
        var source = messageSource();
        var mvc = MockMvcBuilders.standaloneSetup(new ButtonMessagesRestController(source))
                .setControllerAdvice(new GlobalExceptionHandler(new LocalizedErrors(source)))
                .build();

        mvc.perform(get("/api/public/messages").param("locale", "ja").header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.locale").value("ja"))
                .andExpect(jsonPath("$.buttons.firstPage").value("最初のページ"));
        mvc.perform(get("/api/public/messages").header("Accept-Language", "ja"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_LOCALE"))
                .andExpect(jsonPath("$.message").value("対応している言語を選択してください。"));
    }

    // 운영과 같은 경로에서 UTF-8 번역 파일을 읽는다.
    private ResourceBundleMessageSource messageSource() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        return source;
    }
}
