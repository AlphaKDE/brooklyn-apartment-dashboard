package dev.alphakde.aptdash.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.util.Arrays;
import java.util.List;

/** Single-row table of search targets. Income stays in the local database only. */
@Entity
public class SearchSettings {
    @Id
    public Long id = 1L;

    public int idealShare = 2_500;
    public int maxShare = 2_800;
    public int maxSoloRent = 3_400;
    public double maxCommuteMin = 40.0; // Tier A + B
    public double fullCommutePointsMin = 20.0;
    public String boroughs = "Brooklyn"; // comma-separated
    public boolean requireWasherDryer = true;
    public Integer annualIncome;
    public int householdSize = 1;
    /** Points off (0-10) for the most violent crime nearby; see ScoringService.safety. The default lets the schema update add it to the existing row. */
    @jakarta.persistence.Column(nullable = false, columnDefinition = "integer default 5 not null")
    public int crimeWeight = 5;

    public List<String> boroughList() {
        if (boroughs == null || boroughs.isBlank()) return List.of();
        return Arrays.stream(boroughs.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
