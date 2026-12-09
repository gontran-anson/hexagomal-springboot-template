package com.dev.api.common.adapter.mail;

import com.dev.api.common.port.spi.MailPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

/** Choix du {@link MailPort} : {@code app.mail.driver} = {@code memory} (défaut) | {@code smtp}. */
@Configuration
public class MailConfiguration {

    @Bean
    @ConditionalOnProperty(name = "app.mail.driver", havingValue = "memory", matchIfMissing = true)
    InMemoryMailbox inMemoryMailbox() {
        return new InMemoryMailbox();
    }

    @Bean
    @ConditionalOnProperty(name = "app.mail.driver", havingValue = "smtp")
    MailPort smtpMailSender(JavaMailSender smtp, @Value("${app.mail.from}") String from) {
        return new SmtpMailSender(smtp, from);
    }
}
