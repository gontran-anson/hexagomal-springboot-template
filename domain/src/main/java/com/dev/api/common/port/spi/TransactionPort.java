package com.dev.api.common.port.spi;

import java.util.function.Supplier;

/**
 * Port SPI : exécuter plusieurs écritures comme <b>une seule</b> — toutes ou aucune.
 *
 * Chaque appel à un port de persistance est déjà atomique ; ce port sert quand un service en enchaîne plusieurs
 * et qu'un état à moitié écrit serait faux (débiter un compte sans créditer l'autre) :
 * <pre>{@code
 * return transactions.inTransaction(() -> {
 *     accounts.save(from.debit(amount));
 *     accounts.save(to.credit(amount));
 *     return transfers.save(new Transfer(...));
 * });
 * }</pre>
 *
 * Adaptateur fourni : {@code SpringTransactionAdapter} (transaction de la base de données). Ne couvre que la
 * base : un message publié ou un fichier écrit pendant la transaction n'est pas annulé avec elle.
 */
public interface TransactionPort {

    /**
     * Exécute {@code work} dans une transaction : validée s'il se termine normalement, annulée s'il lève une
     * exception (qui est relancée telle quelle). Appelé dans une transaction déjà ouverte : s'y joint.
     */
    <T> T inTransaction(Supplier<T> work);
}
