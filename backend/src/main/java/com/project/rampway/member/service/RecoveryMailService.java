package com.project.rampway.member.service;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** 아이디 찾기와 비밀번호 재설정 메일 발송 작업을 처리합니다. */
@Service
public class RecoveryMailService {

    private static final Logger LOGGER = LoggerFactory.getLogger(RecoveryMailService.class);

    private final AccountRecoveryService recovery;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final String senderAddress;
    private final String resetPageUrl;
    private final ThreadPoolExecutor queue =
            new ThreadPoolExecutor(1, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64));

    public RecoveryMailService(AccountRecoveryService recovery, ObjectProvider<JavaMailSender> mailSender,
                               @Value("${rampway.recovery.mail-from:}") String senderAddress,
                               @Value("${rampway.recovery.reset-page-url:${app.frontend-url}/reset-password}")
                               String resetPageUrl) {
        this.recovery = recovery;
        this.mailSender = mailSender;
        this.senderAddress = senderAddress;
        this.resetPageUrl = resetPageUrl;
    }

    public void requestLoginId(String email) {
        submit(sender -> recovery.prepareLoginIdMail(email).ifPresent(delivery ->
                send(sender, delivery.email(), "[Rampway] 아이디 확인",
                        "가입한 아이디는 " + delivery.value() + "입니다.")));
    }

    public void requestPasswordReset(String email) {
        submit(sender -> recovery.preparePasswordMail(email).ifPresent(delivery ->
                send(sender, delivery.email(), "[Rampway] 비밀번호 재설정",
                        "아래 링크는 20분 동안 한 번만 사용할 수 있습니다.\n\n"
                                + resetPageUrl + "#token=" + delivery.value())));
    }

    private void submit(java.util.function.Consumer<JavaMailSender> job) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null || senderAddress.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "메일 서비스가 준비되지 않았습니다.");
        }
        try {
            queue.execute(() -> {
                try {
                    job.accept(sender);
                } catch (RuntimeException exception) {
                    LOGGER.warn("Account recovery email processing failed ({})", exception.getClass().getSimpleName());
                }
            });
        } catch (RejectedExecutionException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "잠시 후 다시 요청해 주세요.");
        }
    }

    private void send(JavaMailSender sender, String to, String subject, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(senderAddress);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        sender.send(message);
    }

    @PreDestroy
    void stop() {
        queue.shutdownNow();
    }
}
