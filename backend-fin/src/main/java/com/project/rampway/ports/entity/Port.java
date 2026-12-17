package com.project.rampway.ports.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import java.time.Instant;
import java.math.BigDecimal;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// ports 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "ports")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class Port {
    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // port_code 컬럼에 매핑한다.
    @Column(name = "port_code", nullable = false, unique = true, length = 30)
    private String portCode;

    // name 컬럼에 매핑한다.
    @Column(name = "name", nullable = false, length = 100)
    private String name;

    // address 컬럼에 매핑한다.
    @Column(name = "address", length = 255)
    private String address;

    // latitude 컬럼에 매핑한다.
    @Column(name = "latitude", precision = 9, scale = 6)
    private BigDecimal latitude;

    // longitude 컬럼에 매핑한다.
    @Column(name = "longitude", precision = 9, scale = 6)
    private BigDecimal longitude;

    // phone_number 컬럼에 매핑한다.
    @Column(name = "phone_number", length = 20)
    private String phoneNumber;

    // description 컬럼에 매핑한다.
    @Column(name = "description", columnDefinition = "text")
    private String description;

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

    // equipment_config 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "equipment_config", columnDefinition = "jsonb")
    private JsonNode equipmentConfig;

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static Port createForAdmin() {
        var entity = new Port();
        entity.status = "ACTIVE";
        entity.equipmentConfig = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
        return entity;
    }
}
