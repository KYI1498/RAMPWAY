package com.project.rampway.reservations.service;

import java.util.List;

public record BookingConfirmationMail(String email, List<String> reservationNumbers) {}
