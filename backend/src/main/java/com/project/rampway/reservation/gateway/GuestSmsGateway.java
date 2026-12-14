package com.project.rampway.reservation.gateway;


import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

/** SMS 설정이 있으면 생성된 비회원 예약번호를 연락처로 전송합니다. */
@Component
public class GuestSmsGateway {
    private final RestClient client;
    private final String url;
    private final String token;

    GuestSmsGateway(@Value("${rampway.guest.sms-url:}") String url,
                    @Value("${rampway.guest.sms-token:}") String token) {
        this.url = url;
        this.token = token;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    public boolean sendCode(String phoneNumber, String code) {
        return send(phoneNumber, "[RampWay] 인증번호 " + code + " (5분 이내 입력)");
    }

    public boolean sendBookingNumber(String phoneNumber, String reservationNumber) {
        return send(phoneNumber, "[RampWay] 예약번호 " + reservationNumber);
    }

    private boolean send(String phoneNumber, String message) {
        if (url.isBlank()) {
            return false;
        }
        try {
            URI endpoint = URI.create(url);
            boolean secure = "https".equalsIgnoreCase(endpoint.getScheme());
            boolean local = "http".equalsIgnoreCase(endpoint.getScheme())
                    && ("localhost".equalsIgnoreCase(endpoint.getHost()) || "127.0.0.1".equals(endpoint.getHost()));
            if ((!secure && !local) || endpoint.getHost() == null || endpoint.getUserInfo() != null) {
                return false;
            }
            return client.post().uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> {
                        if (!token.isBlank()) {
                            headers.setBearerAuth(token);
                        }
                    })
                    .body(Map.of("phoneNumber", phoneNumber, "message", message))
                    .retrieve().toBodilessEntity().getStatusCode().is2xxSuccessful();
        } catch (RestClientException | IllegalArgumentException exception) {
            return false;
        }
    }
}
