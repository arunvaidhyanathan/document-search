package com.example.documentsearch.repository;

import com.example.documentsearch.entity.DomainReference;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Repository for DomainReference entity
 */
@Repository
public interface DomainReferenceRepository extends JpaRepository<DomainReference, Integer> {

    /**
     * Find domain reference by type and code
     */
    Optional<DomainReference> findByTypeAndCode(String type, String code);

    /**
     * Find all active domain references by type
     */
    List<DomainReference> findByTypeAndActiveTrue(String type);

    /**
     * Check if a domain reference exists by type and code
     */
    boolean existsByTypeAndCode(String type, String code);
}
