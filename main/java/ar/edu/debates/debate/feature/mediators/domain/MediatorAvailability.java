package ar.edu.debates.debate.feature.mediators.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mediator_availability", schema = "db_debate")
public class MediatorAvailability {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "mediator_sub", nullable = false, length = 200)
    private String mediatorSub;

    @Column(name = "available_from", nullable = false)
    private Instant availableFrom;

    @Column(name = "available_until", nullable = false)
    private Instant availableUntil;

    @Column(nullable = false)
    private boolean active = true;

    protected MediatorAvailability() {
    }

    public MediatorAvailability(String mediatorSub, Instant availableFrom, Instant availableUntil) {
        this.mediatorSub = mediatorSub;
        this.availableFrom = availableFrom;
        this.availableUntil = availableUntil;
    }

    public void deactivate() {
        this.active = false;
    }

    public UUID getId() {
        return id;
    }

    public String getMediatorSub() {
        return mediatorSub;
    }

    public Instant getAvailableFrom() {
        return availableFrom;
    }

    public Instant getAvailableUntil() {
        return availableUntil;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
