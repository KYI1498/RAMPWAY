package com.project.rampway.payment.gateway;

import com.project.rampway.guest.exception.GuestVerificationException;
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
import java.util.Objects;
import java.util.Set;

/** 결제사 주문 조회·승인·취소 요청과 재시도에 사용하는 키를 관리합니다. */
@Component
public class GuestPaymentGateway {
    private static final Set<String> TERMINAL_REJECTIONS = Set.of(
            "INVALID_PAYMENT_KEY", "NOT_FOUND_PAYMENT", "EXPIRED_PAYMENT", "REJECT_CARD_COMPANY");
    private static final Set<String> REFUND_REJECTIONS = Set.of(
            "REFUND_REJECTED", "INVALID_REFUND_ACCOUNT_INFO", "INVALID_REFUND_ACCOUNT_NUMBER",
            "INVALID_BANK", "FORBIDDEN_BANK_REFUND_REQUEST", "FAILED_CLOSED_ACCOUNT_REFUND",
            "NOT_CANCELABLE_AMOUNT", "NOT_PARTIAL_CANCELABLE_PAYMENT", "EXCEED_MAX_REFUND_DUE",
            "EXCEED_CANCEL_AMOUNT_DISCOUNT_AMOUNT", "NOT_ALLOWED_PARTIAL_REFUND",
            "NOT_CANCELABLE_PAYMENT_FOR_DORMANT_USER", "EXCEED_CANCEL_LIMIT");
    private final RestClient client;
    private final String secretKey;

    GuestPaymentGateway(@Value("${rampway.payment.base-url:https://api.tosspayments.com}") String baseUrl,
                        @Value("${rampway.payment.secret-key:}") String secretKey) {
        URI url = URI.create(baseUrl);
        String host = url.getHost();
        boolean toss = "https".equals(url.getScheme()) && "api.tosspayments.com".equalsIgnoreCase(host);
        boolean local = "http".equals(url.getScheme())
                && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host));
        if ((!toss && !local) || url.getUserInfo() != null || url.getQuery() != null || url.getFragment() != null) {
            throw new IllegalArgumentException("Invalid RampWay payment gateway base URL");
        }
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(8));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.secretKey = secretKey;
    }

    public void requireConfigured() {
        if (secretKey.isBlank()) {
            throw unavailable();
        }
    }

    public Receipt lookup(String orderId) {
        requireConfigured();
        try {
            return client.get().uri("/v1/payments/orders/{orderId}", orderId)
                    .headers(headers -> headers.setBasicAuth(secretKey, "")).retrieve().body(Receipt.class);
        } catch (HttpClientErrorException.NotFound ignored) {
            return null;
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    public Receipt confirm(String order, String key, long amount) {
        try {
            return client.post().uri("/v1/payments/confirm")
                    .headers(headers -> headers.setBasicAuth(secretKey, ""))
                    .header("Idempotency-Key", "confirm-" + order)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("orderId", order, "paymentKey", key, "amount", amount))
                    .retrieve().body(Receipt.class);
        } catch (HttpClientErrorException exception) {
            ProviderError details = exception.getResponseBodyAs(ProviderError.class);
            if (details != null && details.code() != null && TERMINAL_REJECTIONS.contains(details.code())) {
                throw new Rejected();
            }
            throw unavailable();
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    public RefundResult resolveRefund(String paymentKey, String order, long total, long amount,
                                      String reason, String key, OffsetDateTime reservedAt) {
        requireConfigured();
        Receipt receipt = lookupPayment(paymentKey);
        Reversal reversal = confirmedReversal(receipt, paymentKey, order, total, amount, reason);
        if (reversal != null) {
            return new RefundResult(reversal, "CANCELED".equals(receipt.status()));
        }
        // Stay within Toss's 15-day idempotency window even if the first call timed out.
        if (!matchesPayment(receipt, paymentKey, order, total) || reservedAt == null
                || !reservedAt.plusDays(15).isAfter(OffsetDateTime.now().plusMinutes(1))
                || "CANCELED".equals(receipt.status()) || hasCancellation(receipt, reason)) {
            throw unavailable();
        }
        boolean rejected = false;
        try {
            receipt = refund(paymentKey, key, amount, reason);
            reversal = confirmedReversal(receipt, paymentKey, order, total, amount, reason);
            if (reversal != null) {
                return new RefundResult(reversal, "CANCELED".equals(receipt.status()));
            }
        } catch (Rejected failure) {
            rejected = true;
        } catch (GuestVerificationException uncertain) {
            // The provider may have accepted the cancel before the response was lost.
        }
        receipt = lookupPayment(paymentKey);
        reversal = confirmedReversal(receipt, paymentKey, order, total, amount, reason);
        if (reversal != null) {
            return new RefundResult(reversal, "CANCELED".equals(receipt.status()));
        }
        if (rejected && matchesPayment(receipt, paymentKey, order, total) && !hasCancellation(receipt, reason)) {
            throw new Rejected();
        }
        throw unavailable();
    }

    public Receipt lookupPayment(String paymentKey) {
        requireConfigured();
        try {
            return client.get().uri("/v1/payments/{paymentKey}", paymentKey)
                    .headers(headers -> headers.setBasicAuth(secretKey, "")).retrieve().body(Receipt.class);
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    public RefundResult confirmedRefund(Receipt receipt, String paymentKey, String order, long total,
                                        long amount, String reason) {
        Reversal reversal = confirmedReversal(receipt, paymentKey, order, total, amount, reason);
        return reversal == null ? null : new RefundResult(reversal, "CANCELED".equals(receipt.status()));
    }

    private static boolean matchesPayment(Receipt receipt, String key, String order, long total) {
        return receipt != null && key.equals(receipt.paymentKey()) && order.equals(receipt.orderId())
                && Objects.equals(total, receipt.totalAmount());
    }

    private static boolean hasCancellation(Receipt receipt, String reason) {
        return receipt.cancels() != null && receipt.cancels().stream()
                .anyMatch(item -> item != null && reason.equals(item.cancelReason()));
    }

    private static Reversal confirmedReversal(Receipt receipt, String key, String order, long total,
                                              long amount, String reason) {
        if (!matchesPayment(receipt, key, order, total) || receipt.cancels() == null
                || !("CANCELED".equals(receipt.status()) || "PARTIAL_CANCELED".equals(receipt.status()))) {
            return null;
        }
        var matches = receipt.cancels().stream()
                .filter(item -> item != null && reason.equals(item.cancelReason()))
                .toList();
        if (matches.size() != 1) return null;
        var item = matches.getFirst();
        return "DONE".equals(item.cancelStatus()) && Objects.equals(amount, item.cancelAmount())
                && item.transactionKey() != null && !item.transactionKey().isBlank()
                && item.transactionKey().length() <= 64 && item.canceledAt() != null ? item : null;
    }

    private Receipt refund(String paymentKey, String idempotencyKey, long amount, String reason) {
        requireConfigured();
        try {
            return client.post().uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                    .headers(headers -> headers.setBasicAuth(secretKey, ""))
                    .header("Idempotency-Key", idempotencyKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("cancelAmount", amount, "cancelReason", reason))
                    .retrieve().body(Receipt.class);
        } catch (HttpClientErrorException exception) {
            ProviderError details;
            try {
                details = exception.getResponseBodyAs(ProviderError.class);
            } catch (RestClientException malformed) {
                throw unavailable();
            }
            if (details != null && details.code() != null && REFUND_REJECTIONS.contains(details.code())) {
                throw new Rejected();
            }
            throw unavailable();
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    public static GuestVerificationException unavailable() {
        return new GuestVerificationException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_PROVIDER_UNAVAILABLE",
                "The payment provider could not confirm the result. Retry the same operation.");
    }

    public record Receipt(String paymentKey, String orderId, String status, Long totalAmount, String method,
                   List<Reversal> cancels) {}
    public record Reversal(String transactionKey, String cancelReason, Long cancelAmount, String cancelStatus,
                           OffsetDateTime canceledAt) {}
    public record RefundResult(Reversal reversal, boolean fullyRefunded) {}

    public static String refundIdempotencyKey(long refundId) {
        return "rampway-refund-id-" + refundId;
    }
    record ProviderError(String code) {}
    public static class Rejected extends RuntimeException {}
}
