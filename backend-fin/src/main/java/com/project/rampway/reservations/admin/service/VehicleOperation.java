package com.project.rampway.reservations.admin.service;

// 현장 예약·차량 운영 처리에서 사용할 상태·작업 구분을 정의한다.
public enum VehicleOperation {
    LOAD("CHECKED_IN", "LOADED"),
    UNLOAD("LOADED", "UNLOADED");

    public final String previousStatus;
    public final String completedStatus;

    VehicleOperation(String previousStatus, String completedStatus) {
        this.previousStatus = previousStatus;
        this.completedStatus = completedStatus;
    }
}
