package com.project.rampway.reservations.service;

import com.project.rampway.auth.service.GuestSessions;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.entity.Passenger;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.vehicles.repository.VehicleRepository;
import com.project.rampway.voyages.dto.VoyageDtos.Availability;
import com.project.rampway.voyages.dto.VoyageDtos.AvailabilityRequest;
import com.project.rampway.voyages.entity.VoyageSegment;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

// 구간 잠금 이후 수용량을 다시 검증하고 통과한 요청만 저장하는지 확인한다.
class ReservationCreationServiceTest {
    @Test
    void relocatedChangeDtosKeepExistingJsonAndNestedValidation() throws Exception {
        var mapper = new tools.jackson.databind.ObjectMapper();
        var samples = java.util.Map.<Class<?>, String>of(
                com.project.rampway.reservations.dto.ReservationChangeDtos.VehicleChangeInput.class,
                """
                {"vehicleModelId":1,"plateNumber":"12가3456","savedVehicleId":null,"reservationVehicleId":42}
                """,
                com.project.rampway.reservations.dto.ReservationChangeDtos.VehicleSchedulePreview.class,
                """
                {"vehicleModelId":1,"previewContext":{"allowedSpacePools":["GENERAL"],"segmentRevisions":[{"segmentId":7,"revision":2}],"inputFingerprint":"fingerprint"},"batchPreviewId":null}
                """,
                com.project.rampway.reservations.dto.ReservationChangeDtos.ScheduleRoundTripResult.class,
                """
                {"outbound":{"reservationId":1,"voyageId":2,"status":"CONFIRMED"},"inbound":null}
                """,
                com.project.rampway.reservations.dto.ReservationChangeDtos.SchedulePricedRoundTrip.class,
                """
                {"outbound":{"destination":{"voyageId":1,"boardingStopId":2,"alightingStopId":3},"previewId":"preview_1"},"inbound":null}
                """);
        for (var sample : samples.entrySet()) {
            var input = mapper.readValue(sample.getValue(), sample.getKey());
            assertEquals(mapper.readTree(sample.getValue()), mapper.readTree(mapper.writeValueAsString(input)));
        }
        // DTO relocation must preserve cascaded constraints on nested round-trip input.
        try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var invalid = mapper.readValue("""
                    {"outbound":{"destination":{"voyageId":1,"boardingStopId":2,"alightingStopId":3},"previewId":"invalid preview"},"inbound":null}
                    """, com.project.rampway.reservations.dto.ReservationChangeDtos.SchedulePricedRoundTrip.class);
            assertTrue(validator.validate(invalid).stream()
                    .anyMatch(error -> "outbound.previewId".equals(error.getPropertyPath().toString())));
            var missing = mapper.readValue("{}",
                    com.project.rampway.reservations.dto.ReservationChangeDtos.VehicleScheduleRequest.class);
            assertEquals(java.util.Set.of("destination", "previewId"), validator.validate(missing).stream()
                    .map(error -> error.getPropertyPath().toString()).collect(java.util.stream.Collectors.toSet()));
        }
    }

    private final MemberRepository members = mock(MemberRepository.class);
    private final VoyageStopRepository stops = mock(VoyageStopRepository.class);
    private final VoyageSegmentRepository segments = mock(VoyageSegmentRepository.class);
    private final ReservationRepository reservations = mock(ReservationRepository.class);
    private final PassengerRepository passengers = mock(PassengerRepository.class);
    private final ReservationAvailabilityQueryService availability = mock(ReservationAvailabilityQueryService.class);
    private final ReservationQuoteService quotes = mock(ReservationQuoteService.class);
    private final ReservationVehicleRepository reservationVehicles = mock(ReservationVehicleRepository.class);
    private final VehicleModelRepository models = mock(VehicleModelRepository.class);
    private final PlacementPreviewVerifier verifier = mock(PlacementPreviewVerifier.class);
    private final ReservationSpacePolicy spacePolicy = mock(ReservationSpacePolicy.class);
    private final ReservationCreationService service = new ReservationCreationService(members, stops, segments,
            reservations, passengers, reservationVehicles, new com.project.rampway.vehicles.service.VehicleService(mock(VehicleRepository.class), models, members,
                    new com.project.rampway.vehicles.service.BookingVehicleLookupProperties(List.of()), mock(com.project.rampway.members.admin.service.AdminScopeService.class)), verifier, availability, quotes,
            new ReservationLoadProperties(BigDecimal.valueOf(75), null),
            mock(GuestSessions.class), mock(EntityManager.class), spacePolicy, mock(BatchVehicleBookingService.class), 15);
    private final SessionPrincipal user = new SessionPrincipal(9L, 1L, Role.USER, null, null, null);
    private final ReservationDtos.Create request = new ReservationDtos.Create(
            new ReservationDtos.LegSelection(1L, 20L, 40L),
            new ReservationDtos.Booker("예약자", "01000000000", "client@example.test"),
            List.of(new ReservationDtos.PassengerInput("여객", LocalDate.of(1990, 1, 1), 0)), List.of(), null);

    @Test
    void locksEverySegmentBeforeCheckingCapacityAndDoesNotSaveWhenFull() {
        prepareRoute();
        when(availability.getAvailability(any())).thenReturn(availability(false));

        var error = assertThrows(ApiException.class, () -> service.create(user, request));

        assertEquals(409, error.getStatus().value());
        var order = inOrder(segments, availability);
        order.verify(segments).lockBookingSegments(1L, 2, 4);
        order.verify(availability).getAvailability(any());
        verifyNoInteractions(reservations, passengers);
    }

    // 오는 편이 만선이면 가는 편에도 예약이나 여객을 쓰지 않는다.
    @Test
    void savesNeitherLegWhenReturnIsFull() {
        var roundTrip = roundTrip();
        when(availability.getAvailability(any())).thenReturn(availability(true), availability(false));

        assertEquals("RESERVATION_CAPACITY_CHANGED",
                assertThrows(ApiException.class, () -> service.createRoundTrip(user, roundTrip)).getCode());
        verifyNoInteractions(reservations, passengers, reservationVehicles);
    }

    // 성공하면 대표 예약과 오는 편을 연결하고 결제 대기 만료를 더 이른 마감으로 맞춘다.
    @Test
    void storesBothLegsUnderTheSameRoot() {
        var roundTrip = roundTrip();
        when(availability.getAvailability(any())).thenReturn(availability(true));
        when(quotes.pricePassengers(anyLong(), anyLong(), eq(List.of(0)))).thenReturn(
                List.of(new ReservationQuoteService.PassengerCharge(11L, "ADULT", 8000)));
        var root = mock(Reservation.class);
        var returning = mock(Reservation.class);
        when(root.getId()).thenReturn(100L);
        when(returning.getId()).thenReturn(101L);
        when(reservations.save(any())).thenReturn(root, returning);

        var result = service.createRoundTrip(user, roundTrip);

        assertEquals(100L, result.roundTripRootId());
        assertEquals(101L, result.inbound().id());
        assertEquals(16000L, result.totalAmount());
        assertEquals(result.outbound().expiresAt(), result.inbound().expiresAt());
        var rows = org.mockito.ArgumentCaptor.forClass(Reservation.class);
        verify(reservations, times(2)).save(rows.capture());
        assertNull(rows.getAllValues().getFirst().getRoundTripRootId());
        assertEquals(100L, rows.getAllValues().getLast().getRoundTripRootId());
    }

    private ReservationDtos.RoundTripRequest roundTrip() {
        prepareRoute();
        var outboundArrival = stops.findById(40L).orElseThrow();
        when(outboundArrival.getScheduledArrivalAt()).thenReturn(Instant.now().plusSeconds(600));
        var boarding = stop(1, 400L);
        var alighting = stop(2, 200L);
        when(boarding.getVoyageId()).thenReturn(2L);
        when(alighting.getVoyageId()).thenReturn(2L);
        when(boarding.getScheduledDepartureAt()).thenReturn(Instant.now().plusSeconds(900));
        when(stops.findById(50L)).thenReturn(Optional.of(boarding));
        when(stops.findById(60L)).thenReturn(Optional.of(alighting));
        var locked = mock(VoyageSegment.class);
        when(segments.lockBookingSegments(2L, 1, 2)).thenReturn(List.of(locked));
        var returning = new ReservationDtos.Create(new ReservationDtos.LegSelection(2L, 50L, 60L),
                request.booker(), request.passengers(), List.of(), null);
        return new ReservationDtos.RoundTripRequest(request, returning);
    }

    @Test
    void savesPendingReservationWithServerPriceAndEmail() {
        prepareRoute();
        when(availability.getAvailability(any())).thenReturn(availability(true));
        when(quotes.pricePassengers(200L, 400L, List.of(0))).thenReturn(
                List.of(new ReservationQuoteService.PassengerCharge(11L, "ADULT", 8000)));
        var saved = mock(Reservation.class);
        when(saved.getId()).thenReturn(100L);
        when(reservations.save(any())).thenAnswer(call -> {
            Reservation entity = call.getArgument(0);
            assertEquals("member@example.test", entity.getBookerEmail());
            assertEquals(8000L, entity.getTotalAmount());
            assertTrue(entity.getExpiresAt().isAfter(java.time.Instant.now()));
            return saved;
        });

        var created = service.create(user, request);

        assertEquals(100L, created.id());
        assertEquals(8000L, created.totalAmount());
        assertEquals(ReservationDtos.ReservationStatus.PENDING, created.reservationStatus());
        verify(passengers).saveAll(any());
    }

    // 차량 포함 수용량과 최신 AI 판정을 확인한 후 차량·운전자·차량 운임을 저장한다.
    @Test
    void savesCarAndDriverAfterVerifyingPreview() {
        var carRequest = prepareVehicle();
        // 보호구역과 구간 버전이 검증 요청과 예약 차량에 함께 반영된다.
        var revisions = List.of(new com.project.rampway.reservations.dto.ReservationDtos.SegmentRevision(21L, 3L));
        var pools = List.of("ISLAND_RESIDENT", "GENERAL");
        var eligibility = new ReservationSpacePolicy.Resident(Instant.now(), 31L);
        when(spacePolicy.inspect(eq(user), any(), any())).thenReturn(
                new ReservationSpacePolicy.Context(pools, revisions, "snapshot-hash", eligibility));
        when(verifier.verify(any())).thenReturn("ISLAND_RESIDENT");
        var driver = mock(Passenger.class);
        when(driver.getId()).thenReturn(17L);
        when(passengers.saveAll(any())).thenReturn(List.of(driver));
        var saved = mock(Reservation.class);
        when(saved.getId()).thenReturn(100L);
        when(reservations.save(any())).thenAnswer(call -> {
            Reservation entity = call.getArgument(0);
            assertEquals(53000L, entity.getTotalAmount());
            assertEquals("pv_1", entity.getFareSnapshot().get("placementPreviewId").asText());
            assertEquals(31L, entity.getResidentVerifiedBy());
            return saved;
        });

        var created = service.create(user, carRequest);

        assertEquals(53000L, created.totalAmount());
        var order = inOrder(segments, availability, verifier, reservations, reservationVehicles);
        order.verify(segments).lockBookingSegments(1L, 2, 4);
        order.verify(availability).getAvailability(new AvailabilityRequest(1L, 20L, 40L, 1, 1, 5L));
        order.verify(verifier).verify(new PlacementPreviewVerifier.Request("pv_1", 1L, 20L, 40L, 5L,
                4500, 1800, 1600, BigDecimal.valueOf(1800), "snapshot-hash", pools, revisions));
        order.verify(reservations).save(any());
        var vehicle = org.mockito.ArgumentCaptor.forClass(ReservationVehicle.class);
        order.verify(reservationVehicles).save(vehicle.capture());
        assertEquals(17L, vehicle.getValue().getDriverPassengerId());
        assertEquals("12가3456", vehicle.getValue().getPlateNumber());
        assertEquals(45000L, vehicle.getValue().getFareAmount());
        assertEquals("ISLAND_RESIDENT", vehicle.getValue().getAllocatedSpacePool());
    }

    // 오래된 판정이나 이미 사용한 판정으로는 여객과 차량을 저장하지 않는다.
    @Test
    void rejectsInvalidAndReusedPreviewsBeforeSaving() {
        var carRequest = prepareVehicle();
        when(verifier.verify(any())).thenThrow(PlacementPreviewVerifier.invalid());
        assertEquals("VEHICLE_PREVIEW_INVALID", assertThrows(ApiException.class, () -> service.create(user, carRequest)).getCode());
        when(reservations.existsByPlacementPreviewId("pv_1")).thenReturn(true);
        assertEquals("VEHICLE_PREVIEW_INVALID", assertThrows(ApiException.class, () -> service.create(user, carRequest)).getCode());
        verify(verifier).verify(any());
        verify(reservations, never()).save(any());
        verifyNoInteractions(reservationVehicles, passengers);
    }

    // 서버의 차량 모델, 중량 설정, 실제 차종 운임을 준비한다.
    private ReservationDtos.Create prepareVehicle() {
        prepareRoute();
        var model = new VehicleModel();
        model.setId(5L);
        model.setVehicleType("PASSENGER_CAR");
        model.setLengthMm(4500);
        model.setWidthMm(1800);
        model.setHeightMm(1600);
        model.setMaxWeightKg(BigDecimal.valueOf(1800));
        when(models.findById(5L)).thenReturn(Optional.of(model));
        when(availability.getAvailability(any())).thenReturn(availability(true));
        when(quotes.pricePassengers(200L, 400L, List.of(0))).thenReturn(List.of(
                new ReservationQuoteService.PassengerCharge(11L, "ADULT", 8000)));
        when(quotes.priceVehicle(200L, 400L, model, 0)).thenReturn(new ReservationQuoteService.VehicleCharge(12L, 45000));
        return new ReservationDtos.Create(request.leg(), request.booker(), request.passengers(),
                List.of(new ReservationDtos.VehicleInput("12가-3456", 5L, null, 0, 0)), "pv_1");
    }

    // 테스트 여객은 중간 섬에서 승선해 두 구간을 이용한다.
    private void prepareRoute() {
        var member = mock(Member.class);
        when(member.getStatus()).thenReturn("ACTIVE");
        when(member.getEmail()).thenReturn("member@example.test");
        when(members.lockById(9L)).thenReturn(Optional.of(member));
        var boarding = stop(2, 200L);
        var alighting = stop(4, 400L);
        when(stops.findById(20L)).thenReturn(Optional.of(boarding));
        when(stops.findById(40L)).thenReturn(Optional.of(alighting));
        var locked = List.of(mock(VoyageSegment.class), mock(VoyageSegment.class));
        when(segments.lockBookingSegments(1L, 2, 4)).thenReturn(locked);
    }

    private VoyageStop stop(int order, Long portId) {
        var stop = mock(VoyageStop.class);
        when(stop.getVoyageId()).thenReturn(1L);
        when(stop.getStopOrder()).thenReturn(order);
        when(stop.getPortId()).thenReturn(portId);
        return stop;
    }

    private Availability availability(boolean available) {
        return new Availability(1L, 20L, 40L, available, 0, 0, BigDecimal.ZERO,
                null, List.of(), null, null);
    }
}
