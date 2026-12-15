package com.project.rampway.fares.repository;

import com.project.rampway.fares.entity.Fare;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

// fares 영속 데이터에 접근한다.
public interface FareRepository extends JpaRepository<Fare, Long> {
    interface VesselFareRow {
        Long getId();
        Long getVesselId();
        Long getDeparturePortId();
        Long getArrivalPortId();
        String getFareType();
        String getCategory();
        Long getAmount();
        java.time.LocalDate getEffectiveFrom();
        java.time.LocalDate getEffectiveTo();
    }

    String VESSEL_FARES = """
            from fares f join vessel_fares vf on vf.fare_id = f.id
            where f.status = 'ACTIVE' and vf.vessel_id = :vesselId
              and (cast(:departure as bigint) is null or f.departure_port_id = :departure)
              and (cast(:arrival as bigint) is null or f.arrival_port_id = :arrival)
              and (cast(:fareType as varchar) is null or f.fare_type = :fareType)
              and vf.effective_from <= :date and (vf.effective_to is null or vf.effective_to >= :date)
              and not exists (
                select 1 from vessel_fares newer where newer.vessel_id = vf.vessel_id and newer.fare_id = vf.fare_id
                  and newer.effective_from > vf.effective_from and newer.effective_from <= :date
                  and (newer.effective_to is null or newer.effective_to >= :date)
              )
            """;

    @org.springframework.data.jpa.repository.Query(value = """
            select f.id, vf.vessel_id as "vesselId", f.departure_port_id as "departurePortId",
                   f.arrival_port_id as "arrivalPortId", f.fare_type as "fareType", f.category, f.amount,
                   vf.effective_from as "effectiveFrom", vf.effective_to as "effectiveTo"
            """ + VESSEL_FARES + "order by f.departure_port_id, f.arrival_port_id, f.fare_type, f.category, f.id",
            countQuery = "select count(*) " + VESSEL_FARES, nativeQuery = true)
    Page<VesselFareRow> findVesselFares(Long vesselId, Long departure, Long arrival, String fareType,
                                      java.time.LocalDate date, Pageable pageable);

    // 공개 운임을 노선·운임 유형·분류 순서로 페이지 단위로 조회한다.
    Page<Fare> findByStatusOrderByDeparturePortIdAscArrivalPortIdAscFareTypeAscCategoryAscIdAsc(
            String status, Pageable pageable);

    // 공개 상태인 운임만 상세 조회 대상으로 반환한다.
    Optional<Fare> findByIdAndStatus(Long id, String status);

    // 한 편의 방향에 맞는 활성 여객·차량 운임을 한 번에 조회한다.
    List<Fare> findByDeparturePortIdAndArrivalPortIdAndStatus(Long departurePortId, Long arrivalPortId, String status);
}
