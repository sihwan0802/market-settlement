package com.sihwan.market.auth;

import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

/**
 * 메일 발송. app.mail.host가 비어 있으면(로컬·테스트) 보내지 않고 내용을 로그로만 남긴다.
 * 발송이 실패해도 호출한 쪽(가입 등)은 실패시키지 않는다.
 */
@Component
public class AuthMailer {

    private static final Logger log = LoggerFactory.getLogger(AuthMailer.class);

    private final JavaMailSenderImpl sender;
    private final String from;

    public AuthMailer(@Value("${app.mail.host:}") String host, @Value("${app.mail.port:587}") int port,
                      @Value("${app.mail.username:}") String username, @Value("${app.mail.password:}") String password,
                      @Value("${app.mail.from:}") String from) {
        this.from = from.isBlank() ? username : from;
        if (host.isBlank()) {
            this.sender = null;
            return;
        }
        this.sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(port);
        sender.setUsername(username);
        sender.setPassword(password);
        Properties props = sender.getJavaMailProperties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.connectiontimeout", "5000");
        props.put("mail.smtp.timeout", "5000");
        props.put("mail.smtp.writetimeout", "5000");
    }

    public void send(String to, String subject, String body) {
        if (sender == null) {
            log.info("메일 설정이 없어 발송하지 않음. to={} subject={}\n{}", to, subject, body);
            return;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(to);
            message.setSubject(subject);
            message.setText(body);
            sender.send(message);
        } catch (RuntimeException e) {
            log.warn("메일 발송 실패 to={}: {}", to, e.getMessage());
        }
    }
}
