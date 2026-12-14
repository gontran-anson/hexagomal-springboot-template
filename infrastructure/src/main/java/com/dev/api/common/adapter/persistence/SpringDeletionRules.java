package com.dev.api.common.adapter.persistence;

import com.dev.api.common.model.OnDelete;
import com.dev.api.common.port.spi.DeletionRulesPort;
import com.dev.api.common.port.spi.TransactionPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * {@link DeletionRulesPort} : les {@code @Bean OnDelete} du contexte, puis la suppression, en une transaction
 * (une cascade refusée plus loin annule tout). Les règles sont lues à l'appel : pas de cycle entre beans.
 */
@Component
public class SpringDeletionRules implements DeletionRulesPort {

    private final ObjectProvider<OnDelete> rules;
    private final TransactionPort transactions;

    public SpringDeletionRules(ObjectProvider<OnDelete> rules, TransactionPort transactions) {
        this.rules = rules;
        this.transactions = transactions;
    }

    @Override
    public void delete(String model, UUID id, Runnable deletion) {
        transactions.inTransaction(() -> {
            rules.orderedStream().filter(rule -> rule.model().equals(model)).forEach(rule -> rule.before().accept(id));
            deletion.run();
            return null;
        });
    }
}
