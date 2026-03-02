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
 * Entity representing extracted images from documents
 * Partitioned by region_id
 */
@Entity
@Table(name = "document_images")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@IdClass(DocumentImage.DocumentImageId.class)
public class DocumentImage {

    @Id
    @Column(name = "id", columnDefinition = "UUID")
    @Builder.Default
    private UUID id = UUID.randomUUID();

    @Id
    @Column(name = "region_id", nullable = false)
    private Integer regionId;

    @Column(name = "metadata_id", nullable = false, columnDefinition = "UUID")
    private UUID metadataId;

    @Column(name = "image_name", length = 255)
    private String imageName;

    @Lob
    @Column(name = "image_data", columnDefinition = "BYTEA")
    private byte[] imageData;

    @Column(name = "mime_type", length = 50)
    private String mimeType;

    @Column(name = "image_size")
    private Long imageSize;

    @Column(name = "extracted_at", nullable = false, updatable = false)
    private LocalDateTime extractedAt;

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        extractedAt = LocalDateTime.now();
        if (imageData != null) {
            imageSize = (long) imageData.length;
        }
    }

    /**
     * Composite primary key class for partitioned table
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DocumentImageId implements Serializable {
        private UUID id;
        private Integer regionId;
    }
}
