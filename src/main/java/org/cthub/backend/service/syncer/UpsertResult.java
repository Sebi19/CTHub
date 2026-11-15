package org.cthub.backend.service.syncer;

import org.cthub.backend.service.syncer.change.CompetitionChangeSet;

/**
 * Result of {@link FlowApiPersister#upsertEventAndTeams}.
 *
 * @param active  whether the event was successfully synced and is active (replaces the old
 *                {@code boolean} return value)
 * @param changes what changed in this sync run, or {@code null} when the event was skipped outright
 *                (new event with missing Draht venue data - nothing was ever persisted for it)
 */
public record UpsertResult(boolean active, CompetitionChangeSet changes) {
}
