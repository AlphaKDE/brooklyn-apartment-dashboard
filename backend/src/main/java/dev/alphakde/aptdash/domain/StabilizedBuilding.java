package dev.alphakde.aptdash.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
public class StabilizedBuilding {
    @Id
    public String buildingKey;
    public String borough;

    protected StabilizedBuilding() {}

    public StabilizedBuilding(String buildingKey, String borough) {
        this.buildingKey = buildingKey;
        this.borough = borough;
    }
}
