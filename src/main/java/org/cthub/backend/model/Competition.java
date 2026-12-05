package org.cthub.backend.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Table(uniqueConstraints = {
    @UniqueConstraint(columnNames = { "season_id", "url_part" })
})
public class Competition {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "comp_seq_gen")
    @SequenceGenerator(name = "comp_seq_gen", sequenceName = "comp_seq")
    private Long id;

    @ManyToOne(optional = false)
    @NotNull
    private Season season;

    private String slug; // "weinviertel"
    private Integer flowId;
    private Integer drahtId; // Draht venue id, referenced by Draht's "qualifiesTo"

    private Double latitude; // 48.603
    private Double longitude; // 16.192

    @NotNull
    @Column(nullable = false)
    private boolean active;

    @NotNull
    @Column(nullable = false)
    private String name; // "Weinviertel"
    private String country; // "at"
    private LocalDate date; // "2026-01-16"
    private LocalDate endDate; // null means same as date

    @Enumerated(EnumType.STRING)
    @NotNull
    @Column(nullable = false)
    private CompetitionType type; // Enum defined below

    private int registeredTeamCount; // 12
    private int maxTeamCount; // 24

    @NotNull
    @Column(nullable = false)
    private String urlPart; // "weinviertel"

    // Can actually differ from normal url part
    private String resultsUrlPart; // "weinviertel"

    private String qualificationUrlPart; // "weinviertel-qualifikation"

    // Announced number of teams advancing to the next competition (Draht), null if unknown.
    // Once results are published, the advancing places take precedence over this value.
    private Integer qualificationSpots;

    @NotNull
    @Column(nullable = false)
    private boolean resultsAvailable = false;

    @Column(columnDefinition = "TEXT")
    private String location; // "HTL Hollabrunn"

    // Stores "Link 1", "Link 2" in a separate simple table automatically
    @NotNull
    @ElementCollection
    @Builder.Default
    private List<Link> links = new ArrayList<>();

    // Embed contact info directly into this table to avoid unnecessary joins
    @Embedded
    private ContactInfo contact;

    public enum CompetitionType {
        REGIONAL, QUALIFICATION, FINAL
    }

    @Embeddable
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ContactInfo {
        @Column(columnDefinition = "TEXT")
        private String contactName;
        private String contactEmail;
    }

    private String detailHash;

    private String robotGameHash;

    private String awardsHash;

    /**
     * Set once {@link org.cthub.backend.notification.sync.NewEventNotifier} has evaluated this
     * competition against every {@code new_event_alert}; {@code null} means it is still pending.
     * Never reset once set, so a competition that is deactivated and later relisted never alerts
     * again (spec P5).
     */
    @Column(name = "new_event_notified_at")
    private java.time.Instant newEventNotifiedAt;

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Competition that = (Competition) o;
        return id != null && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}