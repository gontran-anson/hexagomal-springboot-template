package com.dev.api.common.port.spi;

import com.dev.api.common.model.Mail;

/**
 * Port SPI : envoyer un e-mail.
 *
 * Adaptateurs : {@code InMemoryMailbox} (garde les messages et les écrit dans le journal : développement et tests)
 * et {@code SmtpMailSender}. Choix par {@code app.mail.driver} ({@code memory} | {@code smtp}).
 * L'envoi est synchrone : une erreur SMTP remonte à l'appelant.
 */
public interface MailPort {

    void send(Mail mail);
}
