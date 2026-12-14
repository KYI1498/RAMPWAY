package com.project.rampway.common.contact;

/** 예약 연락처를 저장과 발송에 사용할 형태로 정리합니다. */
public final class PhoneNumbers {
    private PhoneNumbers() {}

    public static String normalize(String input) {
        if (input == null || input.length() > 32) {
            return null;
        }
        String phone = input.strip().replace(" ", "").replace("-", "");
        if (phone.matches("010[0-9]{8}")) {
            phone = "+82" + phone.substring(1);
        }
        return phone.matches("\\+[1-9][0-9]{1,14}") ? phone : null;
    }
}
