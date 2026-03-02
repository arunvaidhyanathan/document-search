# Document Search API - Phase 1: Document Ingestion & Extraction

Enterprise-grade document ingestion and extraction service built with Spring Boot 3.5.7, Java 21, and Apache Tika 3.2.3.

## Features

- **Multi-format Document Support**: PDF, DOCX, PPTX, EML, MSG, PNG, JPG, and more
- **Recursive Content Extraction**: Extracts text and embedded images from documents
- **PDF Inline Image Extraction**: Specifically configured to extract images from PDF layers
- **Domain-based Partitioning**: Data partitioned by Region for scalability (350GB+ support)
- **Deduplication**: MD5 hash-based duplicate detection
- **Async Processing**: Non-blocking document processing with thread pool
- **REST API**: OpenAPI 3.0 documented endpoints
- **Database Migrations**: Liquibase-managed schema versioning

## Technology Stack

- **Framework**: Spring Boot 3.5.7
- **Java**: Java 21
- **Document Processing**: Apache Tika 3.2.3
- **Database**: PostgreSQL 16+ (Supabase)
- **Migration Tool**: Liquibase
- **API Documentation**: SpringDoc OpenAPI 3

## Prerequisites

- Java 21 or higher
- Maven 3.6+
- PostgreSQL 16+ with access credentials
- At least 2GB RAM for development

## Quick Start

### 1. Build the Project

```bash
mvn clean install
```

### 2. Run the Application

```bash
mvn spring-boot:run
```

The application will start on `http://localhost:8080`

### 3. Access Swagger UI

Open your browser and navigate to:

```
http://localhost:8080/swagger-ui.html
```

## API Endpoints

### 1. Upload Document

**POST** `/api/v1/ingest`

Upload and process a document with text and image extraction.

**Example using cURL**:

```bash
curl -X POST http://localhost:8080/api/v1/ingest \
  -F "file=@/path/to/document.pdf" \
  -F "regionId=1" \
  -F "iuId=5"
```

**Response** (201 Created):

```json
{
  "success": true,
  "message": "Document processed successfully",
  "documentId": "123e4567-e89b-12d3-a456-426614174000",
  "status": "COMPLETED",
  "imagesExtracted": 5,
  "processingTimeMs": 2345
}
```

### 2. Get Document Status

**GET** `/api/v1/ingest/status/{documentId}?regionId={regionId}`

**Example**:

```bash
curl http://localhost:8080/api/v1/ingest/status/123e4567-e89b-12d3-a456-426614174000?regionId=1
```

### 3. Health Check

**GET** `/api/v1/ingest/health`

```bash
curl http://localhost:8080/api/v1/ingest/health
```

## Database Schema

The system uses PostgreSQL with partitioning for scalability.

### Tables

1. **domain_reference**: Stores regions and investigation units
2. **document_metadata**: Document metadata (partitioned by region_id)
3. **document_content**: Extracted text (partitioned by region_id)
4. **document_images**: Extracted images (partitioned by region_id)

All document tables are partitioned by `region_id` for efficient querying on large datasets.

## Configuration

Key configuration in `src/main/resources/application.yml`:

```yaml
spring:
  datasource:
    url: jdbc:postgresql://db.nrhsoabqeskybrznxfyi.supabase.co:5432/postgres
    username: postgres
    password: Sreeja1608!@

  servlet:
    multipart:
      max-file-size: 100MB
      max-request-size: 100MB
```

## Testing the Implementation

### Using Swagger UI

1. Start the application: `mvn spring-boot:run`
2. Open browser: `http://localhost:8080/swagger-ui.html`
3. Navigate to "Document Ingestion" section
4. Click on "POST /api/v1/ingest"
5. Click "Try it out"
6. Upload a PDF file
7. Set regionId: 1
8. Set iuId: 5
9. Click "Execute"

### Using cURL

Upload a PDF document:

```bash
curl -X POST http://localhost:8080/api/v1/ingest \
  -F "file=@sample.pdf" \
  -F "regionId=1" \
  -F "iuId=5"
```

Check document status:

```bash
curl "http://localhost:8080/api/v1/ingest/status/{documentId}?regionId=1"
```

## Verifying Database Data

Connect to PostgreSQL and verify the data:

```sql
-- Check regions and IUs
SELECT * FROM domain_reference;

-- Check uploaded documents
SELECT id, file_name, upload_status, region_id, created_at 
FROM document_metadata 
ORDER BY created_at DESC;

-- Check extracted text
SELECT metadata_id, LEFT(extracted_text, 100) as preview 
FROM document_content 
ORDER BY extraction_timestamp DESC;

-- Check extracted images
SELECT metadata_id, image_name, mime_type, image_size 
FROM document_images 
ORDER BY extracted_at DESC;
```

## Troubleshooting

### Database Connection Failed

Verify database credentials in `application.yml` and ensure PostgreSQL is accessible.

### File Upload Fails with 413 Error

Increase `max-file-size` in `application.yml`.

### No Images Extracted from PDF

Verify PDF contains embedded images. Check `TikaConfig.java` has `setExtractInlineImages(true)`.

### Liquibase Migration Fails

Check database permissions and verify extensions are installed:

```sql
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS pg_trgm;
```

## Project Structure

```
document-search/
├── src/main/java/com/example/documentsearch/
│   ├── DocumentSearchApplication.java
│   ├── config/
│   ├── controller/
│   ├── service/
│   ├── repository/
│   ├── entity/
│   ├── dto/
│   └── exception/
├── src/main/resources/
│   ├── application.yml
│   └── db/changelog/
│       ├── db.changelog-master.xml
│       └── changesets/
└── pom.xml
```

## Next Steps (Phase 2)

- Implement embedding generation service (Python FastAPI with Gemini API)
- Add vector embeddings to document content
- Implement hybrid search (semantic + keyword)
- Add Reciprocal Rank Fusion (RRF) for result ranking

---

**Built with Spring Boot 3.5.7 | Java 21 | Apache Tika 3.2.3**
