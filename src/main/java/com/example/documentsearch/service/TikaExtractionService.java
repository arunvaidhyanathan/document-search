package com.example.documentsearch.service;

import com.example.documentsearch.dto.ExtractionResult;
import com.example.documentsearch.entity.DocumentContent;
import com.example.documentsearch.entity.DocumentImage;
import com.example.documentsearch.exception.DocumentProcessingException;
import com.example.documentsearch.repository.DocumentContentRepository;
import com.example.documentsearch.repository.DocumentImageRepository;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.IOUtils;
import org.apache.tika.exception.TikaException;
import org.apache.tika.extractor.EmbeddedDocumentExtractor;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.xml.sax.ContentHandler;
import org.xml.sax.SAXException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Service for extracting text and images from documents using Apache Tika
 */
@Service
@Slf4j
public class TikaExtractionService {

    @Autowired
    private AutoDetectParser tikaParser;

    @Autowired
    private ParseContext parseContext;

    @Autowired
    private DocumentContentRepository contentRepository;

    @Autowired
    private DocumentImageRepository imageRepository;

    /**
     * Extract document content and embedded images
     *
     * @param inputStream Document input stream
     * @param fileName Original file name
     * @param metadataId Document metadata ID
     * @param regionId Region ID for partitioning
     * @return ExtractionResult with extraction details
     */
    @Transactional
    public ExtractionResult extractDocument(
            InputStream inputStream,
            String fileName,
            UUID metadataId,
            Integer regionId) {

        long startTime = System.currentTimeMillis();
        AtomicInteger imageCounter = new AtomicInteger(0);

        try {
            log.info("Starting extraction for document: {} (metadata_id: {})", fileName, metadataId);

            // Read input stream into byte array to allow multiple reads
            byte[] fileBytes = IOUtils.toByteArray(inputStream);

            // Create metadata object
            Metadata metadata = new Metadata();
            metadata.set(Metadata.RESOURCE_NAME_KEY, fileName);

            // Create content handler with no limit
            BodyContentHandler textHandler = new BodyContentHandler(-1);

            // Create custom parse context with embedded document extractor
            ParseContext customContext = new ParseContext();
            customContext.set(org.apache.tika.parser.Parser.class, tikaParser);

            // Set custom embedded document extractor for handling images
            CustomEmbeddedDocumentExtractor embeddedExtractor =
                    new CustomEmbeddedDocumentExtractor(metadataId, regionId, imageCounter);
            customContext.set(EmbeddedDocumentExtractor.class, embeddedExtractor);

            // Parse the document
            try (InputStream stream = new ByteArrayInputStream(fileBytes)) {
                tikaParser.parse(stream, textHandler, metadata, customContext);
            }

            // Extract text content
            String extractedText = textHandler.toString();

            // Save extracted text to database
            if (extractedText != null && !extractedText.trim().isEmpty()) {
                DocumentContent content = DocumentContent.builder()
                        .metadataId(metadataId)
                        .extractedText(extractedText)
                        .regionId(regionId)
                        .pageNumber(0)
                        .build();

                contentRepository.save(content);
                log.info("Saved extracted text for document: {} (length: {} chars)", fileName, extractedText.length());
            } else {
                log.warn("No text content extracted from document: {}", fileName);
            }

            long processingTime = System.currentTimeMillis() - startTime;

            return ExtractionResult.builder()
                    .success(true)
                    .textExtracted(!extractedText.trim().isEmpty())
                    .imagesExtracted(imageCounter.get())
                    .processingTimeMs(processingTime)
                    .build();

        } catch (TikaException | SAXException | IOException e) {
            log.error("Error extracting document: {}", fileName, e);
            long processingTime = System.currentTimeMillis() - startTime;

            return ExtractionResult.builder()
                    .success(false)
                    .textExtracted(false)
                    .imagesExtracted(0)
                    .errorMessage(e.getMessage())
                    .processingTimeMs(processingTime)
                    .build();
        }
    }

    /**
     * Custom embedded document extractor for handling images
     */
    private class CustomEmbeddedDocumentExtractor implements EmbeddedDocumentExtractor {

        private final UUID metadataId;
        private final Integer regionId;
        private final AtomicInteger imageCounter;

        public CustomEmbeddedDocumentExtractor(UUID metadataId, Integer regionId, AtomicInteger imageCounter) {
            this.metadataId = metadataId;
            this.regionId = regionId;
            this.imageCounter = imageCounter;
        }

        @Override
        public boolean shouldParseEmbedded(Metadata metadata) {
            // Parse all embedded documents
            return true;
        }

        @Override
        public void parseEmbedded(
                InputStream stream,
                ContentHandler handler,
                Metadata metadata,
                boolean outputHtml) throws SAXException, IOException {

            String contentType = metadata.get("Content-Type");

            // Check if the embedded document is an image
            if (contentType != null && contentType.startsWith("image/")) {
                try {
                    // Read image data
                    byte[] imageData = IOUtils.toByteArray(stream);

                    // Generate image name
                    String imageName = metadata.get(Metadata.RESOURCE_NAME_KEY);
                    if (imageName == null || imageName.isEmpty()) {
                        imageName = "image_" + imageCounter.incrementAndGet();
                    } else {
                        imageCounter.incrementAndGet();
                    }

                    // Save image to database
                    DocumentImage image = DocumentImage.builder()
                            .metadataId(metadataId)
                            .imageName(imageName)
                            .imageData(imageData)
                            .mimeType(contentType)
                            .imageSize((long) imageData.length)
                            .regionId(regionId)
                            .build();

                    imageRepository.save(image);

                    log.info("Extracted and saved image: {} (size: {} bytes, type: {})",
                            imageName, imageData.length, contentType);

                } catch (Exception e) {
                    log.error("Error saving extracted image: {}", e.getMessage(), e);
                }
            } else {
                log.debug("Skipping non-image embedded document: {}", contentType);
            }
        }
    }
}
