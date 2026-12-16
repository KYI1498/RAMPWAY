package com.project.rampway.admin.plates.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

// 번호판 인식 원본·신뢰도·재시도·보정 이력과 예약 차량 매칭 정보를 저장한다.
@Entity
@Table(name = "plate_logs")
@DynamicInsert
@DynamicUpdate
public class PlateLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "reservation_vehicle_id")
    private Long reservationVehicleId;

    @Column(name = "port_id")
    private Long portId;

    @Column(name = "recognition_type", length = 20)
    private String recognitionType;

    @Column(name = "original_plate_number", length = 30)
    private String originalPlateNumber;

    @Column(name = "plate_number", length = 30)
    private String plateNumber;

    @Column(name = "detection_confidence")
    private Float detectionConfidence;

    @Column(name = "ocr_confidence")
    private Float ocrConfidence;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "quality_details", columnDefinition = "jsonb")
    private JsonNode qualityDetails;

    @Column(name = "retry_count")
    private Integer retryCount = 0;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "error_types", columnDefinition = "jsonb")
    private JsonNode errorTypes;

    @Column(name = "status", length = 30)
    private String status;

    @Column(name = "image_path")
    private String imagePath;

    @Column(name = "corrected_plate_number", length = 30)
    private String correctedPlateNumber;

    @Column(name = "recognized_at")
    private Instant recognizedAt;

    @Column(name = "corrected_by")
    private Long correctedBy;

    @Column(name = "corrected_at")
    private Instant correctedAt;

    @Column(name = "processing_time_ms")
    private Integer processingTimeMs;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "retry_details", columnDefinition = "jsonb")
    private JsonNode retryDetails;

    @Column(name = "recognition_session_id", length = 100)
    private String recognitionSessionId;

    @Column(name = "voyage_stop_id")
    private Long voyageStopId;

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "matched_at")
    private Instant matchedAt;

    @Column(name = "matched_by")
    private Long matchedBy;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "correction_history", columnDefinition = "jsonb")
    private JsonNode correctionHistory =
            new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode();

    public PlateLog() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getReservationVehicleId() {
        return reservationVehicleId;
    }

    public void setReservationVehicleId(Long reservationVehicleId) {
        this.reservationVehicleId = reservationVehicleId;
    }

    public Long getPortId() {
        return portId;
    }

    public void setPortId(Long portId) {
        this.portId = portId;
    }

    public String getRecognitionType() {
        return recognitionType;
    }

    public void setRecognitionType(String recognitionType) {
        this.recognitionType = recognitionType;
    }

    public String getOriginalPlateNumber() {
        return originalPlateNumber;
    }

    public void setOriginalPlateNumber(String originalPlateNumber) {
        this.originalPlateNumber = originalPlateNumber;
    }

    public String getPlateNumber() {
        return plateNumber;
    }

    public void setPlateNumber(String plateNumber) {
        this.plateNumber = plateNumber;
    }

    public Float getDetectionConfidence() {
        return detectionConfidence;
    }

    public void setDetectionConfidence(Float detectionConfidence) {
        this.detectionConfidence = detectionConfidence;
    }

    public Float getOcrConfidence() {
        return ocrConfidence;
    }

    public void setOcrConfidence(Float ocrConfidence) {
        this.ocrConfidence = ocrConfidence;
    }

    public JsonNode getQualityDetails() {
        return qualityDetails;
    }

    public void setQualityDetails(JsonNode qualityDetails) {
        this.qualityDetails = qualityDetails;
    }

    public Integer getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(Integer retryCount) {
        this.retryCount = retryCount;
    }

    public JsonNode getErrorTypes() {
        return errorTypes;
    }

    public void setErrorTypes(JsonNode errorTypes) {
        this.errorTypes = errorTypes;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getImagePath() {
        return imagePath;
    }

    public void setImagePath(String imagePath) {
        this.imagePath = imagePath;
    }

    public String getCorrectedPlateNumber() {
        return correctedPlateNumber;
    }

    public void setCorrectedPlateNumber(String correctedPlateNumber) {
        this.correctedPlateNumber = correctedPlateNumber;
    }

    public Instant getRecognizedAt() {
        return recognizedAt;
    }

    public void setRecognizedAt(Instant recognizedAt) {
        this.recognizedAt = recognizedAt;
    }

    public Long getCorrectedBy() {
        return correctedBy;
    }

    public void setCorrectedBy(Long correctedBy) {
        this.correctedBy = correctedBy;
    }

    public Instant getCorrectedAt() {
        return correctedAt;
    }

    public void setCorrectedAt(Instant correctedAt) {
        this.correctedAt = correctedAt;
    }

    public Integer getProcessingTimeMs() {
        return processingTimeMs;
    }

    public void setProcessingTimeMs(Integer processingTimeMs) {
        this.processingTimeMs = processingTimeMs;
    }

    public JsonNode getRetryDetails() {
        return retryDetails;
    }

    public void setRetryDetails(JsonNode retryDetails) {
        this.retryDetails = retryDetails;
    }

    public String getRecognitionSessionId() {
        return recognitionSessionId;
    }

    public void setRecognitionSessionId(String recognitionSessionId) {
        this.recognitionSessionId = recognitionSessionId;
    }

    public Long getVoyageStopId() {
        return voyageStopId;
    }

    public void setVoyageStopId(Long voyageStopId) {
        this.voyageStopId = voyageStopId;
    }

    public Long getVoyageId() {
        return voyageId;
    }

    public void setVoyageId(Long voyageId) {
        this.voyageId = voyageId;
    }

    public Instant getMatchedAt() {
        return matchedAt;
    }

    public void setMatchedAt(Instant matchedAt) {
        this.matchedAt = matchedAt;
    }

    public Long getMatchedBy() {
        return matchedBy;
    }

    public void setMatchedBy(Long matchedBy) {
        this.matchedBy = matchedBy;
    }

    public JsonNode getCorrectionHistory() {
        return correctionHistory;
    }

    public void setCorrectionHistory(JsonNode correctionHistory) {
        this.correctionHistory = correctionHistory;
    }

    @PrePersist
    private void onCreate() {
        if (recognizedAt == null) recognizedAt = Instant.now().truncatedTo(MICROS);
    }
}
