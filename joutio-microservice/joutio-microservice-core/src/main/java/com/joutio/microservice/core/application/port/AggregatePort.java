package com.joutio.microservice.core.application.port;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Un port secondaire qu'un handler de commande d'agrégat peut recevoir en paramètre (exception à l'ADR 0004, avenant du
 * 2026-12-09) : Axon l'injecte comme bean Spring. Il reste interne au service et synchrone (sa propre base, jamais un
 * autre service) : réservation d'une clé unique, lecture d'un read model du même service, comptage. Un agrégat ne le
 * garde jamais dans son état.
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface AggregatePort {
}
