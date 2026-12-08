package dev.alphakde.aptdash.web;

import dev.alphakde.aptdash.domain.Listing;
import dev.alphakde.aptdash.domain.ListingRepository;
import dev.alphakde.aptdash.domain.SearchSettingsRepository;
import dev.alphakde.aptdash.service.CommuteService;
import dev.alphakde.aptdash.service.BuildingCheckService;
import dev.alphakde.aptdash.service.IngestService;
import dev.alphakde.aptdash.service.ListingEmailParser;
import dev.alphakde.aptdash.service.ListingEmailParser.ParsedListing;
import dev.alphakde.aptdash.service.ScoringService;
import dev.alphakde.aptdash.service.WatchlistService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/listings")
public class ListingController {
    static final Set<String> STATUSES = Set.of("new", "contacted", "touring", "applied", "passed");

    public record ListingView(Listing listing, double score, boolean passes, Double share, String tier,
                              List<String> reasons, List<String> flags, ScoringService.Building building,
                              Long watchId, ScoringService.Safety safety) {}

    public record NewListing(@NotBlank String address, String url, @Positive int price, Double beds,
                             String description) {}

    /** Fields the user edits by hand. washerDryer: "yes", "no" or "unknown". */
    public record ListingUpdate(String status, String notes, String washerDryer, Boolean gym) {}

    private final ListingRepository repo;
    private final SearchSettingsRepository settings;
    private final ScoringService scoring;
    private final IngestService ingest;
    private final BuildingCheckService buildingChecks;
    private final WatchlistService watchlist;

    public ListingController(ListingRepository repo, SearchSettingsRepository settings, ScoringService scoring,
                             IngestService ingest, BuildingCheckService buildingChecks, WatchlistService watchlist) {
        this.buildingChecks = buildingChecks;
        this.watchlist = watchlist;
        this.repo = repo;
        this.settings = settings;
        this.scoring = scoring;
        this.ingest = ingest;
    }

    @GetMapping
    public List<ListingView> list() {
        var s = settings.current();
        var watched = watchlist.all();
        var all = repo.findAll();
        int[] ranks = ScoringService.crimeRanks(all);
        return all.stream()
                .map(l -> {
                    var r = scoring.score(l, s, ranks);
                    Long watchId = WatchlistService.find(watched, l).map(w -> w.id).orElse(null);
                    return new ListingView(l, r.score(), r.passes(), r.share(), CommuteService.tier(l.commuteMin),
                            r.reasons(), r.flags(), r.building(), watchId, r.safety());
                })
                .sorted(Comparator.comparingDouble(ListingView::score).reversed())
                .toList();
    }

    @PostMapping
    public IngestService.Counts add(@Valid @RequestBody NewListing body) {
        var p = new ParsedListing(body.address(), body.price(), body.beds(), null, body.url(), "manual",
                ListingEmailParser.detectFeatures(body.description()), body.description(), null);
        var counts = ingest.ingest(List.of(p));
        buildingChecks.checkSoon();
        return counts;
    }

    @PatchMapping("/{id}")
    public Listing update(@PathVariable long id, @RequestBody ListingUpdate u) {
        Listing l = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (u.status() != null) {
            if (!STATUSES.contains(u.status())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad status");
            l.status = u.status();
        }
        if (u.notes() != null) l.notes = u.notes();
        if (u.gym() != null) l.gym = u.gym();
        if (u.washerDryer() != null) {
            switch (u.washerDryer()) {
                case "yes" -> { l.washerDryer = true; l.wdConfirmed = true; }
                case "no" -> { l.washerDryer = false; l.wdConfirmed = true; }
                case "unknown" -> { l.washerDryer = null; l.wdConfirmed = false; }
                default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "washerDryer: yes|no|unknown");
            }
        }
        return repo.save(l);
    }
}
