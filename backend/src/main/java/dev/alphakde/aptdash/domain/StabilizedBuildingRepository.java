package dev.alphakde.aptdash.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface StabilizedBuildingRepository extends JpaRepository<StabilizedBuilding, String> {
    @Transactional
    void deleteByBorough(String borough);

    long countByBorough(String borough);
}
