package org.cthub.backend.service.syncer;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ResultsLinkClientTest {

    @Test
    void extractsUrlPartFromEvaluationLink() {
        assertThat(ResultsLinkClient.extractUrlPart(174,
            "https://evaluation.hands-on-technology.org/de/score/challenge-2026-27-chur"))
            .contains("challenge-2026-27-chur");
    }

    @Test
    void rejectsForeignHostsAndBlankParts() {
        assertThat(ResultsLinkClient.extractUrlPart(1, "https://example.com/de/score/x")).isEqualTo(Optional.empty());
        assertThat(ResultsLinkClient.extractUrlPart(1, "https://evaluation.hands-on-technology.org/de/score/")).isEmpty();
        assertThat(ResultsLinkClient.extractUrlPart(1, "not a url")).isEmpty();
    }
}
