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
import java.util.ArrayList;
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

    public record ParsedListing(String address, Integer price, Double beds, Double baths, String url, String source,
                                Map<String, Boolean> features, String raw) {}

    static final Map<String, Pattern> SOURCES = Map.of(
            "streeteasy", Pattern.compile("streeteasy\\.com", Pattern.CASE_INSENSITIVE),
            "zillow", Pattern.compile("zillow\\.com", Pattern.CASE_INSENSITIVE));

    static final Pattern PRICE = Pattern.compile("\\$\\s?(\\d{1,2},\\d{3}|\\d{4,5})(?!\\d)");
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
        return new ParsedListing(
                addr.find() ? addr.group().trim() : null,
                price.find() ? Integer.valueOf(price.group(1).replace(",", "")) : null,
                bedCount,
                baths.find() ? Double.valueOf(baths.group(1)) : null,
                null, null, detectFeatures(text), text.length() > 500 ? text.substring(0, 500) : text);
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
        List<ParsedListing> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Element a : Jsoup.parse(html).select("a[href]")) {
            String href = a.attr("href");
            if (!SOURCES.get(source).matcher(href).find() && !href.contains("click")) continue;
            ParsedListing p = parseCard(cardText(a));
            if (p.price() == null || p.address() == null) continue;
            if (!seen.add(p.address().toLowerCase(Locale.ROOT) + "|" + p.price())) continue;
            out.add(new ParsedListing(p.address(), p.price(), p.beds(), p.baths(), href, source, p.features(), p.raw()));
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
            if (source == null) return List.of();
            String html = htmlBody(msg);
            return html == null ? List.of() : parseHtml(html, source);
        } catch (MessagingException | IOException e) {
            return List.of();
        }
    }

    public List<ParsedListing> parseEml(InputStream in) throws MessagingException {
        return parseMessage(new MimeMessage(Session.getInstance(new Properties()), in));
    }
}
