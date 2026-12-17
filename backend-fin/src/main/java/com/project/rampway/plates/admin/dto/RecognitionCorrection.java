package com.project.rampway.plates.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 번호판 인식 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record RecognitionCorrection(
        @NotBlank @Size(max = 20) String plateNumber, @NotBlank @Size(max = 500) String reason) {}
