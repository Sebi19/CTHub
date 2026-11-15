package org.cthub.backend.service.syncer.change;

import java.util.Objects;

/**
 * Pure rules for what counts as a date/location/status change on a competition (spec &sect;1.4). No
 * Spring, no side effects, no I/O: every method takes immutable {@link CompetitionSnapshot}s and
 * returns a value, which makes it trivial to unit test every rule in isolation. Team
 * registration/withdrawal diffs are trivial list diffs and are built directly by
 * {@code FlowApiPersister.syncTeams} instead of going through here.
 */
public final class CompetitionChangeDetector {

    /** Keep push titles/mails readable; matches the 200-char cap in spec &sect;2.1. */
    private static final int MAX_LOCATION_LENGTH = 200;

    private CompetitionChangeDetector() {
    }

    /**
     * {@code null -> date} is "announced", {@code date -> other date} (start or end) is "changed".
     * {@code date -> null} is ignored: Flow reports a missing date as {@code 1970-01-01}/empty, which
     * {@code FlowApiPersister} already normalizes to {@code null} before this ever runs.
     */
    public static CompetitionChangeSet.DateChange dateChange(CompetitionSnapshot before, CompetitionSnapshot after) {
        if (Objects.equals(before.date(), after.date()) && Objects.equals(before.endDate(), after.endDate())) {
            return null;
        }
        if (after.date() == null) {
            return null;
        }
        if (before.date() == null) {
            return new CompetitionChangeSet.DateChange(
                CompetitionChangeSet.DateChange.Kind.ANNOUNCED, null, null, after.date(), after.endDate());
        }
        return new CompetitionChangeSet.DateChange(
            CompetitionChangeSet.DateChange.Kind.CHANGED, before.date(), before.endDate(), after.date(), after.endDate());
    }

    /**
     * Compares already-normalized location text. {@code null/blank -> text} is "announced", otherwise
     * "changed"; a change to blank is not in the catalogue (spec &sect;1.4 only lists announced/changed).
     */
    public static CompetitionChangeSet.LocationChange locationChange(CompetitionSnapshot before, CompetitionSnapshot after) {
        if (Objects.equals(before.normalizedLocation(), after.normalizedLocation())) {
            return null;
        }
        if (after.normalizedLocation() == null) {
            return null;
        }
        CompetitionChangeSet.LocationChange.Kind kind = before.normalizedLocation() == null
            ? CompetitionChangeSet.LocationChange.Kind.ANNOUNCED
            : CompetitionChangeSet.LocationChange.Kind.CHANGED;
        return new CompetitionChangeSet.LocationChange(kind, truncate(after.normalizedLocation(), MAX_LOCATION_LENGTH));
    }

    /**
     * {@code true -> false} is REMOVED, {@code false -> true} is RELISTED, otherwise no change
     * (never counts as a new event, per spec &sect;1.4).
     */
    public static CompetitionChangeSet.Status statusChange(boolean activeBefore, boolean activeAfter) {
        if (activeBefore == activeAfter) {
            return null;
        }
        return activeAfter ? CompetitionChangeSet.Status.RELISTED : CompetitionChangeSet.Status.REMOVED;
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
