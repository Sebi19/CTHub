package org.cthub.backend.service.syncer.change;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Covers every rule in spec &sect;1.4, including the ones that must be ignored. */
class CompetitionChangeDetectorTest {

    private static final LocalDate JAN_16 = LocalDate.of(2026, 1, 16);
    private static final LocalDate JAN_17 = LocalDate.of(2026, 1, 17);
    private static final LocalDate JAN_23 = LocalDate.of(2026, 1, 23);

    private static CompetitionSnapshot snapshot(boolean active, LocalDate date, LocalDate endDate, String location) {
        return new CompetitionSnapshot(active, date, endDate, CompetitionSnapshot.normalizeLocation(location));
    }

    // --- date ---

    @Test
    void nullToDateIsAnnounced() {
        CompetitionSnapshot before = snapshot(true, null, null, null);
        CompetitionSnapshot after = snapshot(true, JAN_16, null, null);

        var change = CompetitionChangeDetector.dateChange(before, after);

        assertThat(change).isNotNull();
        assertThat(change.kind()).isEqualTo(CompetitionChangeSet.DateChange.Kind.ANNOUNCED);
        assertThat(change.oldDate()).isNull();
        assertThat(change.newDate()).isEqualTo(JAN_16);
    }

    @Test
    void dateToOtherDateIsChanged() {
        CompetitionSnapshot before = snapshot(true, JAN_16, null, null);
        CompetitionSnapshot after = snapshot(true, JAN_23, null, null);

        var change = CompetitionChangeDetector.dateChange(before, after);

        assertThat(change).isNotNull();
        assertThat(change.kind()).isEqualTo(CompetitionChangeSet.DateChange.Kind.CHANGED);
        assertThat(change.oldDate()).isEqualTo(JAN_16);
        assertThat(change.newDate()).isEqualTo(JAN_23);
    }

    @Test
    void endDateOnlyChangeIsAlsoChanged() {
        CompetitionSnapshot before = snapshot(true, JAN_16, JAN_16, null);
        CompetitionSnapshot after = snapshot(true, JAN_16, JAN_17, null);

        var change = CompetitionChangeDetector.dateChange(before, after);

        assertThat(change).isNotNull();
        assertThat(change.kind()).isEqualTo(CompetitionChangeSet.DateChange.Kind.CHANGED);
        assertThat(change.oldEndDate()).isEqualTo(JAN_16);
        assertThat(change.newEndDate()).isEqualTo(JAN_17);
    }

    @Test
    void dateToNullIsIgnored() {
        CompetitionSnapshot before = snapshot(true, JAN_16, null, null);
        CompetitionSnapshot after = snapshot(true, null, null, null);

        assertThat(CompetitionChangeDetector.dateChange(before, after)).isNull();
    }

    @Test
    void sameDateIsNoChange() {
        CompetitionSnapshot before = snapshot(true, JAN_16, null, null);
        CompetitionSnapshot after = snapshot(true, JAN_16, null, null);

        assertThat(CompetitionChangeDetector.dateChange(before, after)).isNull();
    }

    // --- location ---

    @Test
    void blankToTextIsAnnounced() {
        CompetitionSnapshot before = snapshot(true, null, null, null);
        CompetitionSnapshot after = snapshot(true, null, null, "HTL Hollabrunn");

        var change = CompetitionChangeDetector.locationChange(before, after);

        assertThat(change).isNotNull();
        assertThat(change.kind()).isEqualTo(CompetitionChangeSet.LocationChange.Kind.ANNOUNCED);
        assertThat(change.newLocation()).isEqualTo("HTL Hollabrunn");
    }

    @Test
    void textToOtherTextIsChanged() {
        CompetitionSnapshot before = snapshot(true, null, null, "HTL Hollabrunn");
        CompetitionSnapshot after = snapshot(true, null, null, "HTL Stockerau");

        var change = CompetitionChangeDetector.locationChange(before, after);

        assertThat(change).isNotNull();
        assertThat(change.kind()).isEqualTo(CompetitionChangeSet.LocationChange.Kind.CHANGED);
        assertThat(change.newLocation()).isEqualTo("HTL Stockerau");
    }

    @Test
    void textToBlankIsNotReported() {
        CompetitionSnapshot before = snapshot(true, null, null, "HTL Hollabrunn");
        CompetitionSnapshot after = snapshot(true, null, null, null);

        assertThat(CompetitionChangeDetector.locationChange(before, after)).isNull();
    }

    @Test
    void whitespaceOnlyLocationChangeIsIgnoredAfterNormalization() {
        CompetitionSnapshot before = snapshot(true, null, null, "HTL   Hollabrunn\n\n");
        CompetitionSnapshot after = snapshot(true, null, null, "HTL Hollabrunn");

        assertThat(CompetitionChangeDetector.locationChange(before, after)).isNull();
    }

    @Test
    void longLocationIsTruncatedTo200Chars() {
        String longText = "A".repeat(250);
        CompetitionSnapshot before = snapshot(true, null, null, null);
        CompetitionSnapshot after = snapshot(true, null, null, longText);

        var change = CompetitionChangeDetector.locationChange(before, after);

        assertThat(change.newLocation()).hasSize(200);
    }

    // --- status ---

    @Test
    void activeToInactiveIsRemoved() {
        assertThat(CompetitionChangeDetector.statusChange(true, false))
            .isEqualTo(CompetitionChangeSet.Status.REMOVED);
    }

    @Test
    void inactiveToActiveIsRelisted() {
        assertThat(CompetitionChangeDetector.statusChange(false, true))
            .isEqualTo(CompetitionChangeSet.Status.RELISTED);
    }

    @Test
    void unchangedActiveFlagIsNoStatusChange() {
        assertThat(CompetitionChangeDetector.statusChange(true, true)).isNull();
        assertThat(CompetitionChangeDetector.statusChange(false, false)).isNull();
    }

    // --- normalization ---

    @Test
    void normalizeLocationTrimsLinesDropsEmptyLinesAndCollapsesWhitespace() {
        String raw = "  HTL   Hollabrunn  \n\n  Teichgasse  1 \n   \n";

        assertThat(CompetitionSnapshot.normalizeLocation(raw)).isEqualTo("HTL Hollabrunn\nTeichgasse 1");
    }

    @Test
    void normalizeLocationOfBlankIsNull() {
        assertThat(CompetitionSnapshot.normalizeLocation("   \n  \n")).isNull();
        assertThat(CompetitionSnapshot.normalizeLocation(null)).isNull();
    }
}
