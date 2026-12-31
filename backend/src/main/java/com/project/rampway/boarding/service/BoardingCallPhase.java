package com.project.rampway.boarding.service;

// 호출 진행 상태다. 차량의 실제 적재 상태(LOADED/UNLOADED)와 구분해 관리한다.
public enum BoardingCallPhase {
    CALLED, REMINDER_1, REMINDER_2, REMINDER_3, ENTERED, BOARDED, NO_SHOW_ALERTED, SKIPPED;

    // 최초 호출과 두 번의 재안내 뒤 현장 확인 대기로 전환한다.
    public BoardingCallPhase onTimeout() {
        return switch (this) {
            case CALLED -> REMINDER_1;
            case REMINDER_1 -> REMINDER_2;
            case REMINDER_2 -> NO_SHOW_ALERTED;
            case REMINDER_3 -> NO_SHOW_ALERTED;
            default -> this;
        };
    }

    // 번호판 일치는 진입 확인이다. 선적 완료는 별도의 주차 완료 요청으로 처리한다.
    BoardingCallPhase onRecognition() {
        return switch (this) {
            case CALLED, REMINDER_1, REMINDER_2, REMINDER_3, NO_SHOW_ALERTED -> ENTERED;
            default -> this;
        };
    }
}
