package dev.alphakde.aptdash.domain;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ListingRepository extends JpaRepository<Listing, Long> {
    Optional<Listing> findByUnitKey(String unitKey);
}
