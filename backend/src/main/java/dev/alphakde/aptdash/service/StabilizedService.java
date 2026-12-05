package dev.alphakde.aptdash.service;

import dev.alphakde.aptdash.domain.StabilizedBuilding;
import dev.alphakde.aptdash.domain.StabilizedBuildingRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

/**
 * Loads the DHCR list of buildings with rent-stabilized units, republished yearly by the Rent
 * Guidelines Board as PDFs sorted by ZIP, street, then building number. A listed building has at
 * least one stabilized unit; it does not mean every apartment in it is stabilized.
 */
@Service
public class StabilizedService {
    public static final Map<String, String> PDF_URLS = Map.of(
            "Brooklyn", "https://rentguidelinesboard.cityofnewyork.us/wp-content/uploads/2026/11/2025-DHCR-Bldg-File-Brooklyn.pdf",
            "Manhattan", "https://rentguidelinesboard.cityofnewyork.us/wp-content/uploads/2026/11/2025-DHCR-Bldg-File-Manhattan.pdf");

    private static final Pattern ROW = Pattern.compile(
            "^(?<zip>1\\d{4})\\s+(?<num>\\d+(?:-\\d+)?[A-Z]?)\\s+(?:TO\\s+\\d+\\S*\\s+)?(?<rest>.+)$");

    private final RestClient http;
    private final StabilizedBuildingRepository repo;

    public StabilizedService(RestClient.Builder builder, StabilizedBuildingRepository repo) {
        this.http = builder.build();
        this.repo = repo;
    }

    /** Normalized "number street" keys from PDF text lines. Text after the street suffix is ignored. */
    public static Set<String> parseLines(List<String> lines) {
        Set<String> keys = new HashSet<>();
        for (String raw : lines) {
            Matcher m = ROW.matcher(raw.trim().toUpperCase(Locale.ROOT));
            if (!m.matches()) continue;
            List<String> street = new ArrayList<>();
            boolean ended = false;
            for (String tok : m.group("rest").split("\\s+")) {
                street.add(tok);
                if (street.size() > 1 && AddressNormalizer.SUFFIXES.containsKey(tok.replaceAll("[.,]$", ""))) {
                    ended = true;
                    break;
                }
            }
            if (!ended && street.size() > 4) street = street.subList(0, 4);
            String key = AddressNormalizer.normalize(m.group("num") + " " + String.join(" ", street));
            if (key != null) keys.add(key);
        }
        return keys;
    }

    public static Set<String> parsePdf(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            return parseLines(text.lines().toList());
        }
    }

    @Transactional
    public int load(String borough) throws IOException {
        String url = PDF_URLS.get(borough);
        if (url == null) throw new IllegalArgumentException("Unknown borough " + borough);
        byte[] pdf = http.get().uri(url).retrieve().body(byte[].class);
        Set<String> keys = parsePdf(pdf);
        replace(borough, keys);
        return keys.size();
    }

    @Transactional
    public void replace(String borough, Set<String> keys) {
        repo.deleteByBorough(borough);
        repo.flush();
        repo.saveAll(keys.stream().map(k -> new StabilizedBuilding(k, borough)).toList());
    }

    public Set<String> keys() {
        Set<String> out = new HashSet<>();
        repo.findAll().forEach(b -> out.add(b.buildingKey));
        return out;
    }
}
