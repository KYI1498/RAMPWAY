-- 관리자·고객 목록 조회용 인덱스 제안이다. 운영 DB에서 별도로 실행한다.
-- CONCURRENTLY는 트랜잭션 블록 밖에서 실행해야 한다.
CREATE INDEX CONCURRENTLY IF NOT EXISTS reservations_boarding_status_ix
    ON reservations (boarding_stop_id, status, id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS reservations_alighting_status_ix
    ON reservations (alighting_stop_id, status, id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS reservation_vehicles_voyage_status_ix
    ON reservation_vehicles (voyage_id, status, id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS voyage_stops_voyage_order_ix
    ON voyage_stops (voyage_id, stop_order, id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS voyage_stops_departure_ix
    ON voyage_stops (scheduled_departure_at, id) WHERE boarding_allowed;
CREATE INDEX CONCURRENTLY IF NOT EXISTS vehicle_events_stop_at_ix
    ON vehicle_events (voyage_stop_id, occurred_at DESC, id DESC);
CREATE INDEX CONCURRENTLY IF NOT EXISTS voyages_departure_ix
    ON voyages (scheduled_departure_at, id);
-- 고객 예약 목록의 동일 시각 정렬에 식별자까지 사용한다.
CREATE INDEX CONCURRENTLY IF NOT EXISTS reservations_member_page_ix
    ON reservations (member_id, created_at DESC, id DESC);
