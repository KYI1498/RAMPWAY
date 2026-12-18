package com.project.rampway.operation.domain;

/** 선적과 하선에 필요한 차량의 이전 상태와 완료 상태를 정의합니다. */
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
