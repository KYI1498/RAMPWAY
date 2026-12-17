package com.project.rampway.payments.admin.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.time.Duration;
import java.net.http.HttpClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import com.project.rampway.common.exception.AdminRequestException;
import org.springframework.http.HttpStatus;

// 외부 결제사 호출은 DB 트랜잭션 밖에서 수행한다. 기본 주소는 공식 Toss 서버로 고정한다.
@Component
public class AdminRefundGateway {
    private final RestClient client;
    private final String secret;
    @org.springframework.beans.factory.annotation.Autowired
    public AdminRefundGateway(@Value("${rampway.payments.toss-secret-key:}") String secret) {
        this(secret, builder());
    }
    AdminRefundGateway(String secret, RestClient.Builder builder) {
        this.secret=secret;
        this.client=builder.baseUrl("https://api.tosspayments.com").build();
    }
    private static RestClient.Builder builder() {
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(8));
        return RestClient.builder().requestFactory(factory);
    }
    public void requireConfigured() {
        if(secret.isBlank()) throw unavailable();
    }
    public Receipt lookup(String paymentKey) {
        requireConfigured();
        try {
            return client.get().uri("/v1/payments/{key}",paymentKey).headers(h->h.setBasicAuth(secret,"")).retrieve().body(Receipt.class);
        } catch(RestClientException ex) { throw unavailable(); }
    }
    public Receipt cancel(String paymentKey,long refundId,long amount,String reason) {
        requireConfigured();
        try {
            return client.post().uri("/v1/payments/{key}/cancel",paymentKey)
                    .headers(h->h.setBasicAuth(secret,""))
                    .header("Idempotency-Key","rampway-refund-"+java.util.UUID.nameUUIDFromBytes((paymentKey+":"+refundId).getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("cancelAmount",amount,"cancelReason",reason))
                    .retrieve().body(Receipt.class);
        } catch(RestClientResponseException ex) {
            // 모든 HTTP 오류는 결과 재조회 대상으로 남긴다. 결제사 4xx만으로 환불 실패를 확정하지 않는다.
            throw unavailable();
        } catch(RestClientException ex) { throw unavailable(); }
    }
    public static AdminRequestException unavailable() {
        return new AdminRequestException(HttpStatus.SERVICE_UNAVAILABLE,"REFUND_RESULT_UNCONFIRMED","결제사 결과를 확인할 수 없습니다. 같은 환불 ID로 재확인해 주세요.");
    }
    public record Receipt(String paymentKey,String orderId,Long totalAmount,String currency,String status,List<Cancel> cancels) {}
    public record Cancel(String transactionKey,Long cancelAmount,String cancelReason,String cancelStatus,OffsetDateTime canceledAt) {}
}