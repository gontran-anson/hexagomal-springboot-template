package com.dev.api.common.adapter.mail;

import com.dev.api.common.model.Mail;
import com.dev.api.common.port.spi.MailPort;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/** Driver {@code smtp} : envoi par le serveur de {@code spring.mail.*}, expéditeur {@code app.mail.from}. */
public final class SmtpMailSender implements MailPort {

    private final JavaMailSender smtp;
    private final String from;

    public SmtpMailSender(JavaMailSender smtp, String from) {
        this.smtp = smtp;
        this.from = from;
    }

    @Override
    public void send(Mail mail) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(mail.to());
        message.setSubject(mail.subject());
        message.setText(mail.text());
        smtp.send(message);
    }
}
