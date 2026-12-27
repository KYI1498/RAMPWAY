package com.project.rampway.reservations.entity;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.vehicles.entity.VehicleModel;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import com.project.rampway.vehicles.entity.Vehicle;
import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.fares.entity.Fare;
import java.time.Instant;
import java.math.BigDecimal;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// reservation_vehicles 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "reservation_vehicles")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class ReservationVehicle {
    // 예약 취소 시 아직 선적하지 않은 예약 차량을 취소 상태로 바꾼다.
    // 예약의 차량 행은 유지하고 출항 전에 검증된 새 차량의 제원과 운임으로 갱신한다.
    public void replaceBeforeCheckIn(Long savedVehicleId, Long newFareId, String plate, Specifications specs,
                                    long amount, String pool, Long whitelistId, Instant now) {
        this.vehicleId = savedVehicleId;
        this.fareId = newFareId;
        this.plateNumber = plate;
        this.vehicleType = specs.vehicleType();
        this.lengthMm = specs.lengthMm();
        this.widthMm = specs.widthMm();
        this.heightMm = specs.heightMm();
        this.weightKg = specs.weightKg();
        this.specSource = specs.specSource();
        this.fareAmount = amount;
        this.allocatedSpacePool = pool;
        this.whitelistVehicleId = whitelistId;
        this.whitelistVerifiedAt = whitelistId == null ? null : now;
    }

    // 운전자가 취소될 때 같은 예약에 남은 여객으로 연결을 바꾼다.
    public void replaceDriver(Passenger replacement) {
        this.driverPassengerId = replacement.getId();
        this.driverPassengerIdReference = replacement;
    }

    public void cancelReservation() {
        if ("RESERVED".equals(status)) {
            status = "CANCELLED";
        }
    }

    // JPA가 저장된 예약 차량을 읽을 때 사용한다.
    protected ReservationVehicle() {}

    // 서버가 확인한 차량 규격을 예약 시점의 스냅샷으로 보관한다.
    public record Specifications(String vehicleType, int lengthMm, int widthMm, int heightMm,
                                 BigDecimal weightKg, String specSource) {
        // 공차중량을 대체값으로 추정하지 않는다. 승인된 최대중량 또는 유효한 제원이 없으면 정책 미설정 오류로 거절한다.
        public static Specifications forBooking(VehicleModel model) {
            if (model == null || model.getVehicleType() == null || model.getLengthMm() == null || model.getLengthMm() <= 0
                    || model.getWidthMm() == null || model.getWidthMm() <= 0 || model.getHeightMm() == null || model.getHeightMm() <= 0
                    || model.getMaxWeightKg() == null || model.getMaxWeightKg().signum() <= 0) {
                throw new ApiException(ErrorCode.CAPACITY_POLICY_UNAVAILABLE);
            }
            return new Specifications(model.getVehicleType(), model.getLengthMm(), model.getWidthMm(), model.getHeightMm(), model.getMaxWeightKg(), "API");
        }
    }

    // 예약과 운전자 정보를 연결하고 당시 차량 규격 및 운임을 기록한다.
    public ReservationVehicle(Reservation reservation, Long vehicleId, Long driverPassengerId,
                              Long fareId, String plateNumber, Specifications specs, long fareAmount) {
        this.reservationId = reservation.getId();
        this.voyageId = reservation.getVoyageId();
        this.memberId = reservation.getMemberId();
        this.bookerType = reservation.getBookerType();
        this.vehicleId = vehicleId;
        this.driverPassengerId = driverPassengerId;
        this.fareId = fareId;
        this.plateNumber = plateNumber;
        this.vehicleType = specs.vehicleType();
        this.lengthMm = specs.lengthMm();
        this.widthMm = specs.widthMm();
        this.heightMm = specs.heightMm();
        this.weightKg = specs.weightKg();
        this.specSource = specs.specSource();
        this.fareAmount = fareAmount;
        this.status = "RESERVED";
    }

    // 계근값이 있으면 예상 중량을 실측값으로 대체해 한 번만 계산한다.
    public BigDecimal weightForCapacityKg() {
        return actualWeightKg != null ? actualWeightKg : weightKg;
    }

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Reservation reservationIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Vehicle vehicleIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "driver_passenger_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Passenger driverPassengerIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // reservation_id 컬럼에 매핑한다.
    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    // vehicle_id 컬럼에 매핑한다.
    @Column(name = "vehicle_id")
    private Long vehicleId;

    // 예약 당시 최종 선택된 공간 유형과 기관 차량 참조를 기록한다.
    @Column(name = "allocated_space_pool", length = 20)
    private String allocatedSpacePool;
    @Column(name = "whitelist_vehicle_id")
    private Long whitelistVehicleId;
    @Column(name = "whitelist_verified_at")
    private Instant whitelistVerifiedAt;

    // 화이트리스트 구역을 실제로 확보한 경우에만 서버가 검증한 등록 차량을 연결한다.
    public void recordWhitelistVerification(Long registeredVehicleId, Instant verifiedAt) {
        this.whitelistVehicleId = registeredVehicleId;
        this.whitelistVerifiedAt = verifiedAt;
    }

    public void allocateSpace(String pool) {
        this.allocatedSpacePool = pool;
    }

    // driver_passenger_id 컬럼에 매핑한다.
    @Column(name = "driver_passenger_id", nullable = false)
    private Long driverPassengerId;

    // fare_id 컬럼에 매핑한다.
    @Column(name = "fare_id", nullable = false)
    private Long fareId;

    // fare_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fare_id", insertable = false, updatable = false)
    private Fare fareIdReference;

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

    // weight_kg 컬럼에 매핑한다.
    @Column(name = "weight_kg", nullable = false, precision = 12, scale = 3)
    private BigDecimal weightKg;

    // actual_weight_kg 컬럼에 매핑한다.
    @Column(name = "actual_weight_kg", precision = 12, scale = 3)
    private BigDecimal actualWeightKg;

    // fare_amount 컬럼에 매핑한다.
    @Column(name = "fare_amount", nullable = false)
    private Long fareAmount;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // spec_source 컬럼에 매핑한다.
    @Column(name = "spec_source", length = 20)
    private String specSource;

    // checked_in_at 컬럼에 매핑한다.
    @Column(name = "checked_in_at")
    private Instant checkedInAt;

    // loaded_at 컬럼에 매핑한다.
    @Column(name = "loaded_at")
    private Instant loadedAt;

    // unloaded_at 컬럼에 매핑한다.
    @Column(name = "unloaded_at")
    private Instant unloadedAt;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // voyage_id 컬럼에 매핑한다.
    @Column(name = "voyage_id", nullable = false)
    private Long voyageId;

    // member_id 컬럼에 매핑한다.
    @Column(name = "member_id")
    private Long memberId;

    // booker_type 컬럼에 매핑한다.
    @Column(name = "booker_type", length = 10)
    private String bookerType;

    // yard_state 컬럼에 매핑한다.
    @Column(name = "yard_state", length = 20)
    private String yardState;

    // yard_space_code 컬럼에 매핑한다.
    @Column(name = "yard_space_code", length = 50)
    private String yardSpaceCode;

    // scale_code 컬럼에 매핑한다.
    @Column(name = "scale_code", length = 50)
    private String scaleCode;

    // actual_position 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "actual_position", columnDefinition = "jsonb")
    private JsonNode actualPosition;
    // 선적 전 차량의 예약 항차를 원본 예약의 항차와 함께 바꾼다.
    public void moveReservedVehicle(Long newVoyageId) {
        this.voyageId = newVoyageId;
    }

    // 관리자 기능에서도 사용하는 공용 컬럼이다.
    @Column(name = "vehicle_model_id")
    private Long vehicleModelId;

    public void setId(Long id) {
        this.id = id;
    }

    public void setReservationId(Long reservationId) {
        this.reservationId = reservationId;
    }

    public void setVehicleId(Long vehicleId) {
        this.vehicleId = vehicleId;
    }

    public void setDriverPassengerId(Long driverPassengerId) {
        this.driverPassengerId = driverPassengerId;
    }

    public void setFareId(Long fareId) {
        this.fareId = fareId;
    }

    public void setPlateNumber(String plateNumber) {
        this.plateNumber = plateNumber;
    }

    public void setVehicleType(String vehicleType) {
        this.vehicleType = vehicleType;
    }

    public void setLengthMm(Integer lengthMm) {
        this.lengthMm = lengthMm;
    }

    public void setWidthMm(Integer widthMm) {
        this.widthMm = widthMm;
    }

    public void setHeightMm(Integer heightMm) {
        this.heightMm = heightMm;
    }

    public void setWeightKg(BigDecimal weightKg) {
        this.weightKg = weightKg;
    }

    public void setActualWeightKg(BigDecimal actualWeightKg) {
        this.actualWeightKg = actualWeightKg;
    }

    public void setFareAmount(Long fareAmount) {
        this.fareAmount = fareAmount;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public void setSpecSource(String specSource) {
        this.specSource = specSource;
    }

    public void setCheckedInAt(Instant checkedInAt) {
        this.checkedInAt = checkedInAt;
    }

    public void setLoadedAt(Instant loadedAt) {
        this.loadedAt = loadedAt;
    }

    public void setUnloadedAt(Instant unloadedAt) {
        this.unloadedAt = unloadedAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public void setVoyageId(Long voyageId) {
        this.voyageId = voyageId;
    }

    public void setMemberId(Long memberId) {
        this.memberId = memberId;
    }

    public void setBookerType(String bookerType) {
        this.bookerType = bookerType;
    }

    public void setYardState(String yardState) {
        this.yardState = yardState;
    }

    public void setYardSpaceCode(String yardSpaceCode) {
        this.yardSpaceCode = yardSpaceCode;
    }

    public void setScaleCode(String scaleCode) {
        this.scaleCode = scaleCode;
    }

    // 기존 좌표의 각도도 응답에 노출할 때 0으로 통일한다.
    public JsonNode getActualPosition() {
        return fixPositionRotation(actualPosition);
    }

    public void setActualPosition(JsonNode actualPosition) {
        this.actualPosition = fixPositionRotation(actualPosition);
    }

    @PrePersist
    @PreUpdate
    private void fixStoredPositionRotation() {
        actualPosition = fixPositionRotation(actualPosition);
    }

    public static JsonNode fixPositionRotation(JsonNode position) {
        if (!(position instanceof com.fasterxml.jackson.databind.node.ObjectNode object)) return position;
        JsonNode rotation = object.get("rotationDeg");
        if (rotation != null && rotation.isIntegralNumber() && rotation.bigIntegerValue().signum() == 0) return position;
        return object.deepCopy().put("rotationDeg", 0);
    }

    public void setAllocatedSpacePool(String allocatedSpacePool) {
        this.allocatedSpacePool = allocatedSpacePool;
    }

    public void setWhitelistVerifiedAt(Instant whitelistVerifiedAt) {
        this.whitelistVerifiedAt = whitelistVerifiedAt;
    }

    public void setWhitelistVehicleId(Long whitelistVehicleId) {
        this.whitelistVehicleId = whitelistVehicleId;
    }

    public void setVehicleModelId(Long vehicleModelId) {
        this.vehicleModelId = vehicleModelId;
    }

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static ReservationVehicle createForAdmin() {
        var entity = new ReservationVehicle();
        entity.status = "RESERVED";
        entity.bookerType = "MEMBER";
        return entity;
    }
}
