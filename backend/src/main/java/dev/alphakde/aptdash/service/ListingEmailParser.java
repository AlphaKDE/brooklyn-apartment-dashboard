package dev.alphakde.aptdash.service;

import jakarta.mail.BodyPart;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/**
 * Pulls rental listings out of StreetEasy / Zillow saved-search alert emails. StreetEasy's terms
 * forbid scraping, so the app only reads the alert emails you already receive.
 */
@Component
public class ListingEmailParser {

    /**
     * {@code neighborhood} is the one the email names ("Rental in Clinton Hill ..."), or null.
     * {@code offMarket} is true when the card says the unit is rented or de-listed; {@code seenAt}
     * is when the email arrived, so a newer email wins over an older one.
     */
    public record ParsedListing(String address, Integer price, Double beds, Double baths, String url, String source,
                                Map<String, Boolean> features, String raw, String neighborhood, boolean offMarket,
                                Instant seenAt) {
        public ParsedListing(String address, Integer price, Double beds, Double baths, String url, String source,
                             Map<String, Boolean> features, String raw, String neighborhood) {
            this(address, price, beds, baths, url, source, features, raw, neighborhood, false, null);
        }

        ParsedListing withSource(String url, String source, Instant seenAt) {
            return new ParsedListing(address, price, beds, baths, url, source, features, raw, neighborhood, offMarket, seenAt);
        }
    }

    /** StreetEasy saved-listing updates: "Rented", "De-listed", "OFF-MARKET". */
    static final Pattern OFF_MARKET = Pattern.compile(
            "\\b(?:rented|de-?listed|off[- ]market|no longer available)\\b", Pattern.CASE_INSENSITIVE);

    static final Map<String, Pattern> SOURCES = Map.of(
            "streeteasy", Pattern.compile("streeteasy\\.com", Pattern.CASE_INSENSITIVE),
            "zillow", Pattern.compile("zillow\\.com", Pattern.CASE_INSENSITIVE));

    // Monthly rents only: "$1,250,000" (a sale price) must not read as $1,250.
    static final Pattern PRICE = Pattern.compile("\\$\\s?(\\d{1,2},\\d{3}|\\d{4,5})(?!,?\\d)");
    /** "Rental unit in Bedford-Stuyvesant 1134 Fulton St", "RENTAL IN CLINTON HILL 97 Grand Ave". */
    static final Pattern NEIGHBORHOOD = Pattern.compile(
            "\\b(?:rental(?:\\s+unit)?|condo|co-?op|townhouse|house|apartment|multi-family)\\s+in\\s+"
                    + "([A-Za-z][A-Za-z.'-]*(?:\\s+[A-Za-z][A-Za-z.'-]*){0,4}?)\\s+(?=\\d)",
            Pattern.CASE_INSENSITIVE);
    /** Zillow mail that is not a listing alert: home reports, market updates, newsletters. */
    static final Pattern NOT_AN_ALERT = Pattern.compile(
            "my-home@|market-updates@|zmail@|home report|zestimate|housing market update", Pattern.CASE_INSENSITIVE);
    static final Pattern BEDS = Pattern.compile("(\\d+(?:\\.\\d)?)\\s*(?:bd|beds?|br|bedrooms?)\\b", Pattern.CASE_INSENSITIVE);
    static final Pattern STUDIO = Pattern.compile("\\bstudio\\b", Pattern.CASE_INSENSITIVE);
    static final Pattern BATHS = Pattern.compile("(\\d+(?:\\.\\d)?)\\s*(?:ba|baths?|bathrooms?)\\b", Pattern.CASE_INSENSITIVE);
    static final Pattern ADDRESS = Pattern.compile(
            "\\b\\d+(?:-\\d+)?[A-Z]?\\s+(?:[A-Z0-9][\\w'.]*\\s+){0,4}?"
                    + "(?:St|Street|Ave|Avenue|Av|Pl|Place|Rd|Road|Blvd|Boulevard|Pkwy|Parkway|Ct|Court|Dr|Drive|Ln|Lane"
                    + "|Ter|Terrace|Plz|Plaza|Sq|Square|Way|Row|Walk)\\b\\.?"
                    + "(?:\\s*(?:#|Apt\\.?|Unit)\\s*[\\w-]+)?",
            Pattern.CASE_INSENSITIVE);

    /** Amenity keywords, in a stable order. */
    public static final Map<String, Pattern> FEATURES = new LinkedHashMap<>();

    static {
        FEATURES.put("washerDryer", Pattern.compile("washer\\s*/?\\s*(?:and\\s*)?dryer|\\bw/d\\b|in[- ]unit laundry", Pattern.CASE_INSENSITIVE));
        FEATURES.put("gym", Pattern.compile("\\bgym\\b|fitness", Pattern.CASE_INSENSITIVE));
        FEATURES.put("doorman", Pattern.compile("doorman|concierge", Pattern.CASE_INSENSITIVE));
        FEATURES.put("noFee", Pattern.compile("no[- ]fee", Pattern.CASE_INSENSITIVE));
        FEATURES.put("concession", Pattern.compile("\\d+\\s*(?:months?|mos?)\\s*free|free\\s*month", Pattern.CASE_INSENSITIVE));
        FEATURES.put("newDev", Pattern.compile("new development|new construction|brand[- ]new", Pattern.CASE_INSENSITIVE));
        FEATURES.put("roof", Pattern.compile("roof\\s*(?:deck|top)", Pattern.CASE_INSENSITIVE));
    }

    public static Map<String, Boolean> detectFeatures(String text) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        FEATURES.forEach((k, rx) -> out.put(k, text != null && rx.matcher(text).find()));
        return out;
    }

    /** Price, beds, baths, address and amenities from one listing card's text. */
    public static ParsedListing parseCard(String text) {
        Matcher price = PRICE.matcher(text);
        Matcher beds = BEDS.matcher(text);
        Matcher baths = BATHS.matcher(text);
        boolean hasBeds = beds.find();
        String stripped = BATHS.matcher(BEDS.matcher(PRICE.matcher(text).replaceAll(" ")).replaceAll(" ")).replaceAll(" ");
        Matcher addr = ADDRESS.matcher(stripped);
        Double bedCount = hasBeds ? Double.valueOf(beds.group(1)) : (STUDIO.matcher(text).find() ? 0.0 : null);
        String address = addr.find() ? addr.group().trim() : null;
        return new ParsedListing(
                address,
                price.find() ? Integer.valueOf(price.group(1).replace(",", "")) : null,
                bedCount,
                baths.find() ? Double.valueOf(baths.group(1)) : null,
                null, null, detectFeatures(text), text.length() > 500 ? text.substring(0, 500) : text,
                neighborhood(text, address), OFF_MARKET.matcher(text).find(), null);
    }

    /** The neighborhood named right before the address, title-cased; null if the card names none. */
    static String neighborhood(String text, String address) {
        if (address == null) return null;
        Matcher m = NEIGHBORHOOD.matcher(text);
        while (m.find()) {
            if (text.startsWith(address, m.end())) return titleCase(m.group(1));
        }
        return null;
    }

    static String titleCase(String s) {
        if (!s.equals(s.toUpperCase(Locale.ROOT))) return s;
        StringBuilder out = new StringBuilder(s.length());
        boolean start = true;
        for (char c : s.toLowerCase(Locale.ROOT).toCharArray()) {
            out.append(start ? Character.toUpperCase(c) : c);
            start = c == ' ' || c == '-';
        }
        return out.toString();
    }

    /** Climbs from a listing link until the enclosing block mentions a price. */
    static String cardText(Element anchor) {
        Element node = anchor;
        for (int i = 0; i < 8 && node != null; i++) {
            String text = node.text();
            if (PRICE.matcher(text).find()) return text;
            node = node.parent();
        }
        return anchor.text();
    }

    public List<ParsedListing> parseHtml(String html, String source) {
        return parseHtml(html, source, null);
    }

    List<ParsedListing> parseHtml(String html, String source, Instant seenAt) {
        List<ParsedListing> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Element a : Jsoup.parse(html).select("a[href]")) {
            String href = a.attr("href");
            if (!SOURCES.get(source).matcher(href).find() && !href.contains("click")) continue;
            ParsedListing p = parseCard(cardText(a));
            if (p.price() == null || p.address() == null) continue;
            if (NOT_AN_ALERT.matcher(p.raw()).find()) continue;
            if (!seen.add(p.address().toLowerCase(Locale.ROOT) + "|" + p.price())) continue;
            out.add(p.withSource(href, source, seenAt));
        }
        return out;
    }

    static String sourceOf(Message msg) throws MessagingException {
        StringBuilder sb = new StringBuilder();
        if (msg.getFrom() != null) {
            for (var f : msg.getFrom()) sb.append(f).append(' ');
        }
        sb.append(msg.getSubject());
        for (var e : SOURCES.entrySet()) {
            if (e.getValue().matcher(sb).find()) return e.getKey();
        }
        return null;
    }

    static boolean isNotAnAlert(Message msg) throws MessagingException {
        StringBuilder sb = new StringBuilder();
        if (msg.getFrom() != null) {
            for (var f : msg.getFrom()) sb.append(f).append(' ');
        }
        sb.append(msg.getSubject());
        return NOT_AN_ALERT.matcher(sb).find();
    }

    /** First text/html part, or text/plain wrapped in a pre tag. */
    static String htmlBody(Part part) throws MessagingException, IOException {
        if (part.isMimeType("text/html")) return part.getContent().toString();
        if (part.isMimeType("multipart/*")) {
            Multipart mp = (Multipart) part.getContent();
            String plain = null;
            for (int i = 0; i < mp.getCount(); i++) {
                BodyPart bp = mp.getBodyPart(i);
                String html = htmlBody(bp);
                if (html != null && bp.isMimeType("text/html")) return html;
                if (html != null && plain == null) plain = html;
            }
            return plain;
        }
        if (part.isMimeType("text/plain")) return "<pre>" + part.getContent() + "</pre>";
        return null;
    }

    public List<ParsedListing> parseMessage(Message msg) {
        try {
            String source = sourceOf(msg);
            if (source == null || isNotAnAlert(msg)) return List.of();
            String html = htmlBody(msg);
            Date sent = msg.getReceivedDate() != null ? msg.getReceivedDate() : msg.getSentDate();
            return html == null ? List.of() : parseHtml(html, source, sent == null ? null : sent.toInstant());
        } catch (MessagingException | IOException e) {
            return List.of();
        }
    }

    public List<ParsedListing> parseEml(InputStream in) throws MessagingException {
        return parseMessage(new MimeMessage(Session.getInstance(new Properties()), in));
    }
}
