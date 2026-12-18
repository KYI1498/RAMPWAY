package com.project.rampway.common.validation;

<<<<<<< HEAD
// 이름·번호판 입력의 공백·길이·NUL 문자를 검사한다.
=======
/** 요청 문자열의 공백 여부와 최대 길이를 검사합니다. */
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
public final class RequestText {
    private RequestText() {}

    public static boolean validText(String value, int maxLength) {
<<<<<<< HEAD
        return value != null
                && !value.isBlank()
                && value.length() <= maxLength
                && value.indexOf(0) < 0;
=======
        return value != null && !value.isBlank() && value.length() <= maxLength && value.indexOf(0) < 0;
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
    }
}
