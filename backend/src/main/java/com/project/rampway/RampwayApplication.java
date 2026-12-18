package com.project.rampway;

<<<<<<< HEAD
import com.project.rampway.reservations.service.ReservationLoadProperties;
import com.project.rampway.vehicles.service.BookingVehicleLookupProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableScheduling;

// RampWay 애플리케이션 및 생성·수정 시각 감사 설정
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties({ReservationLoadProperties.class, BookingVehicleLookupProperties.class})
@EnableJpaAuditing(modifyOnCreate = false)
public class RampwayApplication {
    // 내장 서버와 Spring 컨테이너를 시작한다.
=======
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Rampway 백엔드의 Spring Boot 진입점입니다. */
@SpringBootApplication
public class RampwayApplication {

>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
    public static void main(String[] args) {
        SpringApplication.run(RampwayApplication.class, args);
    }
}
