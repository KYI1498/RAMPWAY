package com.project.rampway.vehicles.entity;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.members.entity.Member;
import java.time.Instant;
import java.math.BigDecimal;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// vehicles 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "vehicles")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class Vehicle {
    // JPA가 저장된 회원 차량을 불러올 때 사용한다.
    protected Vehicle() {}

    // 등록 시 모델의 규격을 회원 차량에 복사한다.
    public Vehicle(Long memberId, String plateNumber, VehicleModel model, boolean primary) {
        this.memberId = memberId;
        this.plateNumber = plateNumber;
        changeModel(model);
        this.isPrimary = primary;
    }

    // 정규화와 중복 확인을 마친 번호판을 반영한다.
    public void changePlateNumber(String plateNumber) {
        this.plateNumber = plateNumber;
    }

    // 모델 식별자와 차량 규격을 함께 변경한다.
    public void changeModel(VehicleModel model) {
        this.vehicleModelId = model.getId();
        this.vehicleModelIdReference = model;
        this.vehicleType = model.getVehicleType();
        this.lengthMm = model.getLengthMm();
        this.widthMm = model.getWidthMm();
        this.heightMm = model.getHeightMm();
        this.curbWeightKg = model.getCurbWeightKg();
    }

    // 마이페이지 대표 차량 여부를 변경한다.
    public void changePrimary(boolean primary) {
        this.isPrimary = primary;
    }

    // 예약 이력의 참조를 보존할 수 있도록 삭제 시각을 기록한다.
    public void delete(Instant now) {
        this.deletedAt = now;
    }

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // 현장 운영에서 기관 차량의 자격과 예상 화물 포함 중량을 읽는다.
    @Column(name = "whitelist_enabled", nullable = false)
    private boolean whitelistEnabled;
    @Column(name = "whitelist_type", length = 30)
    private String whitelistType;
    @Column(name = "whitelist_organization", length = 100)
    private String whitelistOrganization;
    @Column(name = "whitelist_valid_until")
    private java.time.LocalDate whitelistValidUntil;
    @Column(name = "expected_loaded_weight_kg", precision = 12, scale = 3)
    private java.math.BigDecimal expectedLoadedWeightKg;

    // member_id 컬럼에 매핑한다.
    @Column(name = "member_id")
    private Long memberId;

    // member_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", insertable = false, updatable = false)
    private Member memberIdReference;

    // vehicle_model_id 컬럼에 매핑한다.
    @Column(name = "vehicle_model_id")
    private Long vehicleModelId;

    // vehicle_model_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_model_id", insertable = false, updatable = false)
    private VehicleModel vehicleModelIdReference;

    // plate_number 컬럼에 매핑한다.
    @Column(name = "plate_number", nullable = false, length = 20)
    private String plateNumber;

    // vehicle_type 컬럼에 매핑한다.
    @Column(name = "vehicle_type", nullable = false, length = 30)
    private String vehicleType;

    // length_mm 컬럼에 매핑한다.
    @Column(name = "length_mm", nullable = false)
    private Integer lengthMm;

    // width_mm 컬럼에 매핑한다.
    @Column(name = "width_mm", nullable = false)
    private Integer widthMm;

    // height_mm 컬럼에 매핑한다.
    @Column(name = "height_mm", nullable = false)
    private Integer heightMm;

    // curb_weight_kg 컬럼에 매핑한다.
    @Column(name = "curb_weight_kg", nullable = false, precision = 12, scale = 3)
    private BigDecimal curbWeightKg;

    // is_primary 컬럼에 매핑한다.
    @Column(name = "is_primary")
    private Boolean isPrimary;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // deleted_at 컬럼에 매핑한다.
    @Column(name = "deleted_at")
    private Instant deletedAt;
}
