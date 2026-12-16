package com.project.rampway.admin.placement.entity;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// 배치안에서 빠진 차량과 미배치 원인·상세 정보를 저장한다.
@Entity
@Table(name = "unplaced_vehicles")
@DynamicInsert
@DynamicUpdate
@IdClass(UnplacedVehicle.Key.class)
public class UnplacedVehicle {

    @Id
    @Column(name = "placement_plan_id")
    private Long placementPlanId;

    @Id
    @Column(name = "reservation_vehicle_id")
    private Long reservationVehicleId;

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "reason_code", length = 50)
    private String reasonCode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", columnDefinition = "jsonb")
    private JsonNode details;

    public UnplacedVehicle() {}

    public Long getPlacementPlanId() {
        return placementPlanId;
    }

    public void setPlacementPlanId(Long placementPlanId) {
        this.placementPlanId = placementPlanId;
    }

    public Long getReservationVehicleId() {
        return reservationVehicleId;
    }

    public void setReservationVehicleId(Long reservationVehicleId) {
        this.reservationVehicleId = reservationVehicleId;
    }

    public Long getVoyageId() {
        return voyageId;
    }

    public void setVoyageId(Long voyageId) {
        this.voyageId = voyageId;
    }

    public String getReasonCode() {
        return reasonCode;
    }

    public void setReasonCode(String reasonCode) {
        this.reasonCode = reasonCode;
    }

    public JsonNode getDetails() {
        return details;
    }

    public void setDetails(JsonNode details) {
        this.details = details;
    }

    public static class Key implements java.io.Serializable {
        public Long placementPlanId;
        public Long reservationVehicleId;

        public Key() {}

        public Key(Long plan, Long vehicle) {
            this.placementPlanId = plan;
            this.reservationVehicleId = vehicle;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Key key)) return false;
            return java.util.Objects.equals(placementPlanId, key.placementPlanId)
                    && java.util.Objects.equals(reservationVehicleId, key.reservationVehicleId);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(placementPlanId, reservationVehicleId);
        }
    }
}
