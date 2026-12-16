package com.project.rampway.common.controller;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.MessageSource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 고객 화면의 공개 버튼 문구를 언어별로 한 번에 반환한다.
@RestController
public class ButtonMessagesRestController {
    // 화면에서 사용하는 공개 키만 반환한다.
    private static final List<String> KEYS = List.of(
            "addVehicle", "back", "backToList", "backToLogin", "bookVoyage",
            "bookingDetails", "cancel", "cancelBooking", "changePassword", "close",
            "confirmRemove", "darkMode", "download", "edit", "findId",
            "findPassword", "hidePassword", "lightMode", "login", "logout",
            "lookupBooking", "lookupVehicle", "manageVehicles", "markRead", "moreNotices",
            "moreVoyages", "myBookings", "next", "nextSlide", "payment",
            "previousSlide", "readTerms", "remove", "requestCancellation", "resetPassword",
            "save", "search", "searchBookings", "searchVoyages", "sendCode",
            "sendIdEmail", "sendResetEmail", "showPassword", "signup", "startBooking",
            "submitInquiry", "viewDetails", "withdraw", "writeInquiry",
            "firstPage", "lastPage", "nextPage", "previousPage"
    );
    private static final Map<String, Locale> LOCALES = Map.of(
            "ko", Locale.KOREAN, "en", Locale.ENGLISH, "ja", Locale.JAPANESE, "zh", Locale.CHINESE);

    private final MessageSource messages;

    public ButtonMessagesRestController(MessageSource messages) {
        this.messages = messages;
    }

    // 필수 쿼리에서 지원하는 고객 언어만 허용한다.
    @GetMapping("/api/public/messages")
    public Catalog getMessages(@RequestParam(name = "locale", required = false) String locale) {
        Locale selected = locale == null ? null : LOCALES.get(locale);
        if (selected == null) {
            throw new ApiException(ErrorCode.INVALID_LOCALE);
        }
        Map<String, String> buttons = new LinkedHashMap<>();
        for (String key : KEYS) {
            buttons.put(key, messages.getMessage("button." + key, null, selected));
        }
        return new Catalog(selected.getLanguage(), buttons);
    }

    // 응답의 언어와 공개 버튼 키 목록을 함께 반환한다.
    public record Catalog(String locale, Map<String, String> buttons) {}
}
