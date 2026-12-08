package com.dev.api.common.adapter.persistence;

import com.dev.api.common.port.spi.TransactionPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/** {@link TransactionPort} sur le gestionnaire de transactions de Spring (celui de JPA / de la base). */
@Component
public class SpringTransactionAdapter implements TransactionPort {

    private final TransactionTemplate template;

    public SpringTransactionAdapter(PlatformTransactionManager transactions) {
        this.template = new TransactionTemplate(transactions);   // REQUIRED : rejoint une transaction en cours
    }

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        return template.execute(status -> work.get());
    }
}
