package com.project.rampway.payments.admin.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

// 현장 결제의 기존 승인 내역을 조회하거나 승인을 요청하고 결제사 통신 오류를 처리한다.
@Component
public class TossPaymentClient {
    private static final Set<String> TERMINAL_REJECTIONS =
            Set.of(
                    "INVALID_PAYMENT_KEY",
                    "NOT_FOUND_PAYMENT",
                    "EXPIRED_PAYMENT",
                    "REJECT_CARD_COMPANY");
    private final RestClient client;
    private final String secretKey;

    TossPaymentClient(
            @Value("${rampway.payment.base-url:https://api.tosspayments.com}") String baseUrl,
            @Value("${rampway.payment.secret-key:}") String secretKey) {
        URI url = URI.create(baseUrl);
        String host = url.getHost();
        boolean toss =
                "https".equals(url.getScheme()) && "api.tosspayments.com".equalsIgnoreCase(host);
        boolean local =
                "http".equals(url.getScheme())
                        && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host));
        if ((!toss && !local)
                || url.getUserInfo() != null
                || url.getQuery() != null
                || url.getFragment() != null) {
            throw new IllegalArgumentException("Invalid RampWay payment gateway base URL");
        }
        JdkClientHttpRequestFactory factory =
                new JdkClientHttpRequestFactory(
                        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(8));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.secretKey = secretKey;
    }

    // 현장 결제에 필요한 결제사 설정을 확인한다.
    public void requireConfigured() {
        if (secretKey.isBlank()) {
            throw unavailable();
        }
    }

    // DB 트랜잭션 밖에서 현장 결제 주문의 승인 내역을 조회한다.
    public Receipt lookup(String orderId) {
        requireConfigured();
        try {
            return client.get()
                    .uri("/v1/payments/orders/{orderId}", orderId)
                    .headers(headers -> headers.setBasicAuth(secretKey, ""))
                    .retrieve()
                    .body(Receipt.class);
        } catch (HttpClientErrorException.NotFound ignored) {
            return null;
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    // 결제사에 현장 주문·결제 키·서버 계산 금액으로 승인을 요청한다.
    public Receipt confirm(String order, String key, long amount) {
        try {
            return client.post()
                    .uri("/v1/payments/confirm")
                    .headers(headers -> headers.setBasicAuth(secretKey, ""))
                    .header("Idempotency-Key", "confirm-" + order)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("orderId", order, "paymentKey", key, "amount", amount))
                    .retrieve()
                    .body(Receipt.class);
        } catch (HttpClientErrorException exception) {
            ProviderError details = exception.getResponseBodyAs(ProviderError.class);
            if (details != null
                    && details.code() != null
                    && TERMINAL_REJECTIONS.contains(details.code())) {
                throw new Rejected();
            }
            throw unavailable();
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    public static PaymentException unavailable() {
        return new PaymentException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "PAYMENT_PROVIDER_UNAVAILABLE",
                "The payment provider could not confirm the result. Retry the same operation.");
    }

    public record Receipt(
            String paymentKey,
            String orderId,
            String status,
            Long totalAmount,
            String method,
            List<Reversal> cancels,
            OffsetDateTime approvedAt) {}

    public record Reversal(
            String transactionKey,
            String cancelReason,
            Long cancelAmount,
            String cancelStatus,
            OffsetDateTime canceledAt) {}

    private record ProviderError(String code, String message) {}

    public static class Rejected extends RuntimeException {}
}
