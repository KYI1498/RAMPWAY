package com.project.rampway.reservations.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.json.JpaJson;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.Booking;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.Reservation;
import com.project.rampway.reservations.entity.Passenger;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.reservations.admin.service.OnsiteFareService.Priced;
import com.project.rampway.vessels.repository.VesselDeckRepository;
import com.project.rampway.vessels.repository.VesselRepository;
import com.project.rampway.voyages.repository.VoyageRepository;

import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.*;

// 현장 예약·승객·차량을 저장하고 기존 예약과 요청 원본을 대조해 중복 접수를 구분한다.
@Service
public class OnsiteReservationStore {
    @org.springframework.beans.factory.annotation.Value("${rampway.demo.vehicle-weight-enabled:false}")
    private boolean demoVehicleWeightEnabled;
    private final ReservationRepository reservations;
    private final PassengerRepository passengers;
    private final ReservationVehicleRepository vehicles;
    private final VoyageRepository voyages;
    private final VesselRepository vessels;
    private final VesselDeckRepository decks;
    private final MemberRepository members;
    private final PaymentRepository payments;
    private final JpaJson json;
    private final ObjectMapper mapper;

    public OnsiteReservationStore(
            ReservationRepository reservations,
            PassengerRepository passengers,
            ReservationVehicleRepository vehicles,
            VoyageRepository voyages,
            VesselRepository vessels,
            VesselDeckRepository decks,
            MemberRepository members,
            PaymentRepository payments,
            JpaJson json,
            ObjectMapper mapper) {
        this.reservations = reservations;
        this.passengers = passengers;
        this.vehicles = vehicles;
        this.voyages = voyages;
        this.vessels = vessels;
        this.decks = decks;
        this.members = members;
        this.payments = payments;
        this.json = json;
        this.mapper = mapper;
    }

    // 요청 키에서 파생한 예약번호와 change_details의 원 요청을 대조하여 재요청을 확인한다.
    public Optional<JsonNode> existing(String number, JsonNode request) {
        return reservations
                .findByReservationNumber(number)
                .map(
                        r -> {
                            var node = (ObjectNode) json.view(r);
                            node.put(
                                    "requestMatches",
                                    Objects.equals(r.getOnsiteRequest(), json.persist(request)));
                            return node;
                        });
    }

    // 동일 관리자의 현장 접수 재요청이 동시에 저장되지 않도록 관리자 계정을 잠근다.
    public void lockRequest(long actor) {
        members.lockById(actor).orElseThrow();
    }

    // 구간별 용량 검증과 예약 생성이 경합하지 않도록 운항을 잠근다.
    public void lockVoyage(long voyage) {
        voyages.findByIdForUpdate(voyage).orElseThrow();
    }

    // 가상 배치 검증 후 저장하는 동안 선박·갑판 구성이 변경되지 않도록 잠근다.
    public void lockLayout(long voyage) {
        var v = voyages.findById(voyage).orElseThrow();
        vessels.findByIdForUpdate(v.getVesselId()).orElseThrow();
        decks.findByVesselId(v.getVesselId())
                .forEach(d -> decks.findByIdForUpdate(d.getId()).orElseThrow());
    }

    // 기존 예약 차량과 저장 전 임시 음수 ID의 신규 현장 차량을 구분하여 가상 배치 입력을 구성한다.
    public ObjectNode placementInput(Booking input, Priced priced) {
        var voyage = voyages.findById(input.voyageId()).orElseThrow();
        var result =
                mapper.createObjectNode()
                        .put("mode", "VIRTUAL")
                        .put("voyageId", input.voyageId())
                        .put("voyageStopId", input.boardingStopId())
                        .put("vesselId", voyage.getVesselId());
        result.set("vessel", json.view(vessels.findById(voyage.getVesselId()).orElseThrow()));
        var deckRows = result.putArray("decks");
        decks.findByVesselId(voyage.getVesselId()).stream()
                .filter(d -> "ACTIVE".equals(d.getStatus()))
                .sorted(Comparator.comparing(d -> d.getId()))
                .forEach(d -> deckRows.add(json.view(d)));
        var bookings =
                reservations.findByVoyageId(voyage.getId()).stream()
                        .filter(
                                r ->
                                        List.of("CONFIRMED", "PARTIALLY_CANCELLED")
                                                        .contains(r.getStatus())
                                                || "PENDING".equals(r.getStatus())
                                                        && ((r.getExpiresAt() != null
                                                                        && r.getExpiresAt()
                                                                                .isAfter(
                                                                                        Instant
                                                                                                .now()))
                                                                || payments
                                                                        .findByReservationIdOrderById(
                                                                                r.getId())
                                                                        .stream()
                                                                        .anyMatch(
                                                                                p ->
                                                                                        "PENDING"
                                                                                                        .equals(
                                                                                                                p
                                                                                                                        .getStatus())
                                                                                                && p
                                                                                                                .getPaymentKey()
                                                                                                        != null)))
                        .collect(java.util.stream.Collectors.toMap(r -> r.getId(), r -> r));
        var rows = result.putArray("vehicles");
        vehicles.findByVoyageId(voyage.getId()).stream()
                .filter(
                        v ->
                                bookings.containsKey(v.getReservationId())
                                        && !List.of("CANCELLED", "NO_SHOW", "UNLOADED")
                                                .contains(v.getStatus()))
                .sorted(Comparator.comparing(ReservationVehicle::getId))
                .forEach(
                        v -> {
                            var r = bookings.get(v.getReservationId());
                            var n = rows.addObject();
                            n.put("id", v.getId());
                            n.put("lengthMm", v.getLengthMm());
                            n.put("widthMm", v.getWidthMm());
                            n.put("heightMm", v.getHeightMm());
                            n.put(
                                    "weightKg",
                                    v.getActualWeightKg() == null
                                            ? v.getWeightKg()
                                            : v.getActualWeightKg());
                            n.put("boardingStopOrder", r.getBoardingStopOrder());
                            n.put("alightingStopOrder", r.getAlightingStopOrder());
                            n.set("actualPosition", json.view(v.getActualPosition()));
                            n.put("fixed", "LOADED".equals(v.getStatus()));
                        });
        for (int i = 0; i < priced.vehicles().size(); i++) {
            var v = priced.vehicles().get(i);
            rows.addObject()
                    .put("id", -(i + 1))
                    .put("lengthMm", v.model().length())
                    .put("widthMm", v.model().width())
                    .put("heightMm", v.model().height())
                    .put("weightKg", v.input().declaredWeightKg())
                    .put("boardingStopOrder", priced.boardOrder())
                    .put("alightingStopOrder", priced.leaveOrder())
                    .put("fixed", false);
        }
        return result;
    }

    // 현장 예약·승객·예약 차량을 함께 저장한다.
    // ONSITE·생성 관리자를 기록하고 요청 원본은 기존 change_details에 보존한다.
    public Reservation insert(
            long actor, String number, Booking input, Priced priced, JsonNode request,
            com.project.rampway.reservations.service.BatchVehicleBookingService.Prepared allocations) {
        Instant expires = Instant.now().truncatedTo(MICROS).plusSeconds(900);
        if (priced.deadline().toInstant().isBefore(expires))
            expires = priced.deadline().toInstant();
        boolean free = priced.quote().totalAmount() == 0;
        var r = com.project.rampway.reservations.entity.Reservation.createForAdmin();
        r.setReservationNumber(number);
        r.setBookerType("GUEST");
        r.setVoyageId(input.voyageId());
        r.setBoardingStopId(input.boardingStopId());
        r.setAlightingStopId(input.disembarkingStopId());
        r.setBoardingStopOrder(priced.boardOrder());
        r.setAlightingStopOrder(priced.leaveOrder());
        r.setBookerName(input.bookerName().strip());
        r.setBookerPhone(input.bookerPhone());
        r.setBookerEmail(input.bookerEmail().strip().toLowerCase(Locale.ROOT));
        r.setTotalAmount(priced.quote().totalAmount());
        r.setStatus(free ? "CONFIRMED" : "PENDING");
        r.setExpiresAt(free ? null : expires);
        if (free) r.setConfirmedAt(Instant.now().truncatedTo(MICROS));
        r.setBookingChannel("ONSITE");
        // 공통 관리자 접수도 기존 채널을 재사용한다. 접수자 ID와 당시 역할로 추적하며 새 테이블은 만들지 않는다.
        r.setCreatedBy(actor);
        r.setOnsiteRequest(json.persist(request));
        var snapshot = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        snapshot.put("totalAmount", priced.quote().totalAmount());
        snapshot.put("createdByRole", members.findById(actor).orElseThrow().getRole().name());
        // 역할은 접수 당시 스냅샷이다. 이후 접근 권한 판정은 이 값 대신 현재 역할·배정을 조회한다.
        var passengerLines = snapshot.putArray("passengers");
        for (var item : priced.passengers()) passengerLines.addObject().put("fareId", item.input().fareId())
                .put("category", item.input().passengerType()).put("amount", item.amount());
        // 다중 차량 운임은 차량별 배열로 보존한다. 모델 ID·번호판·운임·공간 풀을 같은 순서로 기록한다.
        var vehicleLines = snapshot.putArray("vehicles");
        for (int i = 0; i < priced.vehicles().size(); i++) {
            var item = priced.vehicles().get(i);
            vehicleLines.addObject().put("vehicleModelId", item.input().vehicleModelId()).put("plateNumber", item.plate())
                    .put("fareId", item.input().fareId()).put("amount", item.amount()).put("allocatedSpacePool", allocations.vehicles().get(i).pool());
        }
        r.setFareSnapshot(snapshot);
        reservations.saveAndFlush(r);
        var passengerIds = new ArrayList<Long>();
        for (var item : priced.passengers()) {
            var p = Passenger.createForAdmin();
            p.setReservationId(r.getId());
            p.setFareId(item.input().fareId());
            p.setName(item.input().name());
            p.setBirthDate(item.input().birthDate());
            p.setPassengerType(item.input().passengerType());
            p.setEstimatedWeightKg(item.weight());
            p.setFareAmount(item.amount());
            passengerIds.add(passengers.saveAndFlush(p).getId());
        }
        // 예약·승객·차량 저장은 호출 서비스의 한 트랜잭션에 속한다. 중간 차량 실패 시 전체 접수를 롤백한다.
        for (int index = 0; index < priced.vehicles().size(); index++) {
            var item = priced.vehicles().get(index);
            var allocation = allocations.vehicles().get(index);
            var v = ReservationVehicle.createForAdmin();
            v.setReservationId(r.getId());
            v.setDriverPassengerId(passengerIds.get(item.input().driverPassengerIndex()));
            v.setFareId(item.input().fareId());
            v.setPlateNumber(item.plate());
            v.setVehicleType(item.model().type());
            v.setLengthMm(item.model().length());
            v.setWidthMm(item.model().width());
            v.setHeightMm(item.model().height());
            v.setVehicleModelId(item.input().vehicleModelId());
            v.setWeightKg(allocation.specs().weightKg());
            v.allocateSpace(allocation.pool());
            if ("WHITELIST".equals(allocation.pool())) v.recordWhitelistVerification(allocation.context().whitelist().vehicleId(), Instant.now());

            v.setFareAmount(item.amount());
            v.setVoyageId(input.voyageId());
            v.setBookerType("GUEST");
            v.setSpecSource("API");
            com.project.rampway.reservations.service.DemoVehicleWeight.apply(demoVehicleWeightEnabled, v);
            vehicles.saveAndFlush(v);
        }
        return new Reservation(r.getId(), number, priced.quote().totalAmount(), r.getStatus());
    }
}
