package dev.alphakde.aptdash.service;

/** Distance and walking-time helpers. */
public final class Geo {
    /** 200 West St, Manhattan. */
    public static final double OFFICE_LAT = 40.71485;
    public static final double OFFICE_LON = -74.01424;
    static final double WALK_M_PER_MIN = 80.0;
    static final double GRID_FACTOR = 1.3; // straight line to street-grid distance

    private Geo() {}

    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double r = 6_371_000.0;
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double a = Math.pow(Math.sin(dp / 2), 2) + Math.cos(p1) * Math.cos(p2) * Math.pow(Math.sin(dl / 2), 2);
        return 2 * r * Math.asin(Math.sqrt(a));
    }

    public static double walkMinutes(double lat1, double lon1, double lat2, double lon2) {
        return haversineMeters(lat1, lon1, lat2, lon2) * GRID_FACTOR / WALK_M_PER_MIN;
    }
}
