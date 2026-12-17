package com.project.rampway.auth.service;

import com.project.rampway.reservations.service.BookingConfirmationMail;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

// 인증 요청이 커밋된 경우에만 SMTP 발송을 시도한다.
@Slf4j
@Component
public class AuthMailSender {
    private final JavaMailSender mail;
    private final String sender;

    public AuthMailSender(JavaMailSender mail, @Value("${rampway.security.mail-from}") String sender) {
        this.mail = mail;
        this.sender = sender;
    }

    // 인증번호와 이메일 주소는 운영 로그에 남기지 않는다.
    @Async("authMailExecutor")
    @TransactionalEventListener
    public void send(AuthMail event) {
        sendMessage(event.email(), event.subject(), event.body());
    }

    @Async("authMailExecutor")
    @TransactionalEventListener
    public void sendBookingConfirmation(BookingConfirmationMail event) {
        sendMessage(event.email(), "[RampWay] 예매가 확정됐어요",
                "결제가 완료되어 예매가 확정됐어요.\n\n예매번호\n"
                        + String.join("\n", event.reservationNumbers())
                        + "\n\nRampWay의 예매 조회 및 취소 화면에서 내역을 확인할 수 있어요.");
    }

    private void sendMessage(String email, String subject, String body) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(sender);
        message.setTo(email);
        message.setSubject(subject);
        message.setText(body);
        try {
            mail.send(message);
        } catch (MailException exception) {
            log.warn("메일 발송 실패: {}", exception.getClass().getSimpleName());
        }
    }
}

// 발송 대상과 본문은 내부 이벤트로만 전달한다.
record AuthMail(String email, String subject, String body) {}
