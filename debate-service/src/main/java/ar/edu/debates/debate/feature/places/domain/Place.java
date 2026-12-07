package ar.edu.debates.debate.feature.places.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "place", schema = "db_debate", uniqueConstraints = {
        @UniqueConstraint(name = "uk_place_google_id", columnNames = "google_place_id")
})
public class Place {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "google_place_id", nullable = false, length = 200)
    private String googlePlaceId;

    @Column(length = 200)
    private String name;

    @Column(length = 500)
    private String address;

    @Column(precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(precision = 9, scale = 6)
    private BigDecimal longitude;

    @Column(nullable = false)
    private boolean active = true;

    protected Place() {
    }

    public Place(String googlePlaceId, String name, String address,
                 BigDecimal latitude, BigDecimal longitude) {
        this.googlePlaceId = googlePlaceId;
        this.name = name;
        this.address = address;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public static Place googlePlace(String googlePlaceId) {
        return new Place(googlePlaceId, null, null, null, null);
    }

    public boolean isGoogleBacked() {
        return name == null;
    }

    public UUID getId() {
        return id;
    }

    public String getGooglePlaceId() {
        return googlePlaceId;
    }

    public String getName() {
        return name;
    }

    public String getAddress() {
        return address;
    }

    public BigDecimal getLatitude() {
        return latitude;
    }

    public BigDecimal getLongitude() {
        return longitude;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
