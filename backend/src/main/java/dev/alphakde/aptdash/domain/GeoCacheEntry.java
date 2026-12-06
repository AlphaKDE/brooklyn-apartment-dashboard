package dev.alphakde.aptdash.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
public class GeoCacheEntry {
    @Id
    public String query;
    public boolean found;
    public Double lat;
    public Double lon;
    public String borough;
    public String neighborhood;
    public String label;
    public String bbl;
    public String bin;
}
