package com.joutio.axon.console;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Lecture du token store partagé ({@code token_entry}) : qui tient chaque segment et depuis quand le claim a été
 * renouvelé. Toutes les répliques d'un service voient les mêmes lignes ; la console les rapproche des instances par
 * {@link #localOwner()}.
 */
public class TokenClaims {

    private static final String QUERY =
            "select processor_name, segment, owner, timestamp from token_entry order by processor_name, segment";

    private final ObjectProvider<DataSource> dataSource;

    public TokenClaims(ObjectProvider<DataSource> dataSource) {
        this.dataSource = dataSource;
    }

    /** Identifiant de ce pod dans la colonne {@code owner} (nœud par défaut des token stores d'Axon). */
    public static String localOwner() {
        return ManagementFactory.getRuntimeMXBean().getName();
    }

    /** Claims de tous les processors, par nom de processor ; vide sans base. */
    public Map<String, List<ConsoleSnapshot.ClaimSnapshot>> claims() {
        DataSource source = dataSource.getIfAvailable();
        if (source == null) {
            return Map.of();
        }
        return new JdbcTemplate(source).query(QUERY, (row, index) -> Map.entry(
                        row.getString("processor_name"),
                        new ConsoleSnapshot.ClaimSnapshot(
                                row.getInt("segment"),
                                row.getString("owner"),
                                instant(row.getString("timestamp")))))
                .stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    private static Instant instant(String value) {
        try {
            return value == null ? null : Instant.parse(value);
        } catch (DateTimeParseException exception) {
            return null;
        }
    }
}
