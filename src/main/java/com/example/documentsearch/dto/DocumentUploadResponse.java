package com.example.documentsearch.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Response DTO for document upload
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentUploadResponse {

    private boolean success;

    private String message;

    private UUID documentId;

    private String status;

    private Integer imagesExtracted;

    private Long processingTimeMs;
}
