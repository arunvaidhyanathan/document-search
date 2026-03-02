package com.example.documentsearch.controller;

import com.example.documentsearch.dto.DocumentStatusResponse;
import com.example.documentsearch.dto.DocumentUploadResponse;
import com.example.documentsearch.service.DocumentIngestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * REST controller for document ingestion and management
 */
@RestController
@RequestMapping("/api/v1/ingest")
@Tag(name = "Document Ingestion", description = "APIs for document upload, extraction, and status tracking")
@Slf4j
public class DocumentIngestionController {

    @Autowired
    private DocumentIngestionService ingestionService;

    /**
     * Upload and process a document
     *
     * @param file Document file to upload
     * @param regionId Region ID for partitioning
     * @param iuId Investigation Unit ID
     * @return DocumentUploadResponse with processing status
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
            summary = "Upload and process a document",
            description = "Upload a document (PDF, DOCX, PPTX, EML, MSG, images) for text extraction and image processing. " +
                    "The document is processed asynchronously and partitioned by region."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "202",
                    description = "Document accepted for processing",
                    content = @Content(schema = @Schema(implementation = DocumentUploadResponse.class))
            ),
            @ApiResponse(responseCode = "400", description = "Invalid request parameters"),
            @ApiResponse(responseCode = "413", description = "File size exceeds maximum limit (100MB)"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public ResponseEntity<DocumentUploadResponse> uploadDocument(
            @Parameter(description = "Document file to upload", required = true)
            @RequestParam("file") MultipartFile file,

            @Parameter(description = "Region ID (1-4)", required = true, example = "1")
            @RequestParam("regionId") Integer regionId,

            @Parameter(description = "Investigation Unit ID", required = true, example = "5")
            @RequestParam("iuId") Integer iuId) {

        log.info("Received document upload request: {} (size: {} bytes, regionId: {}, iuId: {})",
                file.getOriginalFilename(), file.getSize(), regionId, iuId);

        // Validate file
        if (file.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(DocumentUploadResponse.builder()
                            .success(false)
                            .message("File is empty")
                            .status("FAILED")
                            .build());
        }

        // Validate file name
        if (file.getOriginalFilename() == null || file.getOriginalFilename().isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(DocumentUploadResponse.builder()
                            .success(false)
                            .message("File name is required")
                            .status("FAILED")
                            .build());
        }

        // Process document asynchronously
        CompletableFuture<DocumentUploadResponse> futureResponse =
                ingestionService.processDocumentAsync(file, regionId, iuId);

        try {
            // Wait for processing to complete (with timeout)
            DocumentUploadResponse response = futureResponse.get();

            if (response.isSuccess()) {
                return ResponseEntity.status(HttpStatus.CREATED).body(response);
            } else {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
            }

        } catch (Exception e) {
            log.error("Error waiting for document processing", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(DocumentUploadResponse.builder()
                            .success(false)
                            .message("Error processing document: " + e.getMessage())
                            .status("FAILED")
                            .build());
        }
    }

    /**
     * Get document processing status
     *
     * @param documentId Document ID
     * @param regionId Region ID
     * @return DocumentStatusResponse with current status
     */
    @GetMapping("/status/{documentId}")
    @Operation(
            summary = "Get document processing status",
            description = "Retrieve the current processing status of a document by its ID and region"
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Status retrieved successfully",
                    content = @Content(schema = @Schema(implementation = DocumentStatusResponse.class))
            ),
            @ApiResponse(responseCode = "404", description = "Document not found"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    public ResponseEntity<DocumentStatusResponse> getDocumentStatus(
            @Parameter(description = "Document ID", required = true)
            @PathVariable UUID documentId,

            @Parameter(description = "Region ID", required = true, example = "1")
            @RequestParam Integer regionId) {

        log.info("Fetching status for document ID: {} in region: {}", documentId, regionId);

        DocumentStatusResponse status = ingestionService.getDocumentStatus(documentId, regionId);

        return ResponseEntity.ok(status);
    }

    /**
     * Health check endpoint
     */
    @GetMapping("/health")
    @Operation(summary = "Health check", description = "Check if the ingestion service is running")
    @ApiResponse(responseCode = "200", description = "Service is healthy")
    public ResponseEntity<String> healthCheck() {
        return ResponseEntity.ok("Document Ingestion Service is running");
    }
}
