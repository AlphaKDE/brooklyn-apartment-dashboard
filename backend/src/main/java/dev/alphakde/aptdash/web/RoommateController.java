package dev.alphakde.aptdash.web;

import dev.alphakde.aptdash.domain.Roommate;
import dev.alphakde.aptdash.domain.RoommateRepository;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/roommates")
public class RoommateController {
    private final RoommateRepository repo;

    public RoommateController(RoommateRepository repo) {
        this.repo = repo;
    }

    @GetMapping
    public List<Roommate> list() {
        return repo.findAll();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Roommate create(@Valid @RequestBody Roommate r) {
        r.id = null;
        return repo.save(r);
    }

    @PutMapping("/{id}")
    public Roommate update(@PathVariable long id, @Valid @RequestBody Roommate r) {
        if (!repo.existsById(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        r.id = id;
        return repo.save(r);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        repo.deleteById(id);
    }
}
