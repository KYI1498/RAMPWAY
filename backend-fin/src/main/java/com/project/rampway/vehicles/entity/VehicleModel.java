package com.project.rampway.vehicles.entity;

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

// vehicle_models 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "vehicle_models")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class VehicleModel {
    // 승인된 운임표 분류가 연결된 모델에만 값을 저장한다.
    @Column(name = "fare_class_code", length = 30)
    private String fareClassCode;
    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // 차량 외형을 선택하는 화면 전용 키다. 배치 제원과 분리한다.
    @Column(name = "visual_model_key", length = 64)
    private String visualModelKey;

    // manufacturer 컬럼에 매핑한다.
    @Column(name = "manufacturer", nullable = false, length = 50)
    private String manufacturer;

    // model_name 컬럼에 매핑한다.
    @Column(name = "model_name", nullable = false, length = 100)
    private String modelName;

    // model_year 컬럼에 매핑한다.
    @Column(name = "model_year")
    private Integer modelYear;

    // trim_name 컬럼에 매핑한다.
    @Column(name = "trim_name", length = 100)
    private String trimName;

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

    // max_weight_kg 컬럼에 매핑한다.
    @Column(name = "max_weight_kg", precision = 12, scale = 3)
    private BigDecimal maxWeightKg;

    // seat_count 컬럼에 매핑한다.
    @Column(name = "seat_count")
    private Integer seatCount;

    // source 컬럼에 매핑한다.
    @Column(name = "source", length = 255)
    private String source;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // 관리자 기능에서도 사용하는 공용 컬럼이다.
    @Column(name = "default_weight_kg", precision = 10, scale = 2)
    private BigDecimal defaultWeightKg;

    public void setDefaultWeightKg(BigDecimal defaultWeightKg) {
        this.defaultWeightKg = defaultWeightKg;
    }

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static VehicleModel createForAdmin() {
        var entity = new VehicleModel();
        return entity;
    }
}
