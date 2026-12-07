package ar.edu.debates.debate.feature.debates.domain;

import ar.edu.debates.common.api.CreatorRole;

import ar.edu.debates.common.api.DebateFormat;

import ar.edu.debates.common.api.DebateStatus;

import ar.edu.debates.debate.feature.categories.domain.Category;
import ar.edu.debates.debate.feature.places.domain.Place;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "debate", schema = "db_debate")
public class Debate {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 2000)
    private String description;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "place_id")
    private Place place;

    @Enumerated(EnumType.STRING)
    @Column(name = "debate_format", nullable = false, length = 20)
    private DebateFormat format = DebateFormat.PRESENCIAL;

    @Column(name = "meeting_url", length = 2048)
    private String meetingUrl;

    @Column(name = "creator_sub", nullable = false, length = 200)
    private String creatorSub;

    @Enumerated(EnumType.STRING)
    @Column(name = "creator_role", nullable = false, length = 20)
    private CreatorRole creatorRole;

    @Column(name = "ranked", nullable = false)
    private boolean ranked;

    @Column(name = "mediator_sub", length = 200)
    private String mediatorSub;

    @Column(name = "mediator_claimed_at")
    private Instant mediatorClaimedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DebateStatus state = DebateStatus.SOLICITADO;

    @Column(name = "scheduled_start", nullable = false)
    private Instant scheduledStart;

    @Column(name = "scheduled_end")
    private Instant scheduledEnd;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Debate() {
    }

    public Debate(String title, String description, Category category, Place place,
                  String creatorSub, CreatorRole creatorRole,
                  boolean ranked, Instant scheduledStart, Instant scheduledEnd) {
        this(title, description, category, place, creatorSub, creatorRole, ranked,
                scheduledStart, scheduledEnd, DebateFormat.PRESENCIAL, null);
    }

    public Debate(String title, String description, Category category, Place place,
                  String creatorSub, CreatorRole creatorRole, boolean ranked,
                  Instant scheduledStart, Instant scheduledEnd, DebateFormat format, String meetingUrl) {
        this.title = title;
        this.description = description;
        this.category = category;
        this.place = place;
        this.format = format;
        this.meetingUrl = meetingUrl;
        this.creatorSub = creatorSub;
        this.creatorRole = creatorRole;
        this.ranked = ranked;
        this.scheduledStart = scheduledStart;
        this.scheduledEnd = scheduledEnd;
    }

    public DebateFormat getFormat() { return format; }

    public String getMeetingUrl() { return meetingUrl; }

    public void claimMediator(String mediatorSub, Instant claimedAt) {
        this.mediatorSub = mediatorSub;
        this.mediatorClaimedAt = claimedAt;
    }

    public void unclaimMediator() {
        this.mediatorSub = null;
        this.mediatorClaimedAt = null;
    }

    public void setState(DebateStatus state) {
        this.state = state;
    }

    public void setScheduledEnd(Instant scheduledEnd) {
        this.scheduledEnd = scheduledEnd;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
        if (state == null) {
            state = DebateStatus.SOLICITADO;
        }
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public Category getCategory() {
        return category;
    }

    public Place getPlace() {
        return place;
    }

    public String getCreatorSub() {
        return creatorSub;
    }

    public boolean isRanked() {
        return ranked;
    }

    public CreatorRole getCreatorRole() {
        return creatorRole;
    }

    public String getMediatorSub() {
        return mediatorSub;
    }

    public Instant getMediatorClaimedAt() {
        return mediatorClaimedAt;
    }

    public DebateStatus getState() {
        return state;
    }

    public Instant getScheduledStart() {
        return scheduledStart;
    }

    public Instant getScheduledEnd() {
        return scheduledEnd;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
