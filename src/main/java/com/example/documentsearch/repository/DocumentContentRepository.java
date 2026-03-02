package com.example.documentsearch.repository;

import com.example.documentsearch.entity.DocumentContent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Repository for DocumentContent entity
 */
@Repository
public interface DocumentContentRepository extends JpaRepository<DocumentContent, DocumentContent.DocumentContentId> {

    /**
     * Find all content by metadata ID
     */
    List<DocumentContent> findByMetadataId(UUID metadataId);

    /**
     * Find all content by metadata ID and region ID
     */
    List<DocumentContent> findByMetadataIdAndRegionId(UUID metadataId, Integer regionId);

    /**
     * Delete all content by metadata ID
     */
    void deleteByMetadataId(UUID metadataId);
}
