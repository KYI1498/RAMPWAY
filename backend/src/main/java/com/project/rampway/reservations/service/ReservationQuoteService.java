package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.fares.entity.Fare;
import com.project.rampway.fares.repository.FareRepository;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import com.project.rampway.voyages.service.CustomerVoyageVisibility;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객이 선택한 항차별 활성 운임을 읽어서 저장 없이 견적만 계산한다.
@Service
@Transactional(readOnly = true)
public class ReservationQuoteService {

    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;
    private final VehicleModelRepository models;
    private final FareRepository fares;
    private final CustomerVoyageVisibility visibility;

    public ReservationQuoteService(VoyageRepository voyages, VoyageStopRepository stops,
                                   VehicleModelRepository models, FareRepository fares,
                                   CustomerVoyageVisibility visibility) {
        this.voyages = voyages;
        this.stops = stops;
        this.models = models;
        this.fares = fares;
        this.visibility = visibility;
    }

    // 같은 분류명이 있더라도 여객 운임과 차량 운임을 구분해 찾는다.
    private record FareKey(String type, String category) {}

    // 예약 저장 시 DB 운임 ID와 당시 금액을 여객 행에 함께 기록한다.
    record PassengerCharge(Long fareId, String category, long amount) {}
    record VehicleCharge(Long fareId, long amount) {}

    // 예약 저장에서도 견적과 같은 방향별 차량 운임을 사용한다.
    VehicleCharge priceVehicle(Long from, Long to, VehicleModel model, Integer rate) {
        validateVehicleRate(rate);
        Fare fare = requireFare(priceTable(from, to), "VEHICLE", model.getVehicleType());
        return new VehicleCharge(fare.getId(), fare.getAmount());
    }

    // 예약 생성도 견적과 같은 여객 분류와 방향별 운임표를 사용한다.
    List<PassengerCharge> pricePassengers(Long from, Long to, List<Integer> passengerTypes) {
        var priceByKey = priceTable(from, to);
        return passengerTypes.stream().map(type -> {
            String category = passengerCategory(type);
            Fare fare = requireFare(priceByKey, "PASSENGER", category);
            return new PassengerCharge(fare.getId(), category, fare.getAmount());
        }).toList();
    }

    // 이미 저장된 여객의 분류로 새 항차의 운임을 계산한다.
    List<PassengerCharge> priceExistingPassengers(Long from, Long to, List<String> categories) {
        var priceByKey = priceTable(from, to);
        return categories.stream().map(category -> {
            Fare fare = requireFare(priceByKey, "PASSENGER", category);
            return new PassengerCharge(fare.getId(), category, fare.getAmount());
        }).toList();
    }

    // 편도는 한 번, 왕복 견적은 가는 편과 오는 편을 각각 계산해서 합산한다.
    public ReservationDtos.Quote quote(ReservationDtos.QuoteRequest request) {
        if (request.passengerTypes().isEmpty() && request.vehicles().isEmpty()) {
            throw invalidInput();
        }
        var passengerCategories = request.passengerTypes().stream().map(this::passengerCategory).toList();
        var vehicles = request.vehicles().stream().map(this::vehicleModel).toList();
        var legs = new ArrayList<ReservationDtos.Leg>();
        long passengerTotal = 0;
        long vehicleTotal = 0;

        for (var trip : request.trips()) {
            var leg = quoteLeg(trip, passengerCategories, vehicles);
            legs.add(leg);
            passengerTotal = Math.addExact(passengerTotal, leg.passengers());
            vehicleTotal = Math.addExact(vehicleTotal, leg.vehicles());
        }
        return new ReservationDtos.Quote(
                passengerTotal, vehicleTotal, Math.addExact(passengerTotal, vehicleTotal), List.copyOf(legs));
    }

    // 표시용 항구 코드 대신 DB에서 확인한 승하선 기항지로 편도 운임표를 선택한다.
    private ReservationDtos.Leg quoteLeg(ReservationDtos.QuoteTrip trip, List<String> passengerCategories,
                                         List<VehicleModel> vehicles) {
        if (Boolean.TRUE.equals(trip.surcharge())) {
            throw unsupportedPolicy();
        }
        var voyage = voyages.findById(trip.voyageId()).filter(row -> !visibility.isHidden(row)).orElseThrow(this::notFound);
        if (trip.date() != null && !trip.date().equals(voyage.getOperationDate())) {
            throw invalidInput();
        }
        var boarding = requireStop(trip.voyageId(), trip.boardingStopId());
        var alighting = requireStop(trip.voyageId(), trip.alightingStopId());
        if (boarding.getStopOrder() >= alighting.getStopOrder()
                || Objects.equals(boarding.getPortId(), alighting.getPortId())
                || !Boolean.TRUE.equals(boarding.getBoardingAllowed())
                || !Boolean.TRUE.equals(alighting.getAlightingAllowed())
                || "CANCELLED".equals(voyage.getStatus())
                || "CANCELLED".equals(boarding.getStatus())
                || "CANCELLED".equals(alighting.getStatus())) {
            throw invalidInput();
        }

        // 반대 방향 요금을 대신 쓰지 않고 이 방향의 활성 운임만 DB에서 읽는다.
        var priceByKey = priceTable(boarding.getPortId(), alighting.getPortId());

        long passengerTotal = 0;
        for (String category : passengerCategories) {
            passengerTotal = Math.addExact(passengerTotal, requireFare(priceByKey, "PASSENGER", category).getAmount());
        }
        long vehicleTotal = 0;
        var vehicleAmounts = new ArrayList<Long>();
        for (VehicleModel model : vehicles) {
            long price = requireFare(priceByKey, "VEHICLE", model.getVehicleType()).getAmount();
            vehicleAmounts.add(price);
            vehicleTotal = Math.addExact(vehicleTotal, price);
        }

        // 현재는 기본 운임만 적용하므로 별도 할인액과 할증액은 0이다.
        return new ReservationDtos.Leg(passengerTotal, vehicleTotal, List.copyOf(vehicleAmounts), 0, 0);
    }

    // 화면의 일반 성인과 일반 소아만 현재 DB 분류에 명확하게 대응한다.
    private String passengerCategory(int type) {
        return switch (type) {
            case 0 -> "ADULT";
            case 3 -> "CHILD";
            default -> throw unsupportedPolicy();
        };
    }

    // 고객이 보낸 표시명이나 운임 코드 대신 DB 차량 모델의 차종을 이용한다.
    private VehicleModel vehicleModel(ReservationDtos.QuoteVehicle vehicle) {
        validateVehicleRate(vehicle.rate());
        return models.findById(vehicle.vehicleModelId()).orElseThrow(this::notFound);
    }

    // 견적과 실제 예약에서 같은 지원 요율만 허용한다.
    private void validateVehicleRate(Integer rate) {
        if (rate != null && rate != 0) {
            throw unsupportedPolicy();
        }
    }

    private VoyageStop requireStop(Long voyageId, Long stopId) {
        return stops.findById(stopId)
                .filter(stop -> Objects.equals(voyageId, stop.getVoyageId()))
                .orElseThrow(this::invalidInput);
    }

    // 금액 0원이 등록된 운임과 운임표에 항목 자체가 없는 경우를 구분한다.
    private Fare requireFare(Map<FareKey, Fare> prices, String type, String category) {
        Fare fare = prices.get(new FareKey(type, category));
        if (fare == null) {
            throw new ApiException(ErrorCode.FARE_NOT_AVAILABLE);
        }
        return fare;
    }

    // 서버 운임표에서 선택한 이동 방향의 활성 항목만 읽는다.
    private Map<FareKey, Fare> priceTable(Long from, Long to) {
        var result = new HashMap<FareKey, Fare>();
        for (Fare fare : fares.findByDeparturePortIdAndArrivalPortIdAndStatus(from, to, "ACTIVE")) {
            result.put(new FareKey(fare.getFareType(), fare.getCategory()), fare);
        }
        return result;
    }

    private ApiException unsupportedPolicy() {
        return new ApiException(ErrorCode.FARE_POLICY_UNAVAILABLE);
    }

    private ApiException invalidInput() {
        return new ApiException(ErrorCode.INVALID_INPUT, "견적 항차와 여객·차량 정보를 확인해 주세요.");
    }

    private ApiException notFound() {
        return new ApiException(ErrorCode.HTTP_404, "항차 또는 차량 모델을 찾을 수 없습니다.");
    }
}
