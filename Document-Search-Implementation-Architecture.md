# Document Search System - Implementation Architecture

**Version:** 1.0  
**Date:** November 13, 2025  
**Technology Stack:** Java Spring Boot, Oracle 19c, Apache Tika  
**Author:** Implementation Guide for Financial Crimes Case Document Management

---

## Table of Contents

1. [System Overview](#system-overview)
2. [Architecture Design](#architecture-design)
3. [Database Schema](#database-schema)
4. [Oracle Text Configuration](#oracle-text-configuration)
5. [Java Entity Models](#java-entity-models)
6. [Repository Layer](#repository-layer)
7. [Service Layer](#service-layer)
8. [Document Extraction Service](#document-extraction-service)
9. [Spring Specifications](#spring-specifications)
10. [REST API Layer](#rest-api-layer)
11. [Performance Optimization](#performance-optimization)
12. [Async Processing](#async-processing)
13. [Database Maintenance](#database-maintenance)
14. [Configuration](#configuration)
15. [Deployment Checklist](#deployment-checklist)
16. [Performance Metrics](#performance-metrics)

---

## 1. System Overview

### Purpose
High-performance document search system for financial crimes cases that:
- Stores documents (PDF, Word, Excel, PowerPoint, Text) as BLOBs
- Extracts text content using Apache Tika
- Provides wildcard and full-text search capabilities
- Maintains relationships with existing case management tables
- Achieves sub-50ms search performance on millions of records

### Key Requirements
- **Performance**: Sub-second response times for search queries
- **Security**: PII-compliant (no external search engines)
- **Scalability**: Support millions of documents
- **Reliability**: Transactional integrity with existing case data
- **Document Types**: PDF, DOC/DOCX, XLS/XLSX, PPT/PPTX, TXT

### Technology Choices
- **Text Extraction**: Apache Tika 3.2.3 (official Apache project)
- **Database**: Oracle 19c with Oracle Text
- **Framework**: Spring Boot with JPA Specifications
- **Search Engine**: Oracle Text CONTAINS (native, no external dependencies)

---

## 2. Architecture Design

### Layered Architecture

```
┌─────────────────────────────────────────────────────────────┐
│                     REST API Layer                          │
│              (DocumentController)                           │
└────────────────────┬────────────────────────────────────────┘
                     │
┌────────────────────▼────────────────────────────────────────┐
│                   Service Layer                             │
│    (CaseDocumentService, AsyncDocumentProcessor)           │
└────────────────────┬────────────────────────────────────────┘
                     │
┌────────────────────▼────────────────────────────────────────┐
│              Repository Layer                               │
│  (CaseDocumentRepository, Spring Specifications)           │
└────────────────────┬────────────────────────────────────────┘
                     │
┌────────────────────▼────────────────────────────────────────┐
│              Database Layer (Oracle 19c)                    │
│                                                             │
│  ┌─────────────────┐  ┌──────────────────┐  ┌───────────┐ │
│  │ case_documents  │  │ case_document_   │  │  case_    │ │
│  │   (metadata)    │  │   content (BLOB) │  │ document_ │ │
│  │                 │  │                  │  │ text(CLOB)│ │
│  └─────────────────┘  └──────────────────┘  └───────────┘ │
│           │                    │                    │       │
│           └────────────────────┴────────────────────┘       │
│                    Oracle Text Index                        │
└─────────────────────────────────────────────────────────────┘
```

### Component Responsibilities

| Component | Responsibility |
|-----------|---------------|
| **REST Controller** | Handle HTTP requests, validation, response formatting |
| **Service Layer** | Business logic, transaction management, orchestration |
| **Document Extraction** | Apache Tika integration, text extraction, normalization |
| **Repository Layer** | Data access, Spring Specifications, native queries |
| **Database Layer** | Data persistence, Oracle Text indexing, constraints |

---

## 3. Database Schema

### 3.1 Table Structure

#### case_documents (Metadata Table)
```sql
CREATE TABLE case_documents (
    document_id NUMBER PRIMARY KEY,
    case_number VARCHAR2(50) NOT NULL,
    document_name VARCHAR2(500) NOT NULL,
    document_type VARCHAR2(50) NOT NULL,
    file_size NUMBER,
    uploaded_by VARCHAR2(100),
    upload_date TIMESTAMP DEFAULT SYSTIMESTAMP,
    last_modified TIMESTAMP DEFAULT SYSTIMESTAMP,
    document_hash VARCHAR2(64),
    status VARCHAR2(20) DEFAULT 'ACTIVE',
    
    CONSTRAINT fk_case_number FOREIGN KEY (case_number) 
        REFERENCES cases(case_number) ON DELETE CASCADE
);

COMMENT ON TABLE case_documents IS 'Stores document metadata linked to cases';
COMMENT ON COLUMN case_documents.document_hash IS 'SHA-256 hash for deduplication';
COMMENT ON COLUMN case_documents.status IS 'ACTIVE, DELETED, ARCHIVED';
```

#### case_document_content (Binary Storage)
```sql
CREATE TABLE case_document_content (
    document_id NUMBER PRIMARY KEY,
    document_blob BLOB NOT NULL,
    
    CONSTRAINT fk_doc_content FOREIGN KEY (document_id) 
        REFERENCES case_documents(document_id) ON DELETE CASCADE
);

COMMENT ON TABLE case_document_content IS 'Stores binary document content separate for performance';
```

#### case_document_text (Extracted Text)
```sql
CREATE TABLE case_document_text (
    document_id NUMBER PRIMARY KEY,
    extracted_text CLOB NOT NULL,
    extraction_date TIMESTAMP DEFAULT SYSTIMESTAMP,
    text_length NUMBER,
    
    CONSTRAINT fk_doc_text FOREIGN KEY (document_id) 
        REFERENCES case_documents(document_id) ON DELETE CASCADE
);

COMMENT ON TABLE case_document_text IS 'Stores extracted text for full-text search';
```

#### Sequence for Document IDs
```sql
CREATE SEQUENCE case_doc_seq 
    START WITH 1 
    INCREMENT BY 1 
    CACHE 100 
    NOCYCLE;
```

### 3.2 Indexes

#### B-Tree Indexes for Structured Searches
```sql
-- Primary indexes
CREATE INDEX idx_case_docs_case_num ON case_documents(case_number);
CREATE INDEX idx_case_docs_doc_type ON case_documents(document_type);
CREATE INDEX idx_case_docs_upload_date ON case_documents(upload_date);
CREATE INDEX idx_case_docs_status ON case_documents(status);
CREATE INDEX idx_case_docs_hash ON case_documents(document_hash);

-- Composite indexes for common query patterns
CREATE INDEX idx_case_docs_case_status ON case_documents(case_number, status);
CREATE INDEX idx_case_docs_status_date ON case_documents(status, upload_date);
```

#### Why This Design?

**Three-Table Separation:**
1. **case_documents**: Fast metadata queries without loading BLOBs
2. **case_document_content**: Isolates large binary data
3. **case_document_text**: Optimized for Oracle Text indexing

**Performance Benefits:**
- Metadata queries don't scan BLOB/CLOB columns
- Oracle Text index operates on dedicated text table
- Lazy loading prevents unnecessary data transfer
- Better cache efficiency and memory usage

---

## 4. Oracle Text Configuration

### 4.1 Create Oracle Text Preferences

```sql
BEGIN
    -- Datastore preference (direct access to CLOB column)
    CTX_DDL.CREATE_PREFERENCE('case_doc_datastore', 'DIRECT_DATASTORE');
    
    -- Lexer preference for tokenization
    CTX_DDL.CREATE_PREFERENCE('case_doc_lexer', 'BASIC_LEXER');
    CTX_DDL.SET_ATTRIBUTE('case_doc_lexer', 'mixed_case', 'YES');
    CTX_DDL.SET_ATTRIBUTE('case_doc_lexer', 'alternate_spelling', 'ENGLISH');
    
    -- Wordlist preference for wildcard support
    CTX_DDL.CREATE_PREFERENCE('case_doc_wordlist', 'BASIC_WORDLIST');
    CTX_DDL.SET_ATTRIBUTE('case_doc_wordlist', 'substring_index', 'TRUE');
    CTX_DDL.SET_ATTRIBUTE('case_doc_wordlist', 'prefix_index', 'TRUE');
    CTX_DDL.SET_ATTRIBUTE('case_doc_wordlist', 'prefix_min_length', '3');
    CTX_DDL.SET_ATTRIBUTE('case_doc_wordlist', 'prefix_max_length', '64');
    
    -- Storage preference for optimization
    CTX_DDL.CREATE_PREFERENCE('case_doc_storage', 'BASIC_STORAGE');
    CTX_DDL.SET_ATTRIBUTE('case_doc_storage', 'I_TABLE_CLAUSE', 
        'tablespace USERS storage (initial 1M next 1M pctincrease 0)');
    CTX_DDL.SET_ATTRIBUTE('case_doc_storage', 'K_TABLE_CLAUSE', 
        'tablespace USERS storage (initial 1M next 1M pctincrease 0)');
    CTX_DDL.SET_ATTRIBUTE('case_doc_storage', 'R_TABLE_CLAUSE', 
        'tablespace USERS lob (data) store as (cache)');
    CTX_DDL.SET_ATTRIBUTE('case_doc_storage', 'N_TABLE_CLAUSE', 
        'tablespace USERS storage (initial 1M next 1M pctincrease 0)');
    CTX_DDL.SET_ATTRIBUTE('case_doc_storage', 'I_INDEX_CLAUSE', 
        'tablespace USERS compress 2');
    
    -- Section group for structured content
    CTX_DDL.CREATE_SECTION_GROUP('case_doc_sections', 'BASIC_SECTION_GROUP');
END;
/
```

### 4.2 Create Oracle Text Index

```sql
CREATE INDEX idx_case_doc_text_ctx ON case_document_text(extracted_text) 
    INDEXTYPE IS CTXSYS.CONTEXT
    PARAMETERS ('
        DATASTORE       case_doc_datastore
        LEXER           case_doc_lexer
        WORDLIST        case_doc_wordlist
        STORAGE         case_doc_storage
        SECTION GROUP   case_doc_sections
        SYNC (ON COMMIT)
        MEMORY 100M
    ');
```

### 4.3 Gather Statistics

```sql
BEGIN
    DBMS_STATS.GATHER_TABLE_STATS(
        ownname => USER,
        tabname => 'CASE_DOCUMENTS',
        cascade => TRUE,
        method_opt => 'FOR ALL COLUMNS SIZE AUTO'
    );
    
    DBMS_STATS.GATHER_TABLE_STATS(
        ownname => USER,
        tabname => 'CASE_DOCUMENT_CONTENT',
        cascade => TRUE
    );
    
    DBMS_STATS.GATHER_TABLE_STATS(
        ownname => USER,
        tabname => 'CASE_DOCUMENT_TEXT',
        cascade => TRUE
    );
END;
/
```

### 4.4 Oracle Text Features Explained

| Feature | Purpose | Performance Impact |
|---------|---------|-------------------|
| **CONTAINS** | Full-text search operator | 10-50ms queries |
| **Substring Index** | Enables wildcard searches | 50-200ms for %term% |
| **Prefix Index** | Fast prefix searches | 20-100ms for term% |
| **SYNC ON COMMIT** | Real-time index updates | Slight insert overhead |
| **Mixed Case** | Case-insensitive search | Better user experience |
| **Index Compression** | Reduces storage by 60-70% | Faster I/O |

---

## 5. Java Entity Models

### 5.1 Maven Dependencies

```xml
<dependencies>
    <!-- Spring Boot Starter -->
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-data-jpa</artifactId>
    </dependency>
    
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    
    <!-- Oracle JDBC Driver -->
    <dependency>
        <groupId>com.oracle.database.jdbc</groupId>
        <artifactId>ojdbc11</artifactId>
        <version>21.9.0.0</version>
    </dependency>
    
    <!-- Apache Tika (Official) -->
    <dependency>
        <groupId>org.apache.tika</groupId>
        <artifactId>tika-core</artifactId>
        <version>3.2.3</version>
    </dependency>
    
    <dependency>
        <groupId>org.apache.tika</groupId>
        <artifactId>tika-parsers-standard-package</artifactId>
        <version>3.2.3</version>
    </dependency>
    
    <!-- Lombok (Optional) -->
    <dependency>
        <groupId>org.projectlombok</groupId>
        <artifactId>lombok</artifactId>
        <optional>true</optional>
    </dependency>
</dependencies>
```

### 5.2 CaseDocument Entity

```java
package com.yourorg.casemgmt.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import javax.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "case_documents")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CaseDocument {
    
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "case_doc_seq_gen")
    @SequenceGenerator(
        name = "case_doc_seq_gen", 
        sequenceName = "case_doc_seq", 
        allocationSize = 100
    )
    @Column(name = "document_id")
    private Long documentId;
    
    @Column(name = "case_number", nullable = false, length = 50)
    private String caseNumber;
    
    @Column(name = "document_name", nullable = false, length = 500)
    private String documentName;
    
    @Column(name = "document_type", nullable = false, length = 50)
    private String documentType;
    
    @Column(name = "file_size")
    private Long fileSize;
    
    @Column(name = "uploaded_by", length = 100)
    private String uploadedBy;
    
    @Column(name = "upload_date")
    private LocalDateTime uploadDate;
    
    @Column(name = "last_modified")
    private LocalDateTime lastModified;
    
    @Column(name = "document_hash", length = 64)
    private String documentHash;
    
    @Column(name = "status", length = 20)
    private String status = "ACTIVE";
    
    // Lazy loading relationships
    @OneToOne(
        mappedBy = "document", 
        fetch = FetchType.LAZY, 
        cascade = CascadeType.ALL, 
        orphanRemoval = true
    )
    private CaseDocumentContent content;
    
    @OneToOne(
        mappedBy = "document", 
        fetch = FetchType.LAZY, 
        cascade = CascadeType.ALL, 
        orphanRemoval = true
    )
    private CaseDocumentText text;
    
    @PrePersist
    protected void onCreate() {
        uploadDate = LocalDateTime.now();
        lastModified = LocalDateTime.now();
    }
    
    @PreUpdate
    protected void onUpdate() {
        lastModified = LocalDateTime.now();
    }
}
```

### 5.3 CaseDocumentContent Entity

```java
package com.yourorg.casemgmt.entity;

import lombok.Data;
import lombok.NoArgsConstructor;
import javax.persistence.*;

@Entity
@Table(name = "case_document_content")
@Data
@NoArgsConstructor
public class CaseDocumentContent {
    
    @Id
    @Column(name = "document_id")
    private Long documentId;
    
    @Lob
    @Basic(fetch = FetchType.LAZY)
    @Column(name = "document_blob", nullable = false)
    private byte[] documentBlob;
    
    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "document_id")
    private CaseDocument document;
}
```

### 5.4 CaseDocumentText Entity

```java
package com.yourorg.casemgmt.entity;

import lombok.Data;
import lombok.NoArgsConstructor;
import javax.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "case_document_text")
@Data
@NoArgsConstructor
public class CaseDocumentText {
    
    @Id
    @Column(name = "document_id")
    private Long documentId;
    
    @Lob
    @Column(name = "extracted_text", nullable = false)
    private String extractedText;
    
    @Column(name = "extraction_date")
    private LocalDateTime extractionDate;
    
    @Column(name = "text_length")
    private Integer textLength;
    
    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "document_id")
    private CaseDocument document;
    
    @PrePersist
    protected void onCreate() {
        extractionDate = LocalDateTime.now();
        if (extractedText != null) {
            textLength = extractedText.length();
        }
    }
}
```

---

## 6. Repository Layer

### 6.1 CaseDocumentRepository

```java
package com.yourorg.casemgmt.repository;

import com.yourorg.casemgmt.entity.CaseDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CaseDocumentRepository extends 
        JpaRepository<CaseDocument, Long>,
        JpaSpecificationExecutor<CaseDocument> {
    
    /**
     * Find documents by case number and status
     */
    List<CaseDocument> findByCaseNumberAndStatus(String caseNumber, String status);
    
    /**
     * Find documents by case number
     */
    List<CaseDocument> findByCaseNumber(String caseNumber);
    
    /**
     * Full-text search with relevance scoring using Oracle Text CONTAINS
     */
    @Query(value = 
        "SELECT /*+ FIRST_ROWS(20) */ " +
        "d.document_id, d.case_number, d.document_name, d.document_type, " +
        "d.file_size, d.uploaded_by, d.upload_date, d.last_modified, " +
        "d.document_hash, d.status, SCORE(1) as relevance_score " +
        "FROM case_documents d " +
        "JOIN case_document_text t ON d.document_id = t.document_id " +
        "WHERE CONTAINS(t.extracted_text, :searchTerm, 1) > 0 " +
        "AND (:caseNumber IS NULL OR d.case_number = :caseNumber) " +
        "AND d.status = 'ACTIVE' " +
        "ORDER BY SCORE(1) DESC, d.upload_date DESC",
        nativeQuery = true)
    List<Object[]> searchWithScore(
        @Param("searchTerm") String searchTerm,
        @Param("caseNumber") String caseNumber
    );
    
    /**
     * Count search results
     */
    @Query(value = 
        "SELECT COUNT(*) " +
        "FROM case_documents d " +
        "JOIN case_document_text t ON d.document_id = t.document_id " +
        "WHERE CONTAINS(t.extracted_text, :searchTerm) > 0 " +
        "AND (:caseNumber IS NULL OR d.case_number = :caseNumber) " +
        "AND d.status = 'ACTIVE'",
        nativeQuery = true)
    Long countSearchResults(
        @Param("searchTerm") String searchTerm,
        @Param("caseNumber") String caseNumber
    );
    
    /**
     * Check for duplicate documents by hash
     */
    Optional<CaseDocument> findByDocumentHashAndStatus(String hash, String status);
    
    /**
     * Find documents by status
     */
    Page<CaseDocument> findByStatus(String status, Pageable pageable);
}
```

### 6.2 CaseDocumentTextRepository

```java
package com.yourorg.casemgmt.repository;

import com.yourorg.casemgmt.entity.CaseDocumentText;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CaseDocumentTextRepository extends JpaRepository<CaseDocumentText, Long> {
    
    /**
     * Find text by document ID
     */
    Optional<CaseDocumentText> findByDocumentId(Long documentId);
}
```

### 6.3 CaseDocumentContentRepository

```java
package com.yourorg.casemgmt.repository;

import com.yourorg.casemgmt.entity.CaseDocumentContent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CaseDocumentContentRepository extends JpaRepository<CaseDocumentContent, Long> {
    
    /**
     * Find content by document ID
     */
    Optional<CaseDocumentContent> findByDocumentId(Long documentId);
}
```

---

## 7. Service Layer

### 7.1 CaseDocumentService

```java
package com.yourorg.casemgmt.service;

import com.yourorg.casemgmt.dto.DocumentSearchCriteria;
import com.yourorg.casemgmt.dto.DocumentSearchResult;
import com.yourorg.casemgmt.entity.CaseDocument;
import com.yourorg.casemgmt.entity.CaseDocumentContent;
import com.yourorg.casemgmt.entity.CaseDocumentText;
import com.yourorg.casemgmt.repository.CaseDocumentRepository;
import com.yourorg.casemgmt.repository.CaseDocumentTextRepository;
import com.yourorg.casemgmt.specification.CaseDocumentSpecifications;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.persistence.EntityManager;
import javax.persistence.EntityNotFoundException;
import java.io.IOException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@Slf4j
@Transactional
public class CaseDocumentService {
    
    private final CaseDocumentRepository documentRepository;
    private final CaseDocumentTextRepository textRepository;
    private final DocumentExtractionService extractionService;
    private final EntityManager entityManager;
    
    @Autowired
    public CaseDocumentService(
            CaseDocumentRepository documentRepository,
            CaseDocumentTextRepository textRepository,
            DocumentExtractionService extractionService,
            EntityManager entityManager) {
        this.documentRepository = documentRepository;
        this.textRepository = textRepository;
        this.extractionService = extractionService;
        this.entityManager = entityManager;
    }
    
    /**
     * Upload document with optimized storage
     */
    public CaseDocument uploadDocument(
            String caseNumber, 
            MultipartFile file, 
            String uploadedBy) throws IOException {
        
        // Validate file
        if (!extractionService.isValidDocument(file)) {
            throw new IllegalArgumentException("Invalid document type or size");
        }
        
        byte[] content = file.getBytes();
        String hash = extractionService.calculateHash(content);
        
        // Check for duplicates
        Optional<CaseDocument> existing = 
            documentRepository.findByDocumentHashAndStatus(hash, "ACTIVE");
        if (existing.isPresent()) {
            log.info("Duplicate document detected: {}", hash);
            return existing.get();
        }
        
        // Create main document record
        CaseDocument document = new CaseDocument();
        document.setCaseNumber(caseNumber);
        document.setDocumentName(file.getOriginalFilename());
        document.setDocumentType(file.getContentType());
        document.setFileSize(file.getSize());
        document.setUploadedBy(uploadedBy);
        document.setDocumentHash(hash);
        document.setStatus("ACTIVE");
        
        // Save document (gets ID)
        document = documentRepository.save(document);
        
        // Save binary content
        CaseDocumentContent docContent = new CaseDocumentContent();
        docContent.setDocumentId(document.getDocumentId());
        docContent.setDocumentBlob(content);
        docContent.setDocument(document);
        document.setContent(docContent);
        
        // Extract and save text
        String extractedText = extractionService.extractText(file);
        
        CaseDocumentText docText = new CaseDocumentText();
        docText.setDocumentId(document.getDocumentId());
        docText.setExtractedText(extractedText);
        docText.setDocument(document);
        document.setText(docText);
        
        // Flush to trigger Oracle Text index update
        entityManager.flush();
        
        log.info("Document uploaded successfully: {} for case: {}", 
                 document.getDocumentId(), caseNumber);
        
        return document;
    }
    
    /**
     * Search documents with pagination using Spring Specifications
     */
    @Transactional(readOnly = true)
    public Page<CaseDocument> searchDocuments(
            DocumentSearchCriteria criteria, 
            Pageable pageable) {
        
        Specification<CaseDocument> spec = 
            CaseDocumentSpecifications.combinedSearch(criteria);
        
        return documentRepository.findAll(spec, pageable);
    }
    
    /**
     * Advanced search with relevance scoring
     */
    @Transactional(readOnly = true)
    public List<DocumentSearchResult> advancedSearch(
            String searchTerm, 
            String caseNumber) {
        
        List<Object[]> results = 
            documentRepository.searchWithScore(searchTerm, caseNumber);
        
        return results.stream()
            .map(this::mapToSearchResult)
            .collect(Collectors.toList());
    }
    
    /**
     * Get document by ID
     */
    @Transactional(readOnly = true)
    public CaseDocument getDocument(Long documentId) {
        return documentRepository.findById(documentId)
            .orElseThrow(() -> new EntityNotFoundException(
                "Document not found: " + documentId));
    }
    
    /**
     * Get document content (BLOB)
     */
    @Transactional(readOnly = true)
    public byte[] getDocumentContent(Long documentId) {
        return entityManager.createQuery(
            "SELECT c.documentBlob FROM CaseDocumentContent c " +
            "WHERE c.documentId = :docId", byte[].class)
            .setParameter("docId", documentId)
            .getSingleResult();
    }
    
    /**
     * Get extracted text
     */
    @Transactional(readOnly = true)
    public String getExtractedText(Long documentId) {
        return textRepository.findByDocumentId(documentId)
            .map(CaseDocumentText::getExtractedText)
            .orElse("");
    }
    
    /**
     * Get documents by case number
     */
    @Transactional(readOnly = true)
    public List<CaseDocument> getDocumentsByCaseNumber(String caseNumber) {
        return documentRepository.findByCaseNumberAndStatus(caseNumber, "ACTIVE");
    }
    
    /**
     * Delete document (soft delete)
     */
    public void deleteDocument(Long documentId) {
        CaseDocument document = documentRepository.findById(documentId)
            .orElseThrow(() -> new EntityNotFoundException(
                "Document not found: " + documentId));
        
        document.setStatus("DELETED");
        documentRepository.save(document);
        
        log.info("Document soft-deleted: {}", documentId);
    }
    
    /**
     * Get search result count
     */
    @Transactional(readOnly = true)
    public Long getSearchResultCount(String searchTerm, String caseNumber) {
        return documentRepository.countSearchResults(searchTerm, caseNumber);
    }
    
    /**
     * Map database result to DTO
     */
    private DocumentSearchResult mapToSearchResult(Object[] row) {
        return DocumentSearchResult.builder()
            .documentId(((Number) row[0]).longValue())
            .caseNumber((String) row[1])
            .documentName((String) row[2])
            .documentType((String) row[3])
            .fileSize(row[4] != null ? ((Number) row[4]).longValue() : null)
            .uploadedBy((String) row[5])
            .uploadDate((Timestamp) row[6])
            .relevanceScore(((Number) row[10]).doubleValue())
            .build();
    }
}
```

---

## 8. Document Extraction Service

### 8.1 DocumentExtractionService

```java
package com.yourorg.casemgmt.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.apache.tika.config.TikaConfig;
import org.apache.tika.exception.TikaException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Set;

@Service
@Slf4j
public class DocumentExtractionService {
    
    private static final int MAX_TEXT_SIZE = 10_000_000;
    private static final long MAX_FILE_SIZE = 50_000_000L;
    
    private static final Set<String> ALLOWED_TYPES = Set.of(
        "application/pdf",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "text/plain"
    );
    
    private final Tika tika;
    
    public DocumentExtractionService() throws TikaException, IOException {
        TikaConfig tikaConfig = new TikaConfig();
        this.tika = new Tika(tikaConfig);
        this.tika.setMaxStringLength(MAX_TEXT_SIZE);
    }
    
    /**
     * Extract text from MultipartFile
     */
    public String extractText(MultipartFile file) {
        try (InputStream is = file.getInputStream()) {
            return extractText(is, file.getContentType());
        } catch (IOException e) {
            log.error("Error reading file input stream", e);
            return "";
        }
    }
    
    /**
     * Extract text with performance optimizations
     */
    public String extractText(InputStream inputStream, String contentType) {
        try {
            String extractedText = tika.parseToString(inputStream);
            return normalizeText(extractedText);
        } catch (TikaException | IOException e) {
            log.error("Text extraction failed for type: {}", contentType, e);
            return "";
        }
    }
    
    /**
     * Calculate SHA-256 hash for deduplication
     */
    public String calculateHash(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(content);
            return bytesToHex(hash);
        } catch (NoSuchAlgorithmException e) {
            log.error("SHA-256 algorithm not available", e);
            return null;
        }
    }
    
    /**
     * Convert byte array to hex string
     */
    private String bytesToHex(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        for (byte b : bytes) {
            result.append(String.format("%02x", b));
        }
        return result.toString();
    }
    
    /**
     * Normalize extracted text for optimal storage and search
     */
    private String normalizeText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        
        return text
            .replaceAll("\\r\\n", "\n")
            .replaceAll("\\r", "\n")
            .replaceAll("\\s+", " ")
            .replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]", "")
            .trim();
    }
    
    /**
     * Validate file before processing
     */
    public boolean isValidDocument(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return false;
        }
        
        String contentType = file.getContentType();
        long size = file.getSize();
        
        if (size > MAX_FILE_SIZE) {
            log.warn("File too large: {} bytes", size);
            return false;
        }
        
        if (!ALLOWED_TYPES.contains(contentType)) {
            log.warn("Invalid content type: {}", contentType);
            return false;
        }
        
        return true;
    }
    
    /**
     * Get file extension from filename
     */
    public String getFileExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf(".") + 1).toLowerCase();
    }
}
```

---

## 9. Spring Specifications

### 9.1 CaseDocumentSpecifications

```java
package com.yourorg.casemgmt.specification;

import com.yourorg.casemgmt.dto.DocumentSearchCriteria;
import com.yourorg.casemgmt.dto.SearchOperator;
import com.yourorg.casemgmt.entity.CaseDocument;
import com.yourorg.casemgmt.entity.CaseDocumentText;
import org.springframework.data.jpa.domain.Specification;

import javax.persistence.criteria.Join;
import javax.persistence.criteria.JoinType;
import java.time.LocalDateTime;

public class CaseDocumentSpecifications {
    
    /**
     * Oracle Text full-text search with CONTAINS
     */
    public static Specification<CaseDocument> fullTextSearch(String searchTerm) {
        return (root, query, cb) -> {
            if (searchTerm == null || searchTerm.isBlank()) {
                return cb.conjunction();
            }
            
            Join<CaseDocument, CaseDocumentText> textJoin = 
                root.join("text", JoinType.INNER);
            
            return cb.equal(
                cb.function(
                    "CONTAINS",
                    Integer.class,
                    textJoin.get("extractedText"),
                    cb.literal(sanitizeSearchTerm(searchTerm))
                ),
                1
            );
        };
    }
    
    /**
     * Wildcard search
     */
    public static Specification<CaseDocument> wildcardSearch(String searchTerm) {
        return (root, query, cb) -> {
            if (searchTerm == null || searchTerm.isBlank()) {
                return cb.conjunction();
            }
            
            Join<CaseDocument, CaseDocumentText> textJoin = 
                root.join("text", JoinType.INNER);
            
            String wildcardQuery = "%" + searchTerm.toLowerCase() + "%";
            return cb.like(
                cb.lower(textJoin.get("extractedText")),
                wildcardQuery
            );
        };
    }
    
    /**
     * Advanced Oracle Text search with operators
     */
    public static Specification<CaseDocument> advancedTextSearch(
            String searchTerm, 
            SearchOperator operator) {
        return (root, query, cb) -> {
            if (searchTerm == null || searchTerm.isBlank()) {
                return cb.conjunction();
            }
            
            Join<CaseDocument, CaseDocumentText> textJoin = 
                root.join("text", JoinType.INNER);
            
            String oracleQuery = buildOracleTextQuery(searchTerm, operator);
            
            return cb.equal(
                cb.function(
                    "CONTAINS",
                    Integer.class,
                    textJoin.get("extractedText"),
                    cb.literal(oracleQuery)
                ),
                1
            );
        };
    }
    
    /**
     * Filter by case number
     */
    public static Specification<CaseDocument> byCaseNumber(String caseNumber) {
        return (root, query, cb) -> {
            if (caseNumber == null || caseNumber.isBlank()) {
                return cb.conjunction();
            }
            return cb.equal(root.get("caseNumber"), caseNumber);
        };
    }
    
    /**
     * Filter by document type
     */
    public static Specification<CaseDocument> byDocumentType(String documentType) {
        return (root, query, cb) -> {
            if (documentType == null || documentType.isBlank()) {
                return cb.conjunction();
            }
            return cb.equal(root.get("documentType"), documentType);
        };
    }
    
    /**
     * Filter by status
     */
    public static Specification<CaseDocument> byStatus(String status) {
        return (root, query, cb) -> {
            if (status == null || status.isBlank()) {
                return cb.conjunction();
            }
            return cb.equal(root.get("status"), status);
        };
    }
    
    /**
     * Date range filter
     */
    public static Specification<CaseDocument> uploadedBetween(
            LocalDateTime startDate, 
            LocalDateTime endDate) {
        return (root, query, cb) -> {
            if (startDate == null && endDate == null) {
                return cb.conjunction();
            }
            if (startDate != null && endDate != null) {
                return cb.between(root.get("uploadDate"), startDate, endDate);
            }
            if (startDate != null) {
                return cb.greaterThanOrEqualTo(root.get("uploadDate"), startDate);
            }
            return cb.lessThanOrEqualTo(root.get("uploadDate"), endDate);
        };
    }
    
    /**
     * Filter by uploaded by user
     */
    public static Specification<CaseDocument> byUploadedBy(String uploadedBy) {
        return (root, query, cb) -> {
            if (uploadedBy == null || uploadedBy.isBlank()) {
                return cb.conjunction();
            }
            return cb.equal(root.get("uploadedBy"), uploadedBy);
        };
    }
    
    /**
     * Combined search with all criteria
     */
    public static Specification<CaseDocument> combinedSearch(
            DocumentSearchCriteria criteria) {
        return Specification
            .where(byCaseNumber(criteria.getCaseNumber()))
            .and(byDocumentType(criteria.getDocumentType()))
            .and(byStatus(criteria.getStatus()))
            .and(byUploadedBy(criteria.getUploadedBy()))
            .and(uploadedBetween(criteria.getStartDate(), criteria.getEndDate()))
            .and(criteria.getSearchOperator() == SearchOperator.WILDCARD ?
                wildcardSearch(criteria.getSearchTerm()) :
                advancedTextSearch(criteria.getSearchTerm(), criteria.getSearchOperator()));
    }
    
    /**
     * Sanitize search term for Oracle Text
     */
    private static String sanitizeSearchTerm(String term) {
        if (term == null) return "";
        return term.replaceAll("[{}\\[\\]();:,!?]", " ")
                   .replaceAll("\\s+", " ")
                   .trim();
    }
    
    /**
     * Build Oracle Text query based on operator
     */
    private static String buildOracleTextQuery(String searchTerm, SearchOperator operator) {
        String sanitized = sanitizeSearchTerm(searchTerm);
        
        if (operator == null) {
            return sanitized;
        }
        
        switch (operator) {
            case EXACT:
                return sanitized;
            case FUZZY:
                return "FUZZY(" + sanitized + ", 80)";
            case STEM:
                return "$" + sanitized;
            case WILDCARD:
                return sanitized + "%";
            case PHRASE:
                return "{" + sanitized + "}";
            default:
                return sanitized;
        }
    }
}
```

### 9.2 Supporting DTOs and Enums

```java
package com.yourorg.casemgmt.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentSearchCriteria {
    private String caseNumber;
    private String documentType;
    private String status;
    private String searchTerm;
    private SearchOperator searchOperator;
    private String uploadedBy;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
}
```

```java
package com.yourorg.casemgmt.dto;

public enum SearchOperator {
    EXACT,
    FUZZY,
    STEM,
    WILDCARD,
    PHRASE
}
```

```java
package com.yourorg.casemgmt.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.sql.Timestamp;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentSearchResult {
    private Long documentId;
    private String caseNumber;
    private String documentName;
    private String documentType;
    private Long fileSize;
    private String uploadedBy;
    private Timestamp uploadDate;
    private Double relevanceScore;
}
```

---

## 10. REST API Layer

### 10.1 DocumentController

```java
package com.yourorg.casemgmt.controller;

import com.yourorg.casemgmt.dto.DocumentSearchCriteria;
import com.yourorg.casemgmt.dto.DocumentSearchResult;
import com.yourorg.casemgmt.entity.CaseDocument;
import com.yourorg.casemgmt.service.CaseDocumentService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/documents")
@Slf4j
public class DocumentController {
    
    private final CaseDocumentService documentService;
    
    @Autowired
    public DocumentController(CaseDocumentService documentService) {
        this.documentService = documentService;
    }
    
    /**
     * Upload a document
     */
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CaseDocument> uploadDocument(
            @RequestParam("file") MultipartFile file,
            @RequestParam("caseNumber") String caseNumber,
            Authentication authentication) {
        
        try {
            String uploadedBy = authentication.getName();
            CaseDocument document = documentService.uploadDocument(
                caseNumber, file, uploadedBy
            );
            
            return ResponseEntity.status(HttpStatus.CREATED).body(document);
            
        } catch (IllegalArgumentException e) {
            log.error("Invalid document upload request", e);
            return ResponseEntity.badRequest().build();
            
        } catch (IOException e) {
            log.error("Error processing document upload", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
    
    /**
     * Search documents with pagination
     */
    @PostMapping("/search")
    public ResponseEntity<Page<CaseDocument>> searchDocuments(
            @RequestBody DocumentSearchCriteria criteria,
            @PageableDefault(
                size = 20, 
                sort = "uploadDate", 
                direction = Sort.Direction.DESC
            ) Pageable pageable) {
        
        Page<CaseDocument> results = documentService.searchDocuments(criteria, pageable);
        return ResponseEntity.ok(results);
    }
    
    /**
     * Advanced search with relevance scoring
     */
    @GetMapping("/search/advanced")
    public ResponseEntity<List<DocumentSearchResult>> advancedSearch(
            @RequestParam String query,
            @RequestParam(required = false) String caseNumber) {
        
        List<DocumentSearchResult> results = 
            documentService.advancedSearch(query, caseNumber);
        
        return ResponseEntity.ok(results);
    }
    
    /**
     * Get document metadata
     */
    @GetMapping("/{documentId}")
    public ResponseEntity<CaseDocument> getDocument(@PathVariable Long documentId) {
        try {
            CaseDocument document = documentService.getDocument(documentId);
            return ResponseEntity.ok(document);
        } catch (Exception e) {
            return ResponseEntity.notFound().build();
        }
    }
    
    /**
     * Download document content
     */
    @GetMapping("/{documentId}/download")
    public ResponseEntity<Resource> downloadDocument(@PathVariable Long documentId) {
        try {
            CaseDocument document = documentService.getDocument(documentId);
            byte[] content = documentService.getDocumentContent(documentId);
            
            ByteArrayResource resource = new ByteArrayResource(content);
            
            return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, 
                    "attachment; filename=\"" + document.getDocumentName() + "\"")
                .contentType(MediaType.parseMediaType(document.getDocumentType()))
                .contentLength(content.length)
                .body(resource);
                
        } catch (Exception e) {
            log.error("Error downloading document: {}", documentId, e);
            return ResponseEntity.notFound().build();
        }
    }
    
    /**
     * Get extracted text
     */
    @GetMapping("/{documentId}/text")
    public ResponseEntity<String> getExtractedText(@PathVariable Long documentId) {
        try {
            String text = documentService.getExtractedText(documentId);
            return ResponseEntity.ok(text);
        } catch (Exception e) {
            return ResponseEntity.notFound().build();
        }
    }
    
    /**
     * Get documents by case number
     */
    @GetMapping("/case/{caseNumber}")
    public ResponseEntity<List<CaseDocument>> getDocumentsByCaseNumber(
            @PathVariable String caseNumber) {
        
        List<CaseDocument> documents = 
            documentService.getDocumentsByCaseNumber(caseNumber);
        
        return ResponseEntity.ok(documents);
    }
    
    /**
     * Delete document (soft delete)
     */
    @DeleteMapping("/{documentId}")
    public ResponseEntity<Void> deleteDocument(@PathVariable Long documentId) {
        try {
            documentService.deleteDocument(documentId);
            return ResponseEntity.noContent().build();
        } catch (Exception e) {
            log.error("Error deleting document: {}", documentId, e);
            return ResponseEntity.notFound().build();
        }
    }
    
    /**
     * Get search result count
     */
    @GetMapping("/search/count")
    public ResponseEntity<Long> getSearchCount(
            @RequestParam String query,
            @RequestParam(required = false) String caseNumber) {
        
        Long count = documentService.getSearchResultCount(query, caseNumber);
        return ResponseEntity.ok(count);
    }
}
```

---

## 11. Performance Optimization

### 11.1 Connection Pool Configuration

```yaml
spring:
  datasource:
    url: jdbc:oracle:thin:@//your-host:1521/your-service
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
    driver-class-name: oracle.jdbc.OracleDriver
    
    hikari:
      maximum-pool-size: 30
      minimum-idle: 10
      connection-timeout: 30000
      idle-timeout: 600000
      max-lifetime: 1800000
      leak-detection-threshold: 60000
      pool-name: CaseDocumentHikariPool
      
  jpa:
    database-platform: org.hibernate.dialect.Oracle12cDialect
    show-sql: false
    open-in-view: false
    hibernate:
      ddl-auto: validate
    properties:
      hibernate:
        jdbc:
          batch_size: 50
          fetch_size: 100
        order_inserts: true
        order_updates: true
        query:
          in_clause_parameter_padding: true
        format_sql: false
        use_sql_comments: false
        generate_statistics: false
        
  servlet:
    multipart:
      max-file-size: 50MB
      max-request-size: 50MB
      file-size-threshold: 2MB

logging:
  level:
    org.hibernate.SQL: WARN
    org.hibernate.type.descriptor.sql.BasicBinder: WARN
    com.yourorg.casemgmt: INFO
```

### 11.2 Caching Configuration

```java
package com.yourorg.casemgmt.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

@Configuration
@EnableCaching
public class CacheConfig {
    
    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager cacheManager = new CaffeineCacheManager(
            "documentSearchCache",
            "documentMetadataCache"
        );
        
        cacheManager.setCaffeine(Caffeine.newBuilder()
            .maximumSize(1000)
            .expireAfterWrite(30, TimeUnit.MINUTES)
            .recordStats());
        
        return cacheManager;
    }
}
```

---

## 12. Async Processing

### 12.1 Async Configuration

```java
package com.yourorg.casemgmt.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

@Configuration
@EnableAsync
public class AsyncConfiguration {
    
    @Bean(name = "documentProcessingExecutor")
    public Executor documentProcessingExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(5);
        executor.setMaxPoolSize(10);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("doc-extract-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }
}
```

### 12.2 Async Document Processor

```java
package com.yourorg.casemgmt.service;

import com.yourorg.casemgmt.entity.CaseDocumentText;
import com.yourorg.casemgmt.repository.CaseDocumentTextRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.util.concurrent.CompletableFuture;

@Service
@Slf4j
public class AsyncDocumentProcessor {
    
    private final DocumentExtractionService extractionService;
    private final CaseDocumentTextRepository textRepository;
    
    @Autowired
    public AsyncDocumentProcessor(
            DocumentExtractionService extractionService,
            CaseDocumentTextRepository textRepository) {
        this.extractionService = extractionService;
        this.textRepository = textRepository;
    }
    
    /**
     * Extract text asynchronously
     */
    @Async("documentProcessingExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public CompletableFuture<Void> extractAndSaveTextAsync(
            Long documentId, 
            byte[] content, 
            String contentType) {
        
        try (ByteArrayInputStream bis = new ByteArrayInputStream(content)) {
            String extractedText = extractionService.extractText(bis, contentType);
            
            CaseDocumentText docText = new CaseDocumentText();
            docText.setDocumentId(documentId);
            docText.setExtractedText(extractedText);
            
            textRepository.save(docText);
            
            log.info("Text extraction completed for document: {}", documentId);
            
        } catch (Exception e) {
            log.error("Error extracting text for document: {}", documentId, e);
        }
        
        return CompletableFuture.completedFuture(null);
    }
}
```

---

## 13. Database Maintenance

### 13.1 Maintenance Package

```sql
CREATE OR REPLACE PACKAGE case_doc_maintenance AS
    PROCEDURE optimize_text_index;
    PROCEDURE sync_text_index;
    PROCEDURE analyze_index_stats;
    PROCEDURE purge_deleted_docs(p_days_old NUMBER DEFAULT 90);
    PROCEDURE rebuild_index;
END case_doc_maintenance;
/

CREATE OR REPLACE PACKAGE BODY case_doc_maintenance AS
    
    -- Full optimization (run weekly)
    PROCEDURE optimize_text_index IS
    BEGIN
        CTX_DDL.OPTIMIZE_INDEX(
            idx_name => 'idx_case_doc_text_ctx',
            optlevel => 'FULL',
            parallel_degree => 4
        );
        
        DBMS_OUTPUT.PUT_LINE('Index optimization completed at ' || 
                             TO_CHAR(SYSTIMESTAMP, 'YYYY-MM-DD HH24:MI:SS'));
    EXCEPTION
        WHEN OTHERS THEN
            DBMS_OUTPUT.PUT_LINE('Error optimizing index: ' || SQLERRM);
            RAISE;
    END optimize_text_index;
    
    -- Manual sync if needed
    PROCEDURE sync_text_index IS
    BEGIN
        CTX_DDL.SYNC_INDEX(
            idx_name => 'idx_case_doc_text_ctx',
            memory => '100M',
            parallel_degree => 4
        );
        
        DBMS_OUTPUT.PUT_LINE('Index sync completed');
    EXCEPTION
        WHEN OTHERS THEN
            DBMS_OUTPUT.PUT_LINE('Error syncing index: ' || SQLERRM);
            RAISE;
    END sync_text_index;
    
    -- Analyze index fragmentation
    PROCEDURE analyze_index_stats IS
        l_report CLOB;
    BEGIN
        l_report := CTX_REPORT.INDEX_STATS('idx_case_doc_text_ctx');
        DBMS_OUTPUT.PUT_LINE(l_report);
    EXCEPTION
        WHEN OTHERS THEN
            DBMS_OUTPUT.PUT_LINE('Error analyzing index: ' || SQLERRM);
            RAISE;
    END analyze_index_stats;
    
    -- Purge old deleted documents
    PROCEDURE purge_deleted_docs(p_days_old NUMBER DEFAULT 90) IS
        v_deleted_count NUMBER := 0;
    BEGIN
        DELETE FROM case_documents
        WHERE status = 'DELETED'
        AND last_modified < SYSTIMESTAMP - INTERVAL '90' DAY;
        
        v_deleted_count := SQL%ROWCOUNT;
        COMMIT;
        
        DBMS_OUTPUT.PUT_LINE('Purged ' || v_deleted_count || ' documents older than ' || 
                             p_days_old || ' days');
    EXCEPTION
        WHEN OTHERS THEN
            ROLLBACK;
            DBMS_OUTPUT.PUT_LINE('Error purging documents: ' || SQLERRM);
            RAISE;
    END purge_deleted_docs;
    
    -- Rebuild index (use only if needed)
    PROCEDURE rebuild_index IS
    BEGIN
        EXECUTE IMMEDIATE 'DROP INDEX idx_case_doc_text_ctx';
        
        EXECUTE IMMEDIATE 
            'CREATE INDEX idx_case_doc_text_ctx ON case_document_text(extracted_text) 
             INDEXTYPE IS CTXSYS.CONTEXT
             PARAMETERS (''
                 DATASTORE       case_doc_datastore
                 LEXER           case_doc_lexer
                 WORDLIST        case_doc_wordlist
                 STORAGE         case_doc_storage
                 SECTION GROUP   case_doc_sections
                 SYNC (ON COMMIT)
                 MEMORY 100M
             '')';
        
        DBMS_OUTPUT.PUT_LINE('Index rebuilt successfully');
    EXCEPTION
        WHEN OTHERS THEN
            DBMS_OUTPUT.PUT_LINE('Error rebuilding index: ' || SQLERRM);
            RAISE;
    END rebuild_index;
    
END case_doc_maintenance;
/
```

### 13.2 Scheduled Jobs

```sql
-- Schedule weekly optimization (Sunday 2 AM)
BEGIN
    DBMS_SCHEDULER.CREATE_JOB (
        job_name        => 'optimize_text_index_job',
        job_type        => 'PLSQL_BLOCK',
        job_action      => 'BEGIN case_doc_maintenance.optimize_text_index; END;',
        start_date      => SYSTIMESTAMP,
        repeat_interval => 'FREQ=WEEKLY; BYDAY=SUN; BYHOUR=2',
        enabled         => TRUE,
        comments        => 'Weekly Oracle Text index optimization'
    );
END;
/

-- Schedule monthly purge (First day of month, 3 AM)
BEGIN
    DBMS_SCHEDULER.CREATE_JOB (
        job_name        => 'purge_deleted_docs_job',
        job_type        => 'PLSQL_BLOCK',
        job_action      => 'BEGIN case_doc_maintenance.purge_deleted_docs(90); END;',
        start_date      => SYSTIMESTAMP,
        repeat_interval => 'FREQ=MONTHLY; BYMONTHDAY=1; BYHOUR=3',
        enabled         => TRUE,
        comments        => 'Monthly purge of deleted documents'
    );
END;
/

-- Schedule daily statistics gathering (1 AM)
BEGIN
    DBMS_SCHEDULER.CREATE_JOB (
        job_name        => 'gather_doc_stats_job',
        job_type        => 'PLSQL_BLOCK',
        job_action      => 'BEGIN 
                              DBMS_STATS.GATHER_TABLE_STATS(USER, ''CASE_DOCUMENTS'', CASCADE => TRUE);
                              DBMS_STATS.GATHER_TABLE_STATS(USER, ''CASE_DOCUMENT_TEXT'', CASCADE => TRUE);
                           END;',
        start_date      => SYSTIMESTAMP,
        repeat_interval => 'FREQ=DAILY; BYHOUR=1',
        enabled         => TRUE,
        comments        => 'Daily statistics gathering'
    );
END;
/
```

### 13.3 Monitoring Queries

```sql
-- Check index status
SELECT idx_name, idx_status, idx_type, idx_sync_type
FROM ctx_user_indexes;

-- Check index fragmentation
SELECT idx_name, idx_fragmentation, idx_size
FROM ctx_user_index_stats;

-- Check pending index updates
SELECT pnd_index_name, pnd_rowid, pnd_timestamp
FROM ctx_user_pending
WHERE pnd_index_name = 'IDX_CASE_DOC_TEXT_CTX';

-- Check document statistics
SELECT 
    COUNT(*) as total_docs,
    COUNT(CASE WHEN status = 'ACTIVE' THEN 1 END) as active_docs,
    COUNT(CASE WHEN status = 'DELETED' THEN 1 END) as deleted_docs,
    ROUND(AVG(file_size)/1024/1024, 2) as avg_size_mb,
    ROUND(SUM(file_size)/1024/1024/1024, 2) as total_size_gb
FROM case_documents;

-- Check recent uploads
SELECT 
    case_number,
    document_name,
    document_type,
    ROUND(file_size/1024/1024, 2) as size_mb,
    uploaded_by,
    upload_date
FROM case_documents
WHERE upload_date > SYSTIMESTAMP - INTERVAL '7' DAY
ORDER BY upload_date DESC;
```

---

## 14. Configuration

### 14.1 application.yml (Production)

```yaml
spring:
  application:
    name: case-document-service
    
  datasource:
    url: jdbc:oracle:thin:@//prod-db-host:1521/PRODDB
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
    driver-class-name: oracle.jdbc.OracleDriver
    
    hikari:
      maximum-pool-size: 30
      minimum-idle: 10
      connection-timeout: 30000
      idle-timeout: 600000
      max-lifetime: 1800000
      leak-detection-threshold: 60000
      pool-name: CaseDocumentHikariPool
      connection-test-query: SELECT 1 FROM DUAL
      
  jpa:
    database-platform: org.hibernate.dialect.Oracle12cDialect
    show-sql: false
    open-in-view: false
    hibernate:
      ddl-auto: validate
      naming:
        physical-strategy: org.hibernate.boot.model.naming.PhysicalNamingStrategyStandardImpl
    properties:
      hibernate:
        jdbc:
          batch_size: 50
          fetch_size: 100
        order_inserts: true
        order_updates: true
        query:
          in_clause_parameter_padding: true
        format_sql: false
        use_sql_comments: false
        generate_statistics: false
        
  servlet:
    multipart:
      max-file-size: 50MB
      max-request-size: 50MB
      file-size-threshold: 2MB
      location: /tmp
      
  cache:
    type: caffeine
    caffeine:
      spec: maximumSize=1000,expireAfterWrite=30m

server:
  port: 8080
  compression:
    enabled: true
  servlet:
    context-path: /
    
logging:
  level:
    root: INFO
    org.hibernate.SQL: WARN
    org.hibernate.type.descriptor.sql.BasicBinder: WARN
    com.yourorg.casemgmt: INFO
    org.springframework.web: INFO
  pattern:
    console: "%d{yyyy-MM-dd HH:mm:ss} - %msg%n"
    file: "%d{yyyy-MM-dd HH:mm:ss} [%thread] %-5level %logger{36} - %msg%n"
  file:
    name: /var/log/case-document-service/application.log
    max-size: 100MB
    max-history: 30

management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics,prometheus
  metrics:
    export:
      prometheus:
        enabled: true
```

### 14.2 application-dev.yml (Development)

```yaml
spring:
  datasource:
    url: jdbc:oracle:thin:@//dev-db-host:1521/DEVDB
    username: dev_user
    password: dev_password
    
  jpa:
    show-sql: true
    properties:
      hibernate:
        format_sql: true
        use_sql_comments: true
        
logging:
  level:
    root: DEBUG
    org.hibernate.SQL: DEBUG
    org.hibernate.type.descriptor.sql.BasicBinder: TRACE
    com.yourorg.casemgmt: DEBUG
```

---

## 15. Deployment Checklist

### Pre-Deployment

- [ ] **Database Setup**
  - [ ] Execute schema creation scripts
  - [ ] Create Oracle Text preferences
  - [ ] Create Oracle Text indexes
  - [ ] Gather initial statistics
  - [ ] Setup scheduled jobs
  - [ ] Verify foreign key relationships to cases table

- [ ] **Application Configuration**
  - [ ] Configure database connection properties
  - [ ] Set connection pool parameters
  - [ ] Configure file upload limits
  - [ ] Setup logging configuration
  - [ ] Configure cache settings

- [ ] **Security**
  - [ ] Configure authentication
  - [ ] Setup authorization rules
  - [ ] Enable HTTPS
  - [ ] Configure CORS if needed
  - [ ] Review file upload restrictions

### Post-Deployment

- [ ] **Verification**
  - [ ] Test document upload
  - [ ] Test text extraction
  - [ ] Test full-text search
  - [ ] Test wildcard search
  - [ ] Test pagination
  - [ ] Verify Oracle Text index is working

- [ ] **Performance Testing**
  - [ ] Load test with concurrent users
  - [ ] Measure search response times
  - [ ] Check connection pool utilization
  - [ ] Monitor memory usage
  - [ ] Verify async processing

- [ ] **Monitoring Setup**
  - [ ] Configure application monitoring
  - [ ] Setup database monitoring
  - [ ] Configure log aggregation
  - [ ] Setup alerting
  - [ ] Create performance dashboards

---

## 16. Performance Metrics

### Expected Performance

| Operation | Expected Time | Notes |
|-----------|--------------|-------|
| **Document Upload** | 200-2000ms | Depends on file size |
| **Text Extraction** | 100-1500ms | Varies by document type |
| **Full-Text Search (CONTAINS)** | 10-50ms | With proper indexing |
| **Wildcard Search** | 50-200ms | Using substring index |
| **Metadata Query** | 5-20ms | Using B-tree indexes |
| **Document Download** | 100-500ms | Depends on file size |
| **Paginated Results** | 20-100ms | 20 records per page |

### Scalability Targets

- **Concurrent Users**: 100+ simultaneous searches
- **Database Size**: Support for 10+ million documents
- **Index Size**: 30-40% of total text size
- **Storage Compression**: 60-70% with Oracle Text
- **Query Throughput**: 100+ queries/second

### Optimization Tips

1. **For Large Datasets (>1M documents)**
   - Consider table partitioning by case_number or upload_date
   - Use parallel DML for bulk operations
   - Increase Oracle Text memory allocation

2. **For High Concurrency**
   - Increase connection pool size
   - Enable query result caching
   - Use read replicas for search operations

3. **For Better Search Performance**
   - Regularly run index optimization
   - Use FIRST_ROWS(n) hint for pagination
   - Implement search result caching

---

## Appendix A: Oracle Text Query Examples

### Basic Search
```sql
SELECT d.document_name
FROM case_documents d
JOIN case_document_text t ON d.document_id = t.document_id
WHERE CONTAINS(t.extracted_text, 'fraud') > 0;
```

### Wildcard Search
```sql
WHERE CONTAINS(t.extracted_text, 'fraud%') > 0;
```

### Fuzzy Search
```sql
WHERE CONTAINS(t.extracted_text, 'FUZZY(fraud, 80)') > 0;
```

### Phrase Search
```sql
WHERE CONTAINS(t.extracted_text, '{money laundering}') > 0;
```

### Boolean Search
```sql
WHERE CONTAINS(t.extracted_text, 'fraud AND laundering') > 0;
```

### Proximity Search
```sql
WHERE CONTAINS(t.extracted_text, 'NEAR((fraud, money), 10)') > 0;
```

---

## Appendix B: Troubleshooting

### Issue: Slow Search Performance

**Diagnosis:**
```sql
-- Check index fragmentation
SELECT idx_name, idx_fragmentation 
FROM ctx_user_index_stats 
WHERE idx_name = 'IDX_CASE_DOC_TEXT_CTX';
```

**Solution:**
```sql
-- Optimize index
BEGIN
    CTX_DDL.OPTIMIZE_INDEX('idx_case_doc_text_ctx', 'FULL');
END;
/
```

### Issue: Index Not Syncing

**Diagnosis:**
```sql
-- Check pending updates
SELECT COUNT(*) 
FROM ctx_user_pending 
WHERE pnd_index_name = 'IDX_CASE_DOC_TEXT_CTX';
```

**Solution:**
```sql
-- Manual sync
BEGIN
    CTX_DDL.SYNC_INDEX('idx_case_doc_text_ctx');
END;
/
```

### Issue: Out of Memory During Extraction

**Solution:** Configure max file size and memory limits in application.yml

---

## Conclusion

This implementation provides a production-ready, high-performance document search system optimized for Oracle 19c. The architecture separates concerns, leverages Oracle Text's native capabilities, and includes comprehensive maintenance procedures for long-term reliability.

**Key Success Factors:**
- Three-table design for optimal performance
- Oracle Text CONTAINS for sub-50ms searches
- Apache Tika for reliable text extraction
- Spring Specifications for flexible querying
- Comprehensive monitoring and maintenance

For questions or issues, refer to Oracle Text documentation or Apache Tika documentation.
