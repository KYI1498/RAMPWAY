package com.project.rampway.vessels.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import java.time.Instant;
import java.math.BigDecimal;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// vessels 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "vessels")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class Vessel {
    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // vessel_code 컬럼에 매핑한다.
    @Column(name = "vessel_code", nullable = false, unique = true, length = 30)
    private String vesselCode;

    // name 컬럼에 매핑한다.
    @Column(name = "name", nullable = false, length = 100)
    private String name;

    // registration_number 컬럼에 매핑한다.
    @Column(name = "registration_number", unique = true, length = 50)
    private String registrationNumber;

    // vessel_type 컬럼에 매핑한다.
    @Column(name = "vessel_type", nullable = false, length = 30)
    private String vesselType;

    // operator_name 컬럼에 매핑한다.
    @Column(name = "operator_name", length = 100)
    private String operatorName;

    // length_mm 컬럼에 매핑한다.
    @Column(name = "length_mm", nullable = false)
    private Integer lengthMm;

    // width_mm 컬럼에 매핑한다.
    @Column(name = "width_mm", nullable = false)
    private Integer widthMm;

    // gross_tonnage 컬럼에 매핑한다.
    @Column(name = "gross_tonnage", precision = 12, scale = 3)
    private BigDecimal grossTonnage;

    // max_passengers 컬럼에 매핑한다.
    @Column(name = "max_passengers", nullable = false)
    private Integer maxPassengers;

    // max_vehicles 컬럼에 매핑한다.
    @Column(name = "max_vehicles", nullable = false)
    private Integer maxVehicles;

    // 선박에 실을 수 있는 차량 한 대의 최대 중량이다.
    @Column(name = "max_vehicle_weight_kg", nullable = false, precision = 12, scale = 3)
    private BigDecimal maxVehicleWeightKg;

    // max_total_load_kg 컬럼에 매핑한다.
    @Column(name = "max_total_load_kg", nullable = false, precision = 12, scale = 3)
    private BigDecimal maxTotalLoadKg;

    // description 컬럼에 매핑한다.
    @Column(name = "description", columnDefinition = "text")
    private String description;

    // image_url 컬럼에 매핑한다.
    @Column(name = "image_url", columnDefinition = "text")
    private String imageUrl;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // online_weight_ratio 컬럼에 매핑한다.
    @Column(name = "online_weight_ratio", precision = 5, scale = 4)
    private BigDecimal onlineWeightRatio;

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static Vessel createForAdmin() {
        var entity = new Vessel();
        entity.status = "ACTIVE";
        entity.onlineWeightRatio = new BigDecimal("0");
        return entity;
    }
}
