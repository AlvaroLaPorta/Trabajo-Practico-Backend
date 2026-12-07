package ar.edu.debates.debate.feature.debates.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

@Entity
@Table(name = "debate_participant",
        schema = "db_debate",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_debate_participant_user",
                columnNames = {"debate_id", "user_sub"}),
        indexes = @Index(name = "idx_debate_participant_fifo",
                columnList = "debate_id, queue_status, joined_at"))
public class DebateParticipant {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "debate_id", nullable = false)
    private Debate debate;

    @Column(name = "user_sub", nullable = false, length = 200)
    private String userSub;

    @Enumerated(EnumType.STRING)
    @Column(name = "queue_status", nullable = false, length = 20)
    private ParticipantQueueStatus queueStatus = ParticipantQueueStatus.WAITING;

    @Column(name = "result_eligible", nullable = false)
    private boolean resultEligible;

    @Column(name = "queue_position", nullable = false)
    private long queuePosition;

    @Column(columnDefinition = "text")
    private String posture;

    @Column(name = "joined_at", nullable = false, updatable = false)
    private Instant joinedAt;

    protected DebateParticipant() {
    }

    public DebateParticipant(Debate debate, String userSub, long queuePosition) {
        this.debate = debate;
        this.userSub = userSub;
        this.queuePosition = queuePosition;
        this.joinedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Debate getDebate() {
        return debate;
    }

    public String getUserSub() {
        return userSub;
    }

    public ParticipantQueueStatus getQueueStatus() {
        return queueStatus;
    }

    public void setQueueStatus(ParticipantQueueStatus queueStatus) {
        this.queueStatus = queueStatus;
    }

    public void accept() {
        this.queueStatus = ParticipantQueueStatus.ACCEPTED;
        this.resultEligible = true;
    }

    public void withdrawBeforeStart() { this.resultEligible = false; }

    public long getQueuePosition() {
        return queuePosition;
    }

    public String getPosture() {
        return posture;
    }

    public void setPosture(String posture) {
        this.posture = posture;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }
}
