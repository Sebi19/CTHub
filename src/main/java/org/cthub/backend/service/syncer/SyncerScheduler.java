package org.cthub.backend.service.syncer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@Profile({"prod", "dev"}) // Enabled for both production and development environments
public class SyncerScheduler {

    private final FlowApiSyncerService syncerService;

    // ==========================================
    // HOURLY API SYNC ⚡
    // ==========================================
    // Runs at the top of every hour (e.g., 08:00, 09:00, 10:00).
    // Syncs metadata and teams from the Flow API, then checks the results pages of all started
    // events (hash-gated, so unchanged pages are not re-persisted and corrections are picked up).
    @Scheduled(cron = "0 0 * * * *", zone = "Europe/Vienna")
    public void scheduleActiveSeasonSync() {
        log.info("⏰ Scheduler triggered: Hourly API Sync for the active season");
        syncerService.syncActiveSeason();
    }

    // ==========================================
    // HOURLY QUICK RESULT SYNC 🏆
    // ==========================================
    // Runs at half past every hour from 06:30 to 23:30, in addition to the API sync above.
    // Only checks started events that have no results yet.
    @Scheduled(cron = "0 30 6-23 * * *", zone = "Europe/Vienna")
    public void scheduleQuickResultSync() {
        log.info("⏰ Scheduler triggered: Hourly Quick Result Sync");
        syncerService.runQuickResultSync();
    }
}