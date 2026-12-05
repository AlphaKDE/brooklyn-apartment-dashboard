package dev.alphakde.aptdash.tools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StationTimesBuilderTest {
    /** A toy line: Far (Brooklyn) -> Mid -> Office stop next to 200 West St, 4 trains an hour. */
    @Test
    void computesTimeToOffice(@TempDir Path dir) throws IOException {
        Path zip = dir.resolve("gtfs.zip");
        StringBuilder stopTimes = new StringBuilder("trip_id,stop_id,arrival_time,departure_time,stop_sequence\n");
        StringBuilder trips = new StringBuilder("route_id,trip_id,service_id,trip_headsign,direction_id,shape_id\n");
        for (int i = 0; i < 12; i++) { // every 15 min from 07:00
            int t = 7 * 60 + i * 15;
            String id = "T" + i;
            trips.append("X,").append(id).append(",Weekday,Office,0,\n");
            stopTimes.append(id).append(",FARN,").append(hm(t)).append(',').append(hm(t)).append(",1\n");
            stopTimes.append(id).append(",MIDN,").append(hm(t + 10)).append(',').append(hm(t + 10)).append(",2\n");
            stopTimes.append(id).append(",OFFN,").append(hm(t + 15)).append(',').append(hm(t + 15)).append(",3\n");
        }
        try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
            put(out, "stops.txt", """
                    stop_id,stop_name,stop_lat,stop_lon,location_type,parent_station
                    FAR,Far,40.65,-73.95,1,
                    FARN,Far,40.65,-73.95,,FAR
                    MID,Mid,40.68,-73.98,1,
                    MIDN,Mid,40.68,-73.98,,MID
                    OFF,Office,40.7145,-74.0130,1,
                    OFFN,Office,40.7145,-74.0130,,OFF
                    """);
            put(out, "calendar.txt", "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n"
                    + "Weekday,1,1,1,1,1,0,0,20261101,20270515\n");
            put(out, "trips.txt", trips.toString());
            put(out, "stop_times.txt", stopTimes.toString());
            put(out, "transfers.txt", "from_stop_id,to_stop_id,transfer_type,min_transfer_time\n");
        }

        Map<String, Double> minutes = StationTimesBuilder.build(zip).stream()
                .collect(Collectors.toMap(StationTimesBuilder.Row::id, StationTimesBuilder.Row::minutes));
        double egress = minutes.get("OFF");
        assertThat(egress).isLessThan(3);
        // 15 min of riding + 7.5 min average wait (half of a 15 min headway) + egress walk
        assertThat(minutes.get("FAR")).isCloseTo(15 + 7.5 + egress, org.assertj.core.data.Offset.offset(0.11));
        assertThat(minutes.get("MID")).isCloseTo(5 + 7.5 + egress, org.assertj.core.data.Offset.offset(0.11));
    }

    private static String hm(int minutes) {
        return String.format("%02d:%02d:00", minutes / 60, minutes % 60);
    }

    private static void put(ZipOutputStream out, String name, String body) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(body.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }
}
