package com.project.rampway.plates.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.voyages.entity.VoyageStop;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.ports.entity.Port;
import com.project.rampway.members.entity.Member;
import java.time.Instant;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// plate_logs 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "plate_logs")
@DynamicInsert
@Getter
@Setter
public class PlateLog {
    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voyage_stop_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private VoyageStop voyageStopIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_vehicle_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private ReservationVehicle reservationVehicleIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // reservation_vehicle_id 컬럼에 매핑한다.
    @Column(name = "reservation_vehicle_id")
    private Long reservationVehicleId;

    // port_id 컬럼에 매핑한다.
    @Column(name = "port_id", nullable = false)
    private Long portId;

    // port_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "port_id", insertable = false, updatable = false)
    private Port portIdReference;

    // recognition_type 컬럼에 매핑한다.
    @Column(name = "recognition_type", nullable = false, length = 20)
    private String recognitionType;

    // original_plate_number 컬럼에 매핑한다.
    @Column(name = "original_plate_number", length = 30)
    private String originalPlateNumber;

    // plate_number 컬럼에 매핑한다.
    @Column(name = "plate_number", length = 30)
    private String plateNumber;

    // quality_details 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "quality_details", columnDefinition = "jsonb")
    private JsonNode qualityDetails;

    // retry_count 컬럼에 매핑한다.
    @Column(name = "retry_count")
    private Integer retryCount;

    // error_types 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "error_types", columnDefinition = "jsonb")
    private JsonNode errorTypes;

    // status 컬럼에 매핑한다.
    @Column(name = "status", nullable = false, length = 30)
    private String status;

    // image_path 컬럼에 매핑한다.
    @Column(name = "image_path", columnDefinition = "text")
    private String imagePath;

    @Column(name = "camera_id", length = 50)
    private String cameraId;

    @Column(name = "camera_code", length = 50)
    private String cameraCode;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(name = "plate_crop", columnDefinition = "bytea")
    private byte[] plateCrop;

    @Column(name = "plate_crop_content_type", length = 40)
    private String plateCropContentType;

    // corrected_plate_number 컬럼에 매핑한다.
    @Column(name = "corrected_plate_number", length = 30)
    private String correctedPlateNumber;

    // recognized_at 컬럼에 매핑한다.
    @Column(name = "recognized_at")
    private Instant recognizedAt;

    // corrected_by 컬럼에 매핑한다.
    @Column(name = "corrected_by")
    private Long correctedBy;

    // corrected_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "corrected_by", insertable = false, updatable = false)
    private Member correctedByReference;

    // corrected_at 컬럼에 매핑한다.
    @Column(name = "corrected_at")
    private Instant correctedAt;

    // processing_time_ms 컬럼에 매핑한다.
    @Column(name = "processing_time_ms")
    private Integer processingTimeMs;

    // retry_details 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "retry_details", columnDefinition = "jsonb")
    private JsonNode retryDetails;

    // recognition_session_id 컬럼에 매핑한다.
    @Column(name = "recognition_session_id", nullable = false, unique = true, length = 100)
    private String recognitionSessionId;

    // voyage_stop_id 컬럼에 매핑한다.
    @Column(name = "voyage_stop_id", nullable = false)
    private Long voyageStopId;

    // voyage_id 컬럼에 매핑한다.
    @Column(name = "voyage_id", nullable = false)
    private Long voyageId;

    // matched_at 컬럼에 매핑한다.
    @Column(name = "matched_at")
    private Instant matchedAt;

    // matched_by 컬럼에 매핑한다.
    @Column(name = "matched_by")
    private Long matchedBy;

    // matched_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "matched_by", insertable = false, updatable = false)
    private Member matchedByReference;

    // correction_history 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "correction_history", columnDefinition = "jsonb")
    private JsonNode correctionHistory;

    // 관리자 기능에서도 사용하는 공용 컬럼이다.
    @Column(name = "detection_confidence")
    private Float detectionConfidence;

    // 관리자 기능에서도 사용하는 공용 컬럼이다.
    @Column(name = "ocr_confidence")
    private Float ocrConfidence;

    public void setDetectionConfidence(Float detectionConfidence) {
        this.detectionConfidence = detectionConfidence;
    }

    public void setOcrConfidence(Float ocrConfidence) {
        this.ocrConfidence = ocrConfidence;
    }

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static PlateLog createForAdmin() {
        var entity = new PlateLog();
        entity.retryCount = 0;
        entity.correctionHistory = new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode();
        return entity;
    }

    @PrePersist
    private void onCreate() {
        if (recognizedAt == null) recognizedAt = Instant.now().truncatedTo(MICROS);
    }
}
