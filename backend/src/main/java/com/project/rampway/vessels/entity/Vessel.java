package com.project.rampway.vessels.entity;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.Setter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.math.BigDecimal;

// vessels 테이블의 영속 상태를 매핑한다.
@Entity
@DynamicUpdate
@Table(name = "vessels")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class Vessel {

    // 선박 고유 식별자
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 선박 관리 코드
    @Column(nullable = false, unique = true, length = 30)
    private String vesselCode;

    // 선박 이름
    @Column(nullable = false, length = 100)
    private String name;

    // 선박 등록번호
    @Column(unique = true, length = 50)
    private String registrationNumber;

    // 선박 유형
    @Column(nullable = false, length = 30)
    private String vesselType;

    // 선박 운영사
    @Column(length = 100)
    private String operatorName;

    // 선박 길이(mm)
    @Column(nullable = false)
    private Integer lengthMm;

    // 선박 폭(mm)
    @Column(nullable = false)
    private Integer widthMm;

    // 선체 깊이(mm)이며 갑판 높이와 독립적으로 관리한다.
    @Setter(lombok.AccessLevel.NONE)
    private Integer depthMm;

    // 깊이가 확인되지 않으면 null로 유지한다.
    public void updateDepthMm(Integer depthMm) {
        if (depthMm != null && depthMm <= 0) throw new IllegalArgumentException("선체 깊이는 양수여야 합니다.");
        this.depthMm = depthMm;
    }

    // 선박 총톤수
    @Column(precision = 12, scale = 3)
    private BigDecimal grossTonnage;

    // 최대 여객 수용 인원
    @Column(nullable = false)
    private Integer maxPassengers;

    // 최대 차량 수용 대수
    @Column(nullable = false)
    private Integer maxVehicles;

    // 차량 한 대의 최대 허용 중량(kg)
    @Column(
            name = "max_vehicle_weight_kg",
            nullable = false,
            precision = 12,
            scale = 3
    )
    private BigDecimal maxVehicleWeightKg;

    // 선박 최대 적재 중량(kg)
    @Column(
            name = "max_total_load_kg",
            nullable = false,
            precision = 12,
            scale = 3
    )
    private BigDecimal maxTotalLoadKg;

    // 선박 설명
    @Column(columnDefinition = "text")
    private String description;

    // 선박 이미지 경로
    @Column(columnDefinition = "text")
    private String imageUrl;

    // 선박 운영 상태
    @Column(length = 20)
    private String status;

    // 생성 일시
    @CreatedDate
    private Instant createdAt;

    // 수정 일시
    @LastModifiedDate
    private Instant updatedAt;

    // 온라인 예약 중량 비율
    @Column(precision = 5, scale = 4)
    private BigDecimal onlineWeightRatio;

    // 선박에 설치된 장비 등록 및 연결 설정
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(
            name = "equipment_config",
            nullable = false,
            columnDefinition = "jsonb"
    )
    private JsonNode equipmentConfig;

    // 관리자 선박 등록 시 초기값을 설정한다.
    public static Vessel createForAdmin() {
        var entity = new Vessel();

        entity.status = "ACTIVE";
        entity.onlineWeightRatio = BigDecimal.ZERO;

        var equipment = new ObjectMapper().createObjectNode();
        equipment.putArray("cameras");

        entity.equipmentConfig = equipment;

        return entity;
    }
}
