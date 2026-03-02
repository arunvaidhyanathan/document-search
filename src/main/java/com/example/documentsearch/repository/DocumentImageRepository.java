package com.example.documentsearch.repository;

import com.example.documentsearch.entity.DocumentImage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Repository for DocumentImage entity
 */
@Repository
public interface DocumentImageRepository extends JpaRepository<DocumentImage, DocumentImage.DocumentImageId> {

    /**
     * Find all images by metadata ID
     */
    List<DocumentImage> findByMetadataId(UUID metadataId);

    /**
     * Find all images by metadata ID and region ID
     */
    List<DocumentImage> findByMetadataIdAndRegionId(UUID metadataId, Integer regionId);

    /**
     * Count images by metadata ID
     */
    long countByMetadataId(UUID metadataId);

    /**
     * Delete all images by metadata ID
     */
    void deleteByMetadataId(UUID metadataId);
}
