package com.project.rampway.plates.admin.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import tools.jackson.databind.JsonNode;

// 번호판 인식 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record RecognitionInput(
        @NotBlank @Size(max = 100) String sessionId,
        @NotNull @Positive Long voyageStopId,
        @NotBlank @Pattern(regexp = "ENTRY|LOADING|UNLOADING|YARD_ENTRY|YARD_EXIT|REENTRY")
                String recognitionType,
        @Size(max = 30) String plateNumber,
        @DecimalMin("0") @DecimalMax("1") Float detectionConfidence,
        @DecimalMin("0") @DecimalMax("1") Float ocrConfidence,
        @NotBlank @Pattern(regexp = "SUCCESS|NO_PLATE|RECAPTURE_REQUIRED|MANUAL_REVIEW|ERROR")
                String status,
        @Min(0) int retryCount,
        @Size(max = 2000) String imagePath,
        JsonNode qualityDetails,
        JsonNode retryDetails) {}
