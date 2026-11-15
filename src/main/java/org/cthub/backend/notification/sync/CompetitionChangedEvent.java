package org.cthub.backend.notification.sync;

import org.cthub.backend.service.syncer.change.CompetitionChangeSet;

/**
 * Published by {@code FlowApiPersister} whenever a sync run produces a non-empty
 * {@link CompetitionChangeSet}, inside the same transaction that persisted the change. Carries an
 * immutable snapshot so {@link CompetitionUpdateNotifier} never touches detached entities.
 */
public record CompetitionChangedEvent(CompetitionChangeSet changes) {
}
