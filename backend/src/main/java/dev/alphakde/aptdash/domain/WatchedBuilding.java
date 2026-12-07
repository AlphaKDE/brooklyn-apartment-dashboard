package dev.alphakde.aptdash.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import java.time.Instant;

/** A building the user starred, so units that list there later stand out. */
@Entity
public class WatchedBuilding {
    @Id
    @GeneratedValue
    public Long id;

    /** Canonical street address without the unit, e.g. "53 S 11 ST". */
    @Column(nullable = false)
    public String buildingKey;
    /** NYC building id; matches across the building's other street addresses. Null until known. */
    public String bin;
    public String address;
    public String borough;
    public String neighborhood;
    @Column(length = 2000)
    public String notes = "";
    public Instant createdAt = Instant.now();
}
