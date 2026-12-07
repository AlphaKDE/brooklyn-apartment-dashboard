package dev.alphakde.aptdash.web;

import dev.alphakde.aptdash.domain.ListingRepository;
import dev.alphakde.aptdash.domain.WatchedBuilding;
import dev.alphakde.aptdash.service.WatchlistService;
import dev.alphakde.aptdash.service.WatchlistService.WatchView;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/watchlist")
public class WatchlistController {
    public record Watch(long listingId) {}

    public record NotesUpdate(String notes) {}

    private final WatchlistService watchlist;
    private final ListingRepository listings;

    public WatchlistController(WatchlistService watchlist, ListingRepository listings) {
        this.watchlist = watchlist;
        this.listings = listings;
    }

    @GetMapping
    public List<WatchView> list() {
        return watchlist.views();
    }

    /** Star the building a listing is in. */
    @PostMapping
    public WatchedBuilding watch(@RequestBody Watch body) {
        var l = listings.findById(body.listingId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no such listing"));
        return watchlist.watch(l);
    }

    @PatchMapping("/{id}")
    public WatchedBuilding notes(@PathVariable long id, @RequestBody NotesUpdate body) {
        return watchlist.setNotes(id, body.notes()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unwatch(@PathVariable long id) {
        watchlist.unwatch(id);
    }
}
