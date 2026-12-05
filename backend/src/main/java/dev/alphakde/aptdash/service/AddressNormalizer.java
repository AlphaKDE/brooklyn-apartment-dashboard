package dev.alphakde.aptdash.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Normalizes street addresses so listings can be matched against building lists. */
public final class AddressNormalizer {
    public static final Map<String, String> SUFFIXES = Map.ofEntries(
            Map.entry("STREET", "ST"), Map.entry("ST", "ST"), Map.entry("AVENUE", "AVE"), Map.entry("AVE", "AVE"),
            Map.entry("AV", "AVE"), Map.entry("PLACE", "PL"), Map.entry("PL", "PL"), Map.entry("ROAD", "RD"),
            Map.entry("RD", "RD"), Map.entry("BOULEVARD", "BLVD"), Map.entry("BLVD", "BLVD"),
            Map.entry("PARKWAY", "PKWY"), Map.entry("PKWY", "PKWY"), Map.entry("COURT", "CT"), Map.entry("CT", "CT"),
            Map.entry("DRIVE", "DR"), Map.entry("DR", "DR"), Map.entry("LANE", "LN"), Map.entry("LN", "LN"),
            Map.entry("TERRACE", "TER"), Map.entry("TER", "TER"), Map.entry("PLAZA", "PLZ"), Map.entry("PLZ", "PLZ"),
            Map.entry("SQUARE", "SQ"), Map.entry("SQ", "SQ"), Map.entry("WAY", "WAY"), Map.entry("ROW", "ROW"),
            Map.entry("WALK", "WALK"), Map.entry("HIGHWAY", "HWY"), Map.entry("HWY", "HWY"),
            Map.entry("SLIP", "SLIP"), Map.entry("LOOP", "LOOP"), Map.entry("CIRCLE", "CIR"));
    private static final Map<String, String> DIRECTIONS = Map.of(
            "EAST", "E", "E", "E", "WEST", "W", "W", "W", "NORTH", "N", "N", "N", "SOUTH", "S", "S", "S");
    private static final Pattern UNIT = Pattern.compile("\\s*(#|\\bAPT\\b|\\bUNIT\\b|\\bSUITE\\b|\\bFL\\b|\\bPH\\b).*$");
    private static final Pattern ORDINAL = Pattern.compile("^(\\d+)(ST|ND|RD|TH)$");
    private static final Pattern HOUSE_NUMBER = Pattern.compile("^\\d+(-\\d+)?[A-Z]?$");

    private AddressNormalizer() {}

    /** "123 East 18th Street, Apt 4B, Brooklyn" becomes "123 E 18 ST". Null when there is no house number. */
    public static String normalize(String address) {
        if (address == null || address.isBlank()) {
            return null;
        }
        String first = address.split(",")[0].toUpperCase(Locale.ROOT);
        first = UNIT.matcher(first).replaceAll("").replace(".", "");
        String[] tokens = first.trim().split("\\s+");
        if (tokens.length == 0 || !HOUSE_NUMBER.matcher(tokens[0]).matches()) {
            return null;
        }
        List<String> out = new ArrayList<>();
        out.add(tokens[0]);
        for (int i = 1; i < tokens.length; i++) {
            String t = tokens[i];
            Matcher m = ORDINAL.matcher(t);
            boolean directionIsStreetName = tokens.length == 3 && SUFFIXES.containsKey(tokens[2]); // "5 West St"
            if (m.matches()) {
                out.add(m.group(1));
            } else if (i == 1 && DIRECTIONS.containsKey(t) && tokens.length > 2 && !directionIsStreetName) {
                out.add(DIRECTIONS.get(t));
            } else if (i == tokens.length - 1 && SUFFIXES.containsKey(t)) {
                out.add(SUFFIXES.get(t));
            } else {
                out.add(t);
            }
        }
        return String.join(" ", out);
    }
}
