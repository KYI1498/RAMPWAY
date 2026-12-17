package com.project.rampway.common.contact;

// 현장 예약 연락처를 국제 전화번호 형식으로 정규화하고 잘못된 번호를 걸러낸다.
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
