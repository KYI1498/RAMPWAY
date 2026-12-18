package com.project.rampway.reservations.repository;

import com.project.rampway.reservations.entity.Passenger;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

// passengers 영속 데이터에 접근한다.
public interface PassengerRepository extends JpaRepository<Passenger, Long> {
    // 구간 점유 계산에 필요한 예약들의 여객을 한 번에 조회한다.
    List<Passenger> findByReservationIdIn(Collection<Long> reservationIds);

    // 목록 화면에서는 정렬을 고정하고 요청한 페이지의 행만 조회한다.
    org.springframework.data.domain.Page<Passenger> findByReservationIdOrderByIdAsc(Long reservationId, org.springframework.data.domain.Pageable pageable);

    // 특정 예약의 여객 명단만 식별자 순으로 읽는다.
    java.util.List<Passenger> findByReservationIdOrderByIdAsc(Long reservationId);

}
