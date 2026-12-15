package com.joutio.axon.grpc.membership;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Handlers servis par le pod local, annoncés à ses pairs par {@code Capabilities}.
 *
 * <p>Le connecteur de commandes et le bus de requêtes y inscrivent chaque handler qu'ils abonnent ; le routeur de
 * commandes y pose la charge du pod. Un nom est compté autant de fois qu'il est abonné, et n'est plus annoncé qu'au
 * retrait de son dernier handler. Chaque changement d'annonce prévient les écouteurs : la membership republie aussitôt
 * le membre local, sans attendre son prochain rafraîchissement.</p>
 */
public final class LocalCapabilities {

    private final Map<String, Integer> commandCounts = new HashMap<>();
    private final Map<String, Integer> queryCounts = new HashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Set<String> commandNames = Set.of();
    private volatile Set<String> queryNames = Set.of();
    private volatile int loadFactor;

    /** @param loadFactor charge relative du pod dans l'anneau des commandes ({@code load_factor} d'Axon) */
    public LocalCapabilities(int loadFactor) {
        this.loadFactor = loadFactor;
    }

    public int loadFactor() {
        return loadFactor;
    }

    public Set<String> commandNames() {
        return commandNames;
    }

    public Set<String> queryNames() {
        return queryNames;
    }

    public boolean handlesQuery(String queryName) {
        return queryNames.contains(queryName);
    }

    /** Inscrit un handler de commande ; le {@link Runnable} rendu le retire (une seule fois). */
    public Runnable addCommand(String commandName) {
        return add(commandCounts, commandName);
    }

    /** Inscrit un handler de requête ; le {@link Runnable} rendu le retire (une seule fois). */
    public Runnable addQuery(String queryName) {
        return add(queryCounts, queryName);
    }

    public void updateLoadFactor(int loadFactor) {
        if (this.loadFactor == loadFactor) {
            return;
        }
        this.loadFactor = loadFactor;
        notifyListeners();
    }

    /** Prévient {@code listener} à chaque changement des noms annoncés ou de la charge. */
    public void onChange(Runnable listener) {
        listeners.add(listener);
    }

    private Runnable add(Map<String, Integer> counts, String name) {
        boolean announced;
        synchronized (this) {
            announced = counts.merge(name, 1, Integer::sum) == 1;
            if (announced) {
                snapshot();
            }
        }
        if (announced) {
            notifyListeners();
        }
        AtomicBoolean removed = new AtomicBoolean();
        return () -> {
            if (removed.compareAndSet(false, true)) {
                remove(counts, name);
            }
        };
    }

    private void remove(Map<String, Integer> counts, String name) {
        boolean withdrawn;
        synchronized (this) {
            withdrawn = counts.computeIfPresent(name, (key, count) -> count > 1 ? count - 1 : null) == null;
            if (withdrawn) {
                snapshot();
            }
        }
        if (withdrawn) {
            notifyListeners();
        }
    }

    private void snapshot() {
        commandNames = Set.copyOf(commandCounts.keySet());
        queryNames = Set.copyOf(queryCounts.keySet());
    }

    private void notifyListeners() {
        listeners.forEach(Runnable::run);
    }
}
