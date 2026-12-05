package dev.alphakde.aptdash.web;

import dev.alphakde.aptdash.domain.SearchSettings;
import dev.alphakde.aptdash.domain.SearchSettingsRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {
    private final SearchSettingsRepository repo;

    public SettingsController(SearchSettingsRepository repo) {
        this.repo = repo;
    }

    @GetMapping
    public SearchSettings get() {
        return repo.current();
    }

    @PutMapping
    public SearchSettings put(@RequestBody SearchSettings s) {
        s.id = 1L;
        return repo.save(s);
    }
}
