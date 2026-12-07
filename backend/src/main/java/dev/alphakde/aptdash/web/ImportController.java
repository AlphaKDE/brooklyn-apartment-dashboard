package dev.alphakde.aptdash.web;

import dev.alphakde.aptdash.domain.ListingRepository;
import dev.alphakde.aptdash.domain.StabilizedBuildingRepository;
import dev.alphakde.aptdash.service.BuildingCheckService;
import dev.alphakde.aptdash.service.IngestService;
import dev.alphakde.aptdash.service.ListingEmailParser;
import dev.alphakde.aptdash.service.MailImportService;
import dev.alphakde.aptdash.service.MailSyncService;
import dev.alphakde.aptdash.service.StabilizedService;
import dev.alphakde.aptdash.service.ZillowSearchService;
import jakarta.mail.MessagingException;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/import")
public class ImportController {
    public record ImportResult(int found, int added, int updated) {}

    public record Status(boolean gmailConfigured, Map<String, Long> stabilizedBuildings, MailSyncService.AutoPull autoPull,
                         ZillowSearchService.Status zillowSearch) {}

    public record StabilizedResult(String borough, int buildings, int matchingListings) {}

    private final MailImportService mail;
    private final ListingEmailParser parser;
    private final IngestService ingest;
    private final StabilizedService stabilized;
    private final StabilizedBuildingRepository stabilizedRepo;
    private final ListingRepository listingRepo;
    private final MailSyncService mailSync;
    private final BuildingCheckService buildingChecks;
    private final ZillowSearchService zillow;

    public ImportController(MailImportService mail, ListingEmailParser parser, IngestService ingest,
                            StabilizedService stabilized, StabilizedBuildingRepository stabilizedRepo,
                            ListingRepository listingRepo, MailSyncService mailSync,
                            BuildingCheckService buildingChecks, ZillowSearchService zillow) {
        this.zillow = zillow;
        this.buildingChecks = buildingChecks;
        this.listingRepo = listingRepo;
        this.mailSync = mailSync;
        this.mail = mail;
        this.parser = parser;
        this.ingest = ingest;
        this.stabilized = stabilized;
        this.stabilizedRepo = stabilizedRepo;
    }

    @GetMapping("/status")
    public Status status() {
        return new Status(mail.configured(), Map.of(
                "Brooklyn", stabilizedRepo.countByBorough("Brooklyn"),
                "Manhattan", stabilizedRepo.countByBorough("Manhattan")), mailSync.status(), zillow.status());
    }

    @PostMapping("/gmail")
    public ImportResult gmail(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate since)
            throws MessagingException {
        var r = mailSync.pull(since);
        return new ImportResult(r.found(), r.added(), r.updated());
    }

    /** Runs the Zillow search now (1 request per borough of the monthly RapidAPI plan). */
    @PostMapping("/zillow")
    public ZillowSearchService.Result zillow() {
        return zillow.run();
    }

    @PostMapping("/eml")
    public ImportResult eml(@RequestPart("files") List<MultipartFile> files) throws IOException, MessagingException {
        List<ListingEmailParser.ParsedListing> found = new ArrayList<>();
        for (MultipartFile f : files) {
            try (InputStream in = f.getInputStream()) {
                found.addAll(parser.parseEml(in));
            }
        }
        var c = ingest.ingest(found);
        buildingChecks.checkSoon();
        return new ImportResult(found.size(), c.added(), c.updated());
    }

    public record BuildingsResult(int checked, int listings) {}

    /** Re-checks every listing's NYC building record (HPD violations, complaints, 311). Takes a minute. */
    @PostMapping("/buildings")
    public BuildingsResult refreshBuildings() {
        int checked = ingest.refreshBuildings();
        return new BuildingsResult(checked, (int) listingRepo.count());
    }

    @PostMapping("/stabilized/{borough}")
    public StabilizedResult loadStabilized(@PathVariable String borough) throws IOException {
        int n = stabilized.load(borough);
        return new StabilizedResult(borough, n, ingest.rematchStabilized());
    }
}
