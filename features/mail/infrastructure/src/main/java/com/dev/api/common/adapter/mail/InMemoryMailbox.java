package com.dev.api.common.adapter.mail;

import com.dev.api.common.model.Mail;
import com.dev.api.common.port.spi.MailPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Driver {@code memory} : rien ne part. Chaque e-mail est gardé (les tests le relisent) et écrit dans le journal,
 * liens compris : en développement, on clique le lien de vérification depuis la console. Jamais en production.
 */
public final class InMemoryMailbox implements MailPort {

    private static final Logger log = LoggerFactory.getLogger(InMemoryMailbox.class);
    private static final int KEPT = 1000;

    private final List<Mail> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(Mail mail) {
        log.info("E-mail (non envoyé, app.mail.driver=memory) à {} : {}\n{}", mail.to(), mail.subject(), mail.text());
        sent.add(mail);
        if (sent.size() > KEPT) sent.remove(0);
    }

    public List<Mail> sent() {
        return List.copyOf(sent);
    }

    /** Le dernier e-mail reçu par {@code to}. */
    public Optional<Mail> lastTo(String to) {
        for (int i = sent.size() - 1; i >= 0; i--) {
            if (sent.get(i).to().equalsIgnoreCase(to)) return Optional.of(sent.get(i));
        }
        return Optional.empty();
    }
}
