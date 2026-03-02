package com.example.documentsearch.repository;

import com.example.documentsearch.entity.DocumentMetadata;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository for DocumentMetadata entity
 */
@Repository
public interface DocumentMetadataRepository extends JpaRepository<DocumentMetadata, DocumentMetadata.DocumentMetadataId> {

    /**
     * Find document metadata by file hash and region ID (for deduplication)
     */
    Optional<DocumentMetadata> findByFileHashAndRegionId(String fileHash, Integer regionId);

    /**
     * Find all documents by region ID
     */
    List<DocumentMetadata> findByRegionId(Integer regionId);

    /**
     * Find all documents by IU ID
     */
    List<DocumentMetadata> findByIuId(Integer iuId);

    /**
     * Find all documents by upload status
     */
    List<DocumentMetadata> findByUploadStatus(String uploadStatus);

    /**
     * Find document by ID and region ID
     */
    @Query("SELECT dm FROM DocumentMetadata dm WHERE dm.id = :id AND dm.regionId = :regionId")
    Optional<DocumentMetadata> findByIdAndRegionId(@Param("id") UUID id, @Param("regionId") Integer regionId);

    /**
     * Check if document exists by file hash and region ID
     */
    boolean existsByFileHashAndRegionId(String fileHash, Integer regionId);
}
