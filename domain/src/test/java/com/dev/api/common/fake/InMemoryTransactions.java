package com.dev.api.common.fake;

import com.dev.api.common.port.spi.TransactionPort;

import java.util.function.Supplier;

/**
 * Faux {@link TransactionPort} pour les tests unitaires : exécute le travail tel quel et compte les
 * transactions validées / annulées. Il n'annule <b>pas</b> les écritures des autres fakes : on vérifie
 * que le service ouvre bien une transaction ({@link #committed}, {@link #rolledBack}), pas l'annulation elle-même
 * (testée sur la vraie base dans infrastructure).
 */
public class InMemoryTransactions implements TransactionPort {

    public int committed;
    public int rolledBack;

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        try {
            T result = work.get();
            committed++;
            return result;
        } catch (RuntimeException e) {
            rolledBack++;
            throw e;
        }
    }
}
