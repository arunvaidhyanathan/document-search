package com.example.documentsearch.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Entity representing extracted document content
 * Partitioned by region_id
 */
@Entity
@Table(name = "document_content")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@IdClass(DocumentContent.DocumentContentId.class)
public class DocumentContent {

    @Id
    @Column(name = "id", columnDefinition = "UUID")
    @Builder.Default
    private UUID id = UUID.randomUUID();

    @Id
    @Column(name = "region_id", nullable = false)
    private Integer regionId;

    @Column(name = "metadata_id", nullable = false, columnDefinition = "UUID")
    private UUID metadataId;

    @Column(name = "extracted_text", columnDefinition = "TEXT")
    private String extractedText;

    @Column(name = "page_number")
    @Builder.Default
    private Integer pageNumber = 0;

    @Column(name = "extraction_timestamp", nullable = false, updatable = false)
    private LocalDateTime extractionTimestamp;

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        extractionTimestamp = LocalDateTime.now();
    }

    /**
     * Composite primary key class for partitioned table
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DocumentContentId implements Serializable {
        private UUID id;
        private Integer regionId;
    }
}
