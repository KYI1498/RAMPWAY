package com.project.rampway.plates.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.rampway.members.entity.Member;
import com.project.rampway.ports.entity.Port;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.voyages.entity.VoyageStop;
import jakarta.persistence.Column;
import jakarta.persistence.ConstraintMode;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// plate_logs 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "plate_logs")
@DynamicInsert
@DynamicUpdate
@Getter
@Setter
public class PlateLog {

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "voyage_stop_id",
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT)
    )
    private VoyageStop voyageStopIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "reservation_vehicle_id",
            insertable = false,
            updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT)
    )
    private ReservationVehicle reservationVehicleIdReference;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reservation_vehicle_id")
    private Long reservationVehicleId;

    @Column(name = "port_id", nullable = false)
    private Long portId;

    // port_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "port_id", insertable = false, updatable = false)
    private Port portIdReference;

    @Column(nullable = false, length = 20)
    private String recognitionType;

    @Column(length = 30)
    private String originalPlateNumber;

    @Column(length = 30)
    private String plateNumber;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode qualityDetails;

    private Integer retryCount;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode errorTypes;

    @Column(nullable = false, length = 30)
    private String status;

    @Column(columnDefinition = "text")
    private String imagePath;

    @Column(length = 50)
    private String cameraId;

    @JsonIgnore
    @Column(columnDefinition = "bytea")
    private byte[] plateCrop;

    @Column(length = 40)
    private String plateCropContentType;

    @Column(length = 30)
    private String correctedPlateNumber;

    private Instant recognizedAt;

    @Column(name = "corrected_by")
    private Long correctedBy;

    // corrected_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "corrected_by", insertable = false, updatable = false)
    private Member correctedByReference;

    private Instant correctedAt;

    private Integer processingTimeMs;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode retryDetails;

    @Column(nullable = false, unique = true, length = 100)
    private String recognitionSessionId;

    @Column(name = "voyage_stop_id", nullable = false)
    private Long voyageStopId;

    @Column(nullable = false)
    private Long voyageId;

    private Instant matchedAt;

    @Column(name = "matched_by")
    private Long matchedBy;

    // matched_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "matched_by", insertable = false, updatable = false)
    private Member matchedByReference;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private JsonNode correctionHistory;

    // 관리자 기능에서도 사용하는 공용 컬럼이다.
    private Float detectionConfidence;

    // 관리자 기능에서도 사용하는 공용 컬럼이다.
    private Float ocrConfidence;

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static PlateLog createForAdmin() {
        var entity = new PlateLog();
        entity.retryCount = 0;
        entity.correctionHistory = new ObjectMapper().createArrayNode();
        return entity;
    }

    @PrePersist
    private void onCreate() {
        if (recognizedAt == null) {
            recognizedAt = Instant.now().truncatedTo(MICROS);
        }
    }
}
