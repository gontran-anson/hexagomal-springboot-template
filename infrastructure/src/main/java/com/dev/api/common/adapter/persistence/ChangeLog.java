package com.dev.api.common.adapter.persistence;

import com.dev.api.common.model.Uuids;
import jakarta.persistence.Table;
import org.hibernate.StatelessSession;
import org.hibernate.engine.spi.SharedSessionContractImplementor;
import org.hibernate.collection.spi.PersistentCollection;
import org.hibernate.event.spi.PostCollectionUpdateEvent;
import org.hibernate.event.spi.PostCollectionUpdateEventListener;
import org.hibernate.event.spi.PostDeleteEvent;
import org.hibernate.event.spi.PostDeleteEventListener;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.persister.entity.EntityPersister;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.AuditorAware;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Journal des modifications : pour une entité {@link Journaled}, chaque écriture ajoute une ligne à {@code change_log},
 * <b>dans la même transaction</b> (annulée avec elle) : quoi ({@code entity}, {@code entity_id}), quelle opération
 * ({@code CREATE}, {@code UPDATE}, {@code DELETE}), par qui (l'auteur d'{@link AuditableEntity}), quand, et les champs
 * changés en JSON : {@code {"name": ["avant", "après"]}} (création : {@code {"name": "valeur"}}).
 *
 * Les colonnes techniques (dates, auteurs, version) n'y figurent pas ; une collection modifiée (rôles d'un profil…)
 * a sa propre ligne {@code UPDATE}. Le journal ne s'efface pas avec la donnée. Branché sur Hibernate par
 * {@code DatabaseConfiguration} (launcher).
 */
@Component
public class ChangeLog implements PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener,
        PostCollectionUpdateEventListener {

    private static final Set<String> TECHNICAL = Set.of("createdAt", "updatedAt", "createdBy", "updatedBy", "version");

    private final ObjectProvider<AuditorAware<String>> auditor;
    private final JsonMapper json;

    public ChangeLog(ObjectProvider<AuditorAware<String>> auditor, JsonMapper json) {
        this.auditor = auditor;
        this.json = json;
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        if (!journaled(event.getPersister().getMappedClass())) return;
        Map<String, Object> changes = new LinkedHashMap<>();
        String[] names = event.getPersister().getPropertyNames();
        for (int i = 0; i < names.length; i++) {
            if (!TECHNICAL.contains(names[i]) && event.getState()[i] != null) changes.put(names[i], plain(event.getState()[i]));
        }
        write(event.getSession(), event.getPersister().getMappedClass(), event.getId(), "CREATE", changes);
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        if (!journaled(event.getPersister().getMappedClass())) return;
        Map<String, Object> changes = new LinkedHashMap<>();
        String[] names = event.getPersister().getPropertyNames();
        Object[] before = event.getOldState();
        for (int i = 0; i < names.length; i++) {
            if (TECHNICAL.contains(names[i]) || event.getState()[i] instanceof Collection<?> || event.getState()[i] instanceof Map<?, ?>) {
                continue;   // collections : onPostUpdateCollection
            }
            Object old = before == null ? null : plain(before[i]);
            Object now = plain(event.getState()[i]);
            if (!Objects.equals(old, now)) changes.put(names[i], new Object[]{old, now});
        }
        if (!changes.isEmpty()) write(event.getSession(), event.getPersister().getMappedClass(), event.getId(), "UPDATE", changes);
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        Class<?> type = event.getPersister().getMappedClass();
        if (journaled(type)) write(event.getSession(), type, event.getId(), "DELETE", Map.of());
    }

    @Override
    public void onPostUpdateCollection(PostCollectionUpdateEvent event) {
        Object owner = event.getAffectedOwnerOrNull();
        if (owner == null || !journaled(owner.getClass())) return;
        PersistentCollection<?> collection = event.getCollection();
        String role = collection.getRole();
        Object old = collection.getStoredSnapshot() instanceof Map<?, ?> snapshot
                ? plain(collection instanceof Map<?, ?> ? snapshot : snapshot.keySet()) : null;
        Object now = plain(collection);
        if (!Objects.equals(old, now)) {
            write(event.getSession(), owner.getClass(), event.getAffectedOwnerIdOrNull(), "UPDATE",
                    Map.of(role.substring(role.lastIndexOf('.') + 1), new Object[]{old, now}));
        }
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    private static boolean journaled(Class<?> type) {
        return type.isAnnotationPresent(Journaled.class);
    }

    /** Collections Hibernate → listes simples, triées pour comparer deux états. */
    private static Object plain(Object value) {
        if (value instanceof Collection<?> c) {
            List<String> items = new ArrayList<>(c.stream().map(String::valueOf).toList());
            items.sort(null);
            return items;
        }
        if (value instanceof Map<?, ?> m) return new java.util.TreeMap<>(m.entrySet().stream()
                .collect(java.util.stream.Collectors.toMap(e -> String.valueOf(e.getKey()), e -> String.valueOf(e.getValue()))));
        return value;
    }

    /** Sur la connexion de la session : même transaction, sans toucher à la session en cours d'écriture. */
    private void write(SharedSessionContractImplementor session, Class<?> type, Object id, String action,
                       Map<String, Object> changes) {
        Table table = type.getAnnotation(Table.class);
        String entity = table != null ? table.name() : type.getSimpleName();
        AuditorAware<String> authors = auditor.getIfAvailable();
        String by = authors == null ? null : authors.getCurrentAuditor().orElse(null);
        ChangeLogEntity entry = new ChangeLogEntity(Uuids.v7(), entity, String.valueOf(id), action,
                changes.isEmpty() ? null : json.writeValueAsString(changes), by, Instant.now());
        try (StatelessSession journal = session.getFactory().withStatelessOptions()
                .connection(session.getJdbcCoordinator().getLogicalConnection().getPhysicalConnection())
                .openStatelessSession()) {
            journal.insert(entry);
        }
    }
}
