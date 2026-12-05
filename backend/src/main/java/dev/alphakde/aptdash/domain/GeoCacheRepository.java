package dev.alphakde.aptdash.domain;

import org.springframework.data.jpa.repository.JpaRepository;

public interface GeoCacheRepository extends JpaRepository<GeoCacheEntry, String> {}
