package ar.edu.debates.debate.feature.checkin.domain;

import ar.edu.debates.debate.feature.debates.domain.Debate;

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
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "check_in", schema = "db_debate", uniqueConstraints = {
        @UniqueConstraint(name = "uk_check_in_debate_user", columnNames = {"debate_id", "user_sub"})
})
public class CheckIn {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "debate_id", nullable = false)
    private Debate debate;

    @Column(name = "user_sub", nullable = false, length = 200)
    private String userSub;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 20)
    private CheckInMethod method;

    @Column(precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(precision = 9, scale = 6)
    private BigDecimal longitude;

    @Column(name = "validated_by_sub", length = 200)
    private String validatedBySub;

    @Column(name = "checked_at", nullable = false, updatable = false)
    private Instant checkedAt;

    protected CheckIn() {
    }

    public CheckIn(Debate debate, String userSub, CheckInMethod method,
                   BigDecimal latitude, BigDecimal longitude, String validatedBySub) {
        this.debate = debate;
        this.userSub = userSub;
        this.method = method;
        this.latitude = latitude;
        this.longitude = longitude;
        this.validatedBySub = validatedBySub;
        this.checkedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public Debate getDebate() {
        return debate;
    }

    public String getUserSub() {
        return userSub;
    }

    public CheckInMethod getMethod() {
        return method;
    }

    public BigDecimal getLatitude() {
        return latitude;
    }

    public BigDecimal getLongitude() {
        return longitude;
    }

    public String getValidatedBySub() {
        return validatedBySub;
    }

    public Instant getCheckedAt() {
        return checkedAt;
    }
}
