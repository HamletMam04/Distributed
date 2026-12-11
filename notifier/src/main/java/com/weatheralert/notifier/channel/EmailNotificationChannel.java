package com.weatheralert.notifier.channel;

import com.weatheralert.common.message.ChannelType;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Plain-text e-mail over SMTP. In Docker Compose the SMTP server is Mailpit: a real SMTP server that keeps
 * every message in a web UI (http://localhost:8025) instead of delivering it, so nothing leaves the machine
 * (ADR-10).
 */
public class EmailNotificationChannel implements NotificationChannel {

    private final JavaMailSender mailSender;
    private final String from;
    private final String to;

    public EmailNotificationChannel(JavaMailSender mailSender, String from, String to) {
        this.mailSender = mailSender;
        this.from = from;
        this.to = to;
    }

    @Override
    public ChannelType type() {
        return ChannelType.EMAIL;
    }

    @Override
    public void send(NotificationContent content) {
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(from);
        mail.setTo(to);
        mail.setSubject(content.subject());
        mail.setText(content.body());
        try {
            mailSender.send(mail);
        } catch (MailException e) {
            throw new NotificationDeliveryException("E-mail to " + to + " failed: " + e.getMessage(), e);
        }
    }

    String to() {
        return to;
    }
}
