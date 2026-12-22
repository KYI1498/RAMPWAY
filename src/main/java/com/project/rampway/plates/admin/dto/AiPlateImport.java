package com.project.rampway.plates.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

public record AiPlateImport(
        @NotNull @Positive Long voyageStopId,
        @NotBlank @Pattern(regexp = "ENTRY|LOADING|UNLOADING|YARD_ENTRY|YARD_EXIT|REENTRY")
                String recognitionType,
        @NotBlank @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
                String sessionId) {}
