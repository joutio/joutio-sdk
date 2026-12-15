package com.joutio.axon.grpc;

import java.time.Duration;

/** Mesures du bus gRPC : messages envoyés à un pair, updates d'abonnement reçus. */
public interface BusMetrics {

    /** Issue d'un message envoyé à un pair. */
    enum Outcome {
        /** Réponse reçue, sans erreur. */
        SUCCESS,
        /** Réponse reçue : le handler a refusé ou échoué (refus métier compris). */
        FAILURE,
        /** Aucune réponse : pair injoignable, appel coupé. */
        ERROR,
        /** Aucune réponse dans le délai. */
        TIMEOUT
    }

    BusMetrics NONE = new BusMetrics() {
        @Override
        public void commandSent(String commandName, Outcome outcome, Duration duration) {
        }

        @Override
        public void querySent(String queryName, Outcome outcome, Duration duration) {
        }

        @Override
        public void updateReceived(String queryName) {
        }
    };

    /** Commande envoyée à un pair, de l'envoi à la réponse. */
    void commandSent(String commandName, Outcome outcome, Duration duration);

    /** Requête envoyée à un pair, de l'envoi à la réponse. */
    void querySent(String queryName, Outcome outcome, Duration duration);

    /** Update reçu par un abonnement ouvert par le pod. */
    void updateReceived(String queryName);
}
