package org.cthub.backend.notification.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Message source for the texts {@link org.cthub.backend.notification.render.NotificationTextRenderer}
 * uses to render {@code EVENT_UPDATE}/{@code NEW_EVENT}/{@code TEAM_UPDATE} titles and bodies, shared
 * by push and e-mail so both channels say the same thing. Separate from {@code mailMessageSource}
 * (which only holds the mail-specific "why am I getting this" type labels).
 */
@Configuration
public class NotificationMessageSourceConfig {

    @Bean
    public ResourceBundleMessageSource notificationMessageSource() {
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("notifications/i18n/notifications");
        messageSource.setDefaultEncoding(StandardCharsets.UTF_8.name());
        // German is the fallback language, matching the frontend convention.
        messageSource.setDefaultLocale(Locale.GERMAN);
        messageSource.setFallbackToSystemLocale(false);
        messageSource.setUseCodeAsDefaultMessage(true);
        return messageSource;
    }
}
