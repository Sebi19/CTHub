package org.cthub.backend.notification.push;

import lombok.RequiredArgsConstructor;
import org.cthub.backend.notification.event.NotificationsCreatedEvent;
import org.cthub.backend.notification.render.NotificationTextRenderer;
import org.cthub.backend.notification.render.RenderedNotification;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Turns a notification into what the device shows. The switch is exhaustive on purpose: adding a
 * {@link org.cthub.backend.notification.model.NotificationType} forces a decision about its push text.
 */
@Component
@RequiredArgsConstructor
public class PushMessageComposer {

    /** Frontend route opened when the notification itself has no link. */
    static final String NOTIFICATIONS_PATH = "/account/notifications";
    static final String TEST_TYPE = "TEST";
    private static final int MAX_TITLE = 120;
    private static final int MAX_BODY = 600;

    private final NotificationTextRenderer renderer;

    public PushMessage compose(NotificationsCreatedEvent.Item item, Locale locale) {
        Map<String, String> params = item.params();
        String url = item.link() != null ? item.link() : NOTIFICATIONS_PATH;
        String tag = tagFor(item);

        return switch (item.type()) {
            case ANNOUNCEMENT -> new PushMessage(
                item.id(), item.type().name(), truncate(params.get("title"), MAX_TITLE),
                truncate(params.get("body"), MAX_BODY), url, tag);

            case EVENT_UPDATE, NEW_EVENT, TEAM_UPDATE -> {
                RenderedNotification rendered = renderer.render(item.type(), params, locale);
                yield new PushMessage(
                    item.id(), item.type().name(), truncate(rendered.title(), MAX_TITLE),
                    truncate(rendered.body(), MAX_BODY), url, tag);
            }

            case EVENT_RESULTS -> throw new IllegalStateException(
                "EVENT_RESULTS push is implemented together with the result sync (Phase 8).");

            case WELCOME -> throw new IllegalStateException(
                "WELCOME notifications are not pushed; no device can be registered before the profile is complete.");
        };
    }

    /** "Does push work on my device?" — not backed by an in-app notification. */
    public PushMessage test(Locale locale) {
        boolean german = locale == null || "de".equals(locale.getLanguage());
        return new PushMessage(
            null,
            TEST_TYPE,
            german ? "Testbenachrichtigung" : "Test notification",
            german ? "Push-Benachrichtigungen funktionieren auf diesem Gerät." : "Push notifications work on this device.",
            NOTIFICATIONS_PATH + "/settings",
            tag(TEST_TYPE));
    }

    /** Also used as the RFC 8030 {@code Topic}, so it must stay within [A-Za-z0-9_-]{1,32}. */
    static String tag(String type) {
        return "cthub-" + type;
    }

    /**
     * Push tag per spec §2: a newer push replaces an older one for the same target (competition,
     * the shared "new events" slot, or team profile), keyed by the id carried in the params.
     */
    private static String tagFor(NotificationsCreatedEvent.Item item) {
        Map<String, String> params = item.params();
        return switch (item.type()) {
            case EVENT_UPDATE, EVENT_RESULTS -> "cthub-ev-" + params.get("competitionId");
            case NEW_EVENT -> "cthub-new-events";
            case TEAM_UPDATE -> "cthub-tp-" + params.get("profileId");
            case ANNOUNCEMENT, WELCOME -> tag(item.type().name());
        };
    }

    static final String LOGIN_APPROVAL_TYPE = "LOGIN_APPROVAL";
    static final String DISMISS_TYPE = "DISMISS";

    /**
     * Asks a signed-in device to approve a login elsewhere. Opens the approval screen, which shows
     * the number choice; the push itself never carries the number.
     *
     * @param tag also the RFC 8030 topic, unique per login attempt
     */
    public PushMessage loginApproval(Locale locale, UUID attemptId, String deviceLabel, String tag) {
        boolean german = locale == null || "de".equals(locale.getLanguage());
        String body;
        if (deviceLabel != null) {
            body = german
                ? "Anmeldeversuch über " + deviceLabel + ". Tippe, um ihn zu bestätigen."
                : "Sign-in attempt from " + deviceLabel + ". Tap to confirm it.";
        } else {
            body = german ? "Tippe, um den Anmeldeversuch zu bestätigen." : "Tap to confirm the sign-in attempt.";
        }
        return new PushMessage(
            null,
            LOGIN_APPROVAL_TYPE,
            german ? "Bist du das?" : "Is this you?",
            body,
            "/auth/approve/" + attemptId,
            tag);
    }

    /** Tells the service worker to close the notification with this tag, without showing anything. */
    static PushMessage dismiss(String tag) {
        return new PushMessage(null, DISMISS_TYPE, null, null, null, tag);
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        String flat = text.strip();
        return flat.length() <= max ? flat : flat.substring(0, max - 1).stripTrailing() + "…";
    }
}
