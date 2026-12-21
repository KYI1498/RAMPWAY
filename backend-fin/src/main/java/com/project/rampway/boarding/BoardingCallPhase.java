package com.project.rampway.boarding;

enum BoardingCallPhase {
    CALLED, REMINDER_1, REMINDER_2, REMINDER_3, BOARDED, NO_SHOW_ALERTED, SKIPPED;

    BoardingCallPhase onTimeout() {
        return switch (this) {
            case CALLED -> REMINDER_1;
            case REMINDER_1 -> REMINDER_2;
            case REMINDER_2 -> REMINDER_3;
            case REMINDER_3 -> NO_SHOW_ALERTED;
            default -> this;
        };
    }

    BoardingCallPhase onRecognition() {
        return switch (this) {
            case CALLED, REMINDER_1, REMINDER_2, REMINDER_3 -> BOARDED;
            default -> this;
        };
    }
}
