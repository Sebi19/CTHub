package org.cthub.backend.service.syncer.change;

import java.time.LocalDate;
import java.util.List;

/**
 * Everything that changed about one competition in a single sync run (spec &sect;1.4/&sect;1.5).
 * {@link org.cthub.backend.service.syncer.FlowApiPersister} builds exactly one of these per call to
 * {@code upsertEventAndTeams}/{@code deactivateMissingEvents} and publishes a
 * {@code CompetitionChangedEvent} for it only when {@link #isEmpty()} is {@code false}.
 *
 * @param created           {@code true} for a brand-new competition - {@code dateChange},
 *                          {@code locationChange}, and {@code status} are never set in that case,
 *                          only team registrations (spec: "created competitions: only team-scope
 *                          notifications")
 * @param addedSeasonTeams  teams newly registered for the competition in this sync run
 * @param removedSeasonTeams teams that withdrew from the competition in this sync run
 */
public record CompetitionChangeSet(
    long competitionId,
    String competitionName,
    String seasonId,
    String urlPart,
    boolean created,
    DateChange dateChange,
    LocationChange locationChange,
    Status status,
    List<TeamRef> addedSeasonTeams,
    List<TeamRef> removedSeasonTeams
) {

    public CompetitionChangeSet {
        addedSeasonTeams = addedSeasonTeams == null ? List.of() : List.copyOf(addedSeasonTeams);
        removedSeasonTeams = removedSeasonTeams == null ? List.of() : List.copyOf(removedSeasonTeams);
    }

    public boolean isEmpty() {
        return dateChange == null && locationChange == null && status == null
            && addedSeasonTeams.isEmpty() && removedSeasonTeams.isEmpty();
    }

    /** {@code active false -> true} (RELISTED) or {@code active true -> false} (REMOVED). */
    public enum Status { REMOVED, RELISTED }

    public record DateChange(Kind kind, LocalDate oldDate, LocalDate oldEndDate, LocalDate newDate, LocalDate newEndDate) {
        public enum Kind { ANNOUNCED, CHANGED }
    }

    public record LocationChange(Kind kind, String newLocation) {
        public enum Kind { ANNOUNCED, CHANGED }
    }

    public record TeamRef(long id, String name) {
    }
}
