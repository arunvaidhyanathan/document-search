package com.example.documentsearch.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Response DTO for document status
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentStatusResponse {

    private UUID documentId;

    private String fileName;

    private String status;

    private String errorMessage;

    private Long fileSize;

    private String mimeType;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    private Integer regionId;

    private Integer iuId;
}
