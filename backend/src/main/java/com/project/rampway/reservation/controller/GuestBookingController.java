package com.project.rampway.reservation.controller;

import com.project.rampway.common.contact.PhoneNumbers;
import com.project.rampway.reservation.dto.GuestBookingDtos.Booking;
import com.project.rampway.reservation.dto.GuestBookingDtos.Created;
import com.project.rampway.reservation.dto.GuestBookingDtos.Detail;
import com.project.rampway.reservation.dto.GuestBookingDtos.Passenger;
import com.project.rampway.reservation.dto.GuestBookingDtos.Quote;
import com.project.rampway.reservation.dto.GuestBookingDtos.Vehicle;
import com.project.rampway.reservation.gateway.GuestSmsGateway;
import com.project.rampway.reservation.service.GuestReservations;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 비회원의 운임 견적과 예약 생성·상세 조회 API를 제공합니다. */
@RestController
@RequestMapping("/api")
public class GuestBookingController {
    private static final String AUTHORIZATION = "Authorization";
    private final GuestReservations reservations;
    private final GuestSmsGateway sms;

    GuestBookingController(GuestReservations reservations, GuestSmsGateway sms) {
        this.reservations = reservations;
        this.sms = sms;
    }

    @PostMapping("/reservations/quote")
    ResponseEntity<Quote> quote(@RequestHeader(value = AUTHORIZATION, required = false) String auth,
                                                 @RequestBody Booking input) {
        return response(HttpStatus.OK, reservations.quote(auth, input));
    }

    @PostMapping("/reservations")
    ResponseEntity<Created> create(@RequestHeader(value = AUTHORIZATION, required = false) String auth,
                                                     @RequestBody Booking input) {
        Created result = reservations.create(auth, input);
        sms.sendBookingNumber(PhoneNumbers.normalize(input.bookerPhone()),
                result.reservation().reservationNumber());
        return response(HttpStatus.CREATED, result);
    }

    @GetMapping("/reservations/{id}")
    ResponseEntity<Detail> detail(@RequestHeader(value = AUTHORIZATION, required = false) String auth,
                                                   @PathVariable("id") long id) {
        return response(HttpStatus.OK, reservations.detail(auth, id));
    }

    @GetMapping("/guest/reservations/me")
    ResponseEntity<Detail> currentReservation(@RequestHeader(value = AUTHORIZATION, required = false) String auth) {
        return response(HttpStatus.OK, reservations.currentReservation(auth));
    }

    @GetMapping("/reservations/{id}/passengers")
    ResponseEntity<List<Passenger>> passengers(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id) {
        return response(HttpStatus.OK, reservations.passengers(auth, id));
    }

    @GetMapping("/reservations/{id}/vehicles")
    ResponseEntity<List<Vehicle>> vehicles(
            @RequestHeader(value = AUTHORIZATION, required = false) String auth, @PathVariable("id") long id) {
        return response(HttpStatus.OK, reservations.vehicles(auth, id));
    }

    private static <T> ResponseEntity<T> response(HttpStatus status, T value) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(value);
    }
}
