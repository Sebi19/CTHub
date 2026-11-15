package org.cthub.backend.service.syncer.change;

import org.cthub.backend.model.Competition;

import java.time.LocalDate;
import java.util.Arrays;

/**
 * Minimal view of a {@link Competition} taken <em>before</em> {@code
 * FlowApiPersister.upsertEventAndTeams} mutates it, so {@link CompetitionChangeDetector} can diff old
 * vs. new without touching managed entity state (spec &sect;1.4).
 */
public record CompetitionSnapshot(boolean active, LocalDate date, LocalDate endDate, String normalizedLocation) {

    public static CompetitionSnapshot of(Competition competition) {
        return new CompetitionSnapshot(
            competition.isActive(), competition.getDate(), competition.getEndDate(),
            normalizeLocation(competition.getLocation()));
    }

    /**
     * Trims each line, drops empty lines, collapses inner whitespace; {@code null}/blank-only input
     * normalizes to {@code null} so it compares equal regardless of how "nothing" was represented.
     */
    public static String normalizeLocation(String raw) {
        if (raw == null) {
            return null;
        }
        String normalized = Arrays.stream(raw.split("\n"))
            .map(line -> line.strip().replaceAll("\\s+", " "))
            .filter(line -> !line.isEmpty())
            .reduce((a, b) -> a + "\n" + b)
            .orElse("");
        return normalized.isEmpty() ? null : normalized;
    }
}
