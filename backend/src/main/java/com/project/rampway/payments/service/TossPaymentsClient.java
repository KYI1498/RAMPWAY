package com.project.rampway.payments.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.payments.dto.PaymentDtos;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// 토스 승인과 결제 조회를 담당하며 원본 오류 응답이나 인증 키를 고객에게 노출하지 않는다.
@Component
public class TossPaymentsClient {
    private static final Set<String> REJECTED = Set.of(
            "INVALID_PAYMENT_KEY", "NOT_FOUND_PAYMENT", "EXPIRED_PAYMENT",
            "REJECT_CARD_PAYMENT", "REJECT_CARD_COMPANY", "BELOW_MINIMUM_AMOUNT");
    private static final Set<String> ALREADY_PROCESSED = Set.of("ALREADY_PROCESSED_PAYMENT", "ALREADY_COMPLETED_PAYMENT");

    private final RestClient client;
    private final ObjectMapper mapper;
    private final String secret;

    public TossPaymentsClient(ObjectMapper mapper, @Value("${rampway.payments.toss-secret-key:}") String secret) {
        this.mapper = mapper;
        this.secret = secret;
        // 외부 응답이 지연될 때 예약 및 결제 잠금을 오래 잡지 않도록 연결과 읽기에 제한을 둔다.
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().baseUrl("https://api.tosspayments.com")
                .requestFactory(factory).build();
    }

    // 설정 누락 상태에서 승인 대기 기록을 남기지 않도록 호출 전에 확인한다.
    public void requireConfigured() {
        if (secret.isBlank()) {
            throw new ApiException(ErrorCode.PAYMENT_PROVIDER_UNAVAILABLE);
        }
    }

    public Result confirm(PaymentDtos.Confirm request, boolean retry, boolean allowNewApproval) {
        try {
            // 앞선 승인 결과가 유실됐을 수 있으므로 재시도에서는 토스의 현재 결제 상태를 먼저 조회한다.
            if (retry) {
                Receipt existing = lookup(request.paymentKey());
                if (existing != null && !"READY".equals(existing.status()) && !"IN_PROGRESS".equals(existing.status())) {
                    return new Result(existing, null);
                }
            }
            // 예약 기한이 지났으면 기존 결과만 확인하고 새 승인을 요청하지 않는다.
            if (!allowNewApproval) {
                return new Result(null, null);
            }
            Receipt receipt = client.post().uri("/v1/payments/confirm")
                    .headers(headers -> headers.setBasicAuth(secret, ""))
                    .header("Idempotency-Key", "rampway-confirm-" + request.orderId())
                    .body(request).retrieve().body(Receipt.class);
            return new Result(receipt, null);
        } catch (RestClientResponseException exception) {
            String code = providerCode(exception);
            if (ALREADY_PROCESSED.contains(code)) {
                return new Result(lookup(request.paymentKey()), null);
            }
            if (exception.getStatusCode().is4xxClientError() && REJECTED.contains(code)) {
                return new Result(null, code);
            }
            throw unavailable();
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    // 아직 조회할 거래가 없는 404만 승인 재시도를 허용한다.
    private Receipt lookup(String paymentKey) {
        try {
            return client.get().uri("/v1/payments/{paymentKey}", paymentKey)
                    .headers(headers -> headers.setBasicAuth(secret, ""))
                    .retrieve().body(Receipt.class);
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404 && "NOT_FOUND_PAYMENT".equals(providerCode(exception))) {
                return null;
            }
            throw unavailable();
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    private String providerCode(RestClientResponseException exception) {
        try {
            JsonNode body = mapper.readTree(exception.getResponseBodyAsByteArray());
            return body.path("code").asString("");
        } catch (tools.jackson.core.JacksonException ignored) {
            return "";
        }
    }

    private ApiException unavailable() {
        return new ApiException(ErrorCode.PAYMENT_PROVIDER_BAD_GATEWAY);
    }

    // 승인 응답과 조회 응답에서 대조에 필요한 필드만 받는다.
    public record Receipt(String paymentKey, String orderId, Long totalAmount, String currency,
                          String status, OffsetDateTime approvedAt, String method) {}

    // 실패가 확정된 경우에만 실패 코드를 반환한다.
    public record Result(Receipt receipt, String rejectionCode) {}
}
