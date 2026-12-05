package dev.alphakde.aptdash.domain;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SearchSettingsRepository extends JpaRepository<SearchSettings, Long> {
    default SearchSettings current() {
        return findById(1L).orElseGet(SearchSettings::new);
    }
}
