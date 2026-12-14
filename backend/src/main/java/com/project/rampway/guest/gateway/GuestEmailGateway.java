package com.project.rampway.guest.gateway;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 비회원 이메일 인증번호를 SMTP로 전송합니다. */
@Component
public class GuestEmailGateway {
    private final ObjectProvider<JavaMailSender> senderProvider;
    private final String host;
    private final String from;

    GuestEmailGateway(ObjectProvider<JavaMailSender> senderProvider,
                      @Value("${spring.mail.host:}") String host,
                      @Value("${rampway.guest.email-from:}") String from) {
        this.senderProvider = senderProvider;
        this.host = host;
        this.from = from;
    }

    public boolean sendCode(String email, String code) {
        if (!StringUtils.hasText(host) || !StringUtils.hasText(from)) {
            return false;
        }
        JavaMailSender sender = senderProvider.getIfAvailable();
        if (sender == null) {
            return false;
        }
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("[RampWay] 이메일 인증번호");
        message.setText("인증번호는 " + code + "입니다. 5분 이내에 입력해 주세요.");
        try {
            sender.send(message);
            return true;
        } catch (MailException exception) {
            return false;
        }
    }
}
