package com.example.documentsearch.service;

import com.example.documentsearch.dto.DocumentStatusResponse;
import com.example.documentsearch.dto.DocumentUploadResponse;
import com.example.documentsearch.dto.ExtractionResult;
import com.example.documentsearch.entity.DocumentMetadata;
import com.example.documentsearch.exception.DocumentProcessingException;
import com.example.documentsearch.repository.DomainReferenceRepository;
import com.example.documentsearch.repository.DocumentMetadataRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Service for handling document ingestion
 */
@Service
@Slf4j
public class DocumentIngestionService {

    @Autowired
    private DocumentMetadataRepository metadataRepository;

    @Autowired
    private TikaExtractionService extractionService;

    @Autowired
    private DomainReferenceRepository domainReferenceRepository;

    /**
     * Process document asynchronously
     *
     * @param file Uploaded file
     * @param regionId Region ID
     * @param iuId Investigation Unit ID
     * @return CompletableFuture with DocumentUploadResponse
     */
    @Async("documentTaskExecutor")
    @Transactional
    public CompletableFuture<DocumentUploadResponse> processDocumentAsync(
            MultipartFile file,
            Integer regionId,
            Integer iuId) {

        long startTime = System.currentTimeMillis();

        try {
            log.info("Processing document: {} for region: {}, IU: {}", file.getOriginalFilename(), regionId, iuId);

            // 1. Validate region and IU
            validateDomainReferences(regionId, iuId);

            // 2. Calculate file hash for deduplication
            String fileHash = calculateMD5(file.getBytes());

            // 3. Check for duplicates
            Optional<DocumentMetadata> existing =
                    metadataRepository.findByFileHashAndRegionId(fileHash, regionId);

            if (existing.isPresent()) {
                log.warn("Duplicate document detected: {} (hash: {})", file.getOriginalFilename(), fileHash);
                return CompletableFuture.completedFuture(
                        DocumentUploadResponse.builder()
                                .success(false)
                                .message("Duplicate document detected")
                                .documentId(existing.get().getId())
                                .status("DUPLICATE")
                                .build()
                );
            }

            // 4. Create metadata record
            DocumentMetadata metadata = DocumentMetadata.builder()
                    .fileName(file.getOriginalFilename())
                    .fileSize(file.getSize())
                    .mimeType(file.getContentType())
                    .fileHash(fileHash)
                    .regionId(regionId)
                    .iuId(iuId)
                    .uploadStatus("PROCESSING")
                    .build();

            metadata = metadataRepository.save(metadata);
            log.info("Created metadata record with ID: {}", metadata.getId());

            // 5. Extract document content and images
            ExtractionResult result = extractionService.extractDocument(
                    file.getInputStream(),
                    file.getOriginalFilename(),
                    metadata.getId(),
                    regionId
            );

            // 6. Update metadata status
            if (result.isSuccess()) {
                metadata.setUploadStatus("COMPLETED");
                log.info("Document processing completed successfully: {}", file.getOriginalFilename());
            } else {
                metadata.setUploadStatus("FAILED");
                metadata.setErrorMessage(result.getErrorMessage());
                log.error("Document processing failed: {} - {}", file.getOriginalFilename(), result.getErrorMessage());
            }
            metadataRepository.save(metadata);

            long totalTime = System.currentTimeMillis() - startTime;

            return CompletableFuture.completedFuture(
                    DocumentUploadResponse.builder()
                            .success(result.isSuccess())
                            .documentId(metadata.getId())
                            .message(result.isSuccess()
                                    ? "Document processed successfully"
                                    : "Document processing failed: " + result.getErrorMessage())
                            .status(metadata.getUploadStatus())
                            .imagesExtracted(result.getImagesExtracted())
                            .processingTimeMs(totalTime)
                            .build()
            );

        } catch (IOException e) {
            log.error("IO error processing document: {}", file.getOriginalFilename(), e);
            return CompletableFuture.completedFuture(
                    DocumentUploadResponse.builder()
                            .success(false)
                            .message("Failed to read document: " + e.getMessage())
                            .status("FAILED")
                            .build()
            );
        } catch (Exception e) {
            log.error("Unexpected error processing document: {}", file.getOriginalFilename(), e);
            return CompletableFuture.completedFuture(
                    DocumentUploadResponse.builder()
                            .success(false)
                            .message("Unexpected error: " + e.getMessage())
                            .status("FAILED")
                            .build()
            );
        }
    }

    /**
     * Get document status by ID
     *
     * @param documentId Document ID
     * @param regionId Region ID
     * @return DocumentStatusResponse
     */
    public DocumentStatusResponse getDocumentStatus(UUID documentId, Integer regionId) {
        Optional<DocumentMetadata> metadata = metadataRepository.findByIdAndRegionId(documentId, regionId);

        if (metadata.isEmpty()) {
            throw new DocumentProcessingException("Document not found: " + documentId);
        }

        DocumentMetadata doc = metadata.get();

        return DocumentStatusResponse.builder()
                .documentId(doc.getId())
                .fileName(doc.getFileName())
                .status(doc.getUploadStatus())
                .errorMessage(doc.getErrorMessage())
                .fileSize(doc.getFileSize())
                .mimeType(doc.getMimeType())
                .createdAt(doc.getCreatedAt())
                .updatedAt(doc.getUpdatedAt())
                .regionId(doc.getRegionId())
                .iuId(doc.getIuId())
                .build();
    }

    /**
     * Calculate MD5 hash of file content
     *
     * @param fileBytes File content as bytes
     * @return MD5 hash as hex string
     */
    private String calculateMD5(byte[] fileBytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(fileBytes);

            // Convert byte array to hex string
            StringBuilder hexString = new StringBuilder();
            for (byte b : digest) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) {
                    hexString.append('0');
                }
                hexString.append(hex);
            }
            return hexString.toString();

        } catch (NoSuchAlgorithmException e) {
            throw new DocumentProcessingException("Failed to calculate file hash", e);
        }
    }

    /**
     * Validate that region and IU references exist
     *
     * @param regionId Region ID
     * @param iuId Investigation Unit ID
     */
    private void validateDomainReferences(Integer regionId, Integer iuId) {
        if (!domainReferenceRepository.existsById(regionId)) {
            throw new IllegalArgumentException("Invalid region ID: " + regionId);
        }
        if (!domainReferenceRepository.existsById(iuId)) {
            throw new IllegalArgumentException("Invalid IU ID: " + iuId);
        }
    }
}
