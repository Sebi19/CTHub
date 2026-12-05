package org.cthub.backend.service.syncer;

import lombok.extern.slf4j.Slf4j;
import org.cthub.backend.service.syncer.dto.HandsOnResultsLinkDto;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.util.List;
import java.util.Optional;

/**
 * Resolves the evaluation.hands-on-technology.org results page of a Flow event via the
 * handson.tools results-links endpoint (an empty list means no results are published yet).
 */
@Slf4j
@Component
public class ResultsLinkClient {

    /** Flow's {@code first_program} id of the CHALLENGE program. */
    static final int CHALLENGE_FIRST_PROGRAM = 3;

    private static final String EVALUATION_HOST = "evaluation.hands-on-technology.org";

    private final RestClient client = RestClient.builder()
        .baseUrl("https://handson.tools/api/contao/public")
        .build();

    /**
     * @return the results URL part (e.g. {@code challenge-2026-27-chur}), or empty if none is published
     */
    public Optional<String> findChallengeResultsUrlPart(int flowId) {
        List<HandsOnResultsLinkDto> links;
        try {
            links = client.get()
                .uri("/results-links/{flowId}", flowId)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        } catch (Exception e) {
            log.warn("⚠️ Could not fetch results links for flow event {}: {}", flowId, e.getMessage());
            return Optional.empty();
        }
        if (links == null) return Optional.empty();

        return links.stream()
            .filter(l -> l.getFirstProgram() != null && l.getFirstProgram() == CHALLENGE_FIRST_PROGRAM)
            .map(HandsOnResultsLinkDto::getUrl)
            .map(url -> extractUrlPart(flowId, url))
            .flatMap(Optional::stream)
            .findFirst();
    }

    static Optional<String> extractUrlPart(int flowId, String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (!EVALUATION_HOST.equalsIgnoreCase(uri.getHost()) || path == null) {
                log.warn("⚠️ Unexpected results link for flow event {}: {}", flowId, url);
                return Optional.empty();
            }
            String part = path.substring(path.lastIndexOf('/') + 1);
            return part.isBlank() ? Optional.empty() : Optional.of(part);
        } catch (Exception e) {
            log.warn("⚠️ Invalid results link for flow event {}: {}", flowId, url);
            return Optional.empty();
        }
    }
}
