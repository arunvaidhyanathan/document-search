package com.example.documentsearch.config;

import org.apache.tika.Tika;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration for Apache Tika
 * Configures PDF parser to extract inline images
 */
@Configuration
public class TikaConfig {

    /**
     * Create a Tika bean for simple text extraction
     */
    @Bean
    public Tika tika() {
        return new Tika();
    }

    /**
     * Create an AutoDetectParser with PDF configuration for image extraction
     */
    @Bean
    public AutoDetectParser tikaParser() {
        return new AutoDetectParser();
    }

    /**
     * PDF Parser configuration to extract inline images
     */
    @Bean
    public PDFParserConfig pdfParserConfig() {
        PDFParserConfig pdfConfig = new PDFParserConfig();

        // Enable extraction of inline images from PDFs
        pdfConfig.setExtractInlineImages(true);

        // Extract only unique inline images to avoid duplicates
        pdfConfig.setExtractUniqueInlineImagesOnly(true);

        // Enable extraction of marked content
        pdfConfig.setExtractMarkedContent(true);

        // Enable OCR if needed (requires Tesseract)
        // pdfConfig.setOcrStrategy(PDFParserConfig.OCR_STRATEGY.AUTO);

        return pdfConfig;
    }

    /**
     * Create a ParseContext with PDF configuration
     */
    @Bean
    public ParseContext parseContext(AutoDetectParser parser, PDFParserConfig pdfConfig) {
        ParseContext context = new ParseContext();
        context.set(Parser.class, parser);
        context.set(PDFParserConfig.class, pdfConfig);
        return context;
    }
}
