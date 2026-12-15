package com.project.rampway.payment.controller;

import com.project.rampway.payment.service.RefundReviewService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;

/** 토스 웹훅의 서명을 확인한 뒤 진행 중인 환불의 결과를 다시 조회합니다. */
@RestController
public class TossRefundWebhookController {
    private static final Duration SIGNATURE_WINDOW = Duration.ofMinutes(5);
    private final RefundReviewService refunds;
    private final ObjectMapper json;
    private final String securityKey;

    TossRefundWebhookController(RefundReviewService refunds, ObjectMapper json,
                                @Value("${TOSS_WEBHOOK_SECURITY_KEY:}") String securityKey) {
        this.refunds = refunds;
        this.json = json;
        this.securityKey = securityKey;
    }

    @PostMapping("/api/payments/webhooks/toss")
    public ResponseEntity<Void> webhook(@RequestBody byte[] body,
            @RequestHeader("tosspayments-webhook-transmission-time") String sentAt,
            @RequestHeader("tosspayments-webhook-signature") String signatures) {
        verify(body, sentAt, signatures);
        var event = json.readTree(body);
        var data = event.path("data");
        switch (event.path("eventType").asString("")) {
            case "PAYMENT_STATUS_CHANGED" -> {
                String status = data.path("status").asString("");
                String paymentKey = data.path("paymentKey").asString("");
                if (("CANCELED".equals(status) || "PARTIAL_CANCELED".equals(status))
                        && !paymentKey.isBlank() && paymentKey.length() <= 255) {
                    refunds.reconcileTossPayment(paymentKey);
                }
            }
            case "CANCEL_STATUS_CHANGED" -> {
                String reason = data.path("cancelReason").asString("");
                String key = data.path("transactionKey").asString("");
                if (!reason.isBlank() && reason.length() <= 200 && !key.isBlank() && key.length() <= 64) {
                    refunds.reconcileCancellationWebhook(reason, key);
                }
            }
            default -> { }
        }
        return ResponseEntity.ok().build();
    }

    private void verify(byte[] body, String sentAt, String signatures) {
        if (securityKey.isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        try {
            if (Duration.between(Instant.parse(sentAt), Instant.now()).abs().compareTo(SIGNATURE_WINDOW) <= 0) {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(securityKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                mac.update(body);
                byte[] expected = mac.doFinal((":" + sentAt).getBytes(StandardCharsets.UTF_8));
                for (String entry : signatures.split(",")) {
                    String signature = entry.strip();
                    if (!signature.startsWith("v1:")) continue;
                    try {
                        if (MessageDigest.isEqual(expected, Base64.getDecoder().decode(signature.substring(3)))) return;
                    } catch (IllegalArgumentException malformed) {
                        // During key rotation, another signature can still be valid.
                    }
                }
            }
        } catch (DateTimeParseException invalidTime) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", unavailable);
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
}
