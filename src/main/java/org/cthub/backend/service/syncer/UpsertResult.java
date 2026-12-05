package org.cthub.backend.service.syncer;

import org.cthub.backend.service.syncer.change.CompetitionChangeSet;

/**
 * Result of {@link FlowApiPersister#upsertCompetition}.
 *
 * @param competitionId the persisted competition, or {@code null} when the venue was skipped
 * @param active        whether the event was successfully synced and is active
 * @param changes       what changed in this sync run, or {@code null} when the venue was skipped
 *                      outright (nothing was persisted for it)
 */
public record UpsertResult(Long competitionId, boolean active, CompetitionChangeSet changes) {
}
