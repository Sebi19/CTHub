package org.cthub.backend.service.scraper.dto;

/**
 * New or changed results of a competition; a {@code null} component means that page was unchanged.
 */
public record ScrapedResultsDto(ScrapedRobotGameResultsDto robotGame, ScrapedAwardsAndRanksDto awards) {
    public boolean hasChanges() {
        return robotGame != null || awards != null;
    }
}
