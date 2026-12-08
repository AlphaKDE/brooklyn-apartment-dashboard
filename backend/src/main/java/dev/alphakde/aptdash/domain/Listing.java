package dev.alphakde.aptdash.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import java.time.Instant;

/** A rental listing. Public fields keep the entity short; JPA and Jackson both use field access. */
@Entity
public class Listing {
    @Id
    @GeneratedValue
    public Long id;

    @Column(nullable = false)
    public String address;

    @Column(nullable = false, unique = true)
    public String unitKey;

    public Integer price;
    public Double beds;
    public Double baths;
    @Column(length = 2000)
    public String url;
    public String source;
    public String borough;
    public String neighborhood;
    public Double lat;
    public Double lon;
    public Double commuteMin;
    public String commuteVia;

    public Boolean washerDryer;
    public boolean wdConfirmed;
    public Boolean gym;
    public Boolean doorman;
    public Boolean newDev;
    public Boolean roof;
    public Boolean noFee;
    public Boolean concession;
    public boolean stabilized;
    public boolean lottery;

    /** Rented or de-listed according to a saved-listing update email; offMarketSince is that email's date. */
    // A default lets the schema update add this NOT NULL column to a table that already has rows.
    @Column(nullable = false, columnDefinition = "boolean default false not null")
    public boolean offMarket;
    public Instant offMarketSince;
    /** Date of the newest alert email that mentioned this unit. */
    public Instant lastSeenAt;

    // NYC building record (HPD violations/complaints, 311), refreshed weekly. Null until checked.
    public String bbl;
    public String bin;
    public String hpdBuildingId;
    public Integer buildingUnits;
    public Integer openViolations;
    public Integer openClassC;
    public Integer complaints12m;
    public Integer heatComplaints12m;
    public Integer noise311;
    public Instant buildingCheckedAt;

    // Felonies reported within 400 m over the latest 12 months of NYPD data, refreshed monthly. Null until checked.
    public Integer crimeViolent;
    public Integer crimeFelonies;
    public Integer crimeShootings;
    public Instant crimeCheckedAt;

    public String status = "new";
    @Column(length = 4000)
    public String notes = "";
    @Column(length = 1000)
    public String raw;
    public Instant firstSeen = Instant.now();

    public static String unitKey(String address) {
        return String.join(" ", address.toLowerCase().replace(",", " ").trim().split("\\s+"));
    }
}
