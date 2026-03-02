package com.example.documentsearch.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * DTO for document extraction result
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExtractionResult {

    private boolean success;

    private boolean textExtracted;

    private int imagesExtracted;

    private String errorMessage;

    private long processingTimeMs;
}
