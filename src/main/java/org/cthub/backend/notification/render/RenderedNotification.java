package org.cthub.backend.notification.render;

import java.util.List;

/**
 * Title + body lines produced by {@link NotificationTextRenderer} for one notification, already in
 * the recipient's language. {@link #body()} joins the lines with {@code \n}, which
 * {@code NotificationMailModel} renders as line breaks within a single paragraph, and which the push
 * payload shows as-is.
 */
public record RenderedNotification(String title, List<String> bodyLines) {

    public RenderedNotification {
        bodyLines = List.copyOf(bodyLines);
    }

    public String body() {
        return String.join("\n", bodyLines);
    }
}
