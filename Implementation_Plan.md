# Hybrid Search System - Implementation Plan

## Table of Contents
1. [Architecture Overview](#architecture-overview)
2. [C4 Model Diagrams](#c4-model-diagrams)
3. [Technology Stack](#technology-stack)
4. [Database Schema & Migrations](#database-schema--migrations)
5. [API Specifications](#api-specifications)
6. [Implementation Steps](#implementation-steps)
7. [Testing Strategy](#testing-strategy)
8. [Deployment Strategy](#deployment-strategy)

---

## Architecture Overview

This document provides a comprehensive, step-by-step implementation plan for building a high-performance, enterprise-grade Hybrid Search system using a Polyglot Microservices architecture.

### System Goals
- **Performance**: Sub-200ms query response time
- **Scale**: Support 350GB+ data with partitioning
- **Hybrid Search**: Combine semantic (vector) and keyword (full-text) search using Reciprocal Rank Fusion (RRF)
- **Microservices**: Isolated services for maintainability and scalability

---

## C4 Model Diagrams

### 1. C4 Context Diagram

```plantuml
@startuml C4_Context
!include https://raw.githubusercontent.com/plantuml-stdlib/C4-PlantUML/master/C4_Context.puml

LAYOUT_WITH_LEGEND()

title System Context Diagram - Hybrid Search System

Person(user, "End User", "Legal professional searching case documents")
System(hybridSearch, "Hybrid Search System", "Enterprise document search system combining semantic and keyword search")

System_Ext(gemini, "Google Gemini API", "External AI service for embedding generation")

Rel(user, hybridSearch, "Searches documents, uploads files", "HTTPS")
Rel(hybridSearch, gemini, "Generates embeddings", "HTTPS/API")

@enduml
```

### 2. C4 Container Diagram

```plantuml
@startuml C4_Container
!include https://raw.githubusercontent.com/plantuml-stdlib/C4-PlantUML/master/C4_Container.puml

LAYOUT_WITH_LEGEND()

title Container Diagram - Hybrid Search System

Person(user, "End User", "Legal professional")

System_Boundary(hybridSearchSystem, "Hybrid Search System") {
    Container(frontend, "Frontend SPA", "React, TypeScript", "User interface for search and document management")
    Container(backendApi, "Backend API", "Java, Spring Boot, jOOQ", "REST API, business logic, query orchestration")
    Container(embeddingService, "Embedding Service", "Python, FastAPI", "Text embedding generation using Gemini API")
    ContainerDb(database, "PostgreSQL Database", "PostgreSQL 15+, pgvector", "Stores documents, vectors, and search indexes")
}

System_Ext(gemini, "Google Gemini API", "External AI service")

Rel(user, frontend, "Uses", "HTTPS")
Rel(frontend, backendApi, "API calls", "HTTPS/REST")
Rel(backendApi, embeddingService, "Embedding requests", "HTTPS/REST")
Rel(backendApi, database, "Reads from and writes to", "JDBC")
Rel(embeddingService, gemini, "API calls", "HTTPS")

@enduml
```

### 3. C4 Component Diagram - Backend API

```plantuml
@startuml C4_Component_Backend
!include https://raw.githubusercontent.com/plantuml-stdlib/C4-PlantUML/master/C4_Component.puml

LAYOUT_WITH_LEGEND()

title Component Diagram - Backend API

Container_Boundary(backendApi, "Backend API") {
    Component(controller, "REST Controllers", "Spring MVC", "Handles HTTP requests")
    Component(searchService, "Search Service", "Spring Service", "Orchestrates hybrid search")
    Component(documentService, "Document Service", "Spring Service", "Handles document ingestion")
    Component(chunkingService, "Chunking Service", "Spring Service", "Splits documents into chunks")
    Component(jooqService, "jOOQ Query Builder", "jOOQ", "Builds dynamic SQL queries")
    Component(embeddingClient, "Embedding Client", "RestTemplate/WebClient", "Calls Python embedding service")
    Component(repository, "Data Repository", "Spring Data JPA", "Database access layer")
}

ContainerDb(database, "PostgreSQL Database")
System_Ext(embeddingService, "Embedding Service")

Rel(controller, searchService, "Uses")
Rel(controller, documentService, "Uses")
Rel(searchService, jooqService, "Uses")
Rel(searchService, embeddingClient, "Uses")
Rel(documentService, chunkingService, "Uses")
Rel(documentService, embeddingClient, "Uses")
Rel(documentService, repository, "Uses")
Rel(searchService, repository, "Uses")
Rel(repository, database, "Reads from and writes to")
Rel(embeddingClient, embeddingService, "API calls")

@enduml
```

### 4. Sequence Diagram - Ingestion Pipeline

```plantuml
@startuml Ingestion_Sequence
title Document Ingestion Pipeline Sequence Diagram

actor User
participant Frontend
participant "Backend API" as Backend
participant "Document Service" as DocService
participant "Chunking Service" as ChunkService
participant "Embedding Service" as EmbedService
participant "Gemini API" as Gemini
participant "PostgreSQL" as DB

User -> Frontend: Upload document
Frontend -> Backend: POST /api/v1/documents/upload
activate Backend

Backend -> DocService: processDocument(file)
activate DocService

DocService -> DocService: Extract text using Apache Tika
DocService -> DocService: Extract metadata (case_id, date, status)

DocService -> ChunkService: chunkDocument(text, chunkSize, overlap)
activate ChunkService
ChunkService -> ChunkService: Split into 500-token chunks with 50-token overlap
ChunkService --> DocService: List<Chunk>
deactivate ChunkService

loop For each chunk
    DocService -> EmbedService: POST /api/v1/embeddings (chunk text)
    activate EmbedService
    EmbedService -> Gemini: Generate embedding
    activate Gemini
    Gemini --> EmbedService: Vector array (768 dimensions)
    deactivate Gemini
    EmbedService --> DocService: EmbeddingResponse
    deactivate EmbedService
    
    DocService -> DocService: Generate tsvector for chunk
    DocService -> DB: INSERT chunk (content, embedding, tsvector, metadata)
    activate DB
    DB --> DocService: Success
    deactivate DB
end

DocService --> Backend: DocumentProcessedResponse
deactivate DocService

Backend --> Frontend: 201 Created (document_id, status)
deactivate Backend
Frontend --> User: Display success message

@enduml
```

### 5. Sequence Diagram - Search Pipeline

```plantuml
@startuml Search_Sequence
title Hybrid Search Pipeline Sequence Diagram

actor User
participant Frontend
participant "Backend API" as Backend
participant "Search Service" as SearchService
participant "jOOQ Builder" as JOOQ
participant "Embedding Service" as EmbedService
participant "Gemini API" as Gemini
participant "PostgreSQL" as DB

User -> Frontend: Enter search query + filters
Frontend -> Backend: POST /api/v1/search
activate Backend

Backend -> SearchService: searchDocuments(searchRequest)
activate SearchService

SearchService -> EmbedService: GET /api/v1/embeddings?text={query}
activate EmbedService
EmbedService -> Gemini: Generate query embedding
activate Gemini
Gemini --> EmbedService: Query vector (768 dimensions)
deactivate Gemini
EmbedService --> SearchService: QueryEmbeddingResponse
deactivate EmbedService

SearchService -> JOOQ: buildHybridQuery(criteria, queryVector)
activate JOOQ
JOOQ -> JOOQ: Build WHERE clause from 100 filter fields
JOOQ -> JOOQ: Build RRF query with vector similarity + tsvector match
JOOQ --> SearchService: Native SQL query
deactivate JOOQ

SearchService -> DB: Execute hybrid query (RRF)
activate DB
DB -> DB: Execute vector similarity search (HNSW index)
DB -> DB: Execute full-text search (GIN index)
DB -> DB: Combine results using RRF
DB --> SearchService: Ranked results (chunk_id, rrf_score)
deactivate DB

SearchService -> DB: Execute ts_headline() for top 10 results
activate DB
DB --> SearchService: Highlighted snippets
deactivate DB

SearchService --> Backend: SearchResultDTO list
deactivate SearchService

Backend --> Frontend: 200 OK (results with highlights)
deactivate Backend
Frontend --> User: Display search results

@enduml
```

---

## Technology Stack

### Frontend
- **Framework**: React 18+ with TypeScript
- **State Management**: React Query / Zustand
- **UI Library**: Material-UI / Ant Design
- **HTTP Client**: Axios
- **Build Tool**: Vite

### Backend API
- **Framework**: Spring Boot 3.5+
- **Java Version**: Java 17+
- **ORM/Query Builder**: jOOQ 3.18+
- **Database Access**: Spring Data JPA (for simple operations)
- **Document Processing**: Apache Tika 2.9+
- **HTTP Client**: Spring WebClient
- **API Documentation**: SpringDoc OpenAPI 3

### Embedding Service
- **Framework**: FastAPI 0.104+
- **Python Version**: Python 3.11+
- **AI SDK**: Google Generative AI SDK
- **HTTP Server**: Uvicorn
- **API Documentation**: FastAPI OpenAPI

### Database
- **Database**: PostgreSQL 15+
- **Vector Extension**: pgvector 0.5+
- **Migration Tool**: Liquibase 4.20+
- **Connection Pool**: HikariCP (Spring Boot default)

---

## Database Schema & Migrations

### Liquibase Migration Structure

```
src/main/resources/db/changelog/
├── db.changelog-master.xml
├── changesets/
│   ├── 001-create-extensions.xml
│   ├── 002-create-case-search-index.xml
│   ├── 003-create-indexes.xml
│   ├── 004-create-partitions.xml
│   └── 005-create-stored-procedures.xml
```

### Changelog Master File

**File**: `db/changelog/db.changelog-master.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<databaseChangeLog
    xmlns="http://www.liquibase.org/xml/ns/dbchangelog"
    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
    xsi:schemaLocation="http://www.liquibase.org/xml/ns/dbchangelog
    http://www.liquibase.org/xml/ns/dbchangelog/dbchangelog-4.20.xsd">

    <include file="changesets/001-create-extensions.xml"/>
    <include file="changesets/002-create-case-search-index.xml"/>
    <include file="changesets/003-create-indexes.xml"/>
    <include file="changesets/004-create-partitions.xml"/>
    <include file="changesets/005-create-stored-procedures.xml"/>

</databaseChangeLog>
```

### Changeset 001: Create Extensions

**File**: `db/changelog/changesets/001-create-extensions.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<databaseChangeLog
    xmlns="http://www.liquibase.org/xml/ns/dbchangelog"
    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
    xsi:schemaLocation="http://www.liquibase.org/xml/ns/dbchangelog
    http://www.liquibase.org/xml/ns/dbchangelog/dbchangelog-4.20.xsd">

    <changeSet id="001-create-extensions" author="system">
        <comment>Create PostgreSQL extensions: pgvector and uuid-ossp</comment>
        
        <sql>
            CREATE EXTENSION IF NOT EXISTS vector;
            CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
        </sql>
        
        <rollback>
            DROP EXTENSION IF EXISTS vector;
            DROP EXTENSION IF EXISTS "uuid-ossp";
        </rollback>
    </changeSet>

</databaseChangeLog>
```

### Changeset 002: Create Case Search Index Table

**File**: `db/changelog/changesets/002-create-case-search-index.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<databaseChangeLog
    xmlns="http://www.liquibase.org/xml/ns/dbchangelog"
    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
    xsi:schemaLocation="http://www.liquibase.org/xml/ns/dbchangelog
    http://www.liquibase.org/xml/ns/dbchangelog/dbchangelog-4.20.xsd">

    <changeSet id="002-create-case-search-index" author="system">
        <comment>Create partitioned case_search_index table</comment>
        
        <createTable tableName="case_search_index" remarks="Denormalized search table with vectors and full-text search">
            <column name="chunk_id" type="UUID">
                <constraints primaryKey="true" nullable="false"/>
            </column>
            <column name="case_id" type="VARCHAR(50)">
                <constraints nullable="false"/>
            </column>
            <column name="document_id" type="UUID">
                <constraints nullable="false"/>
            </column>
            <column name="case_date" type="TIMESTAMP">
                <constraints nullable="true"/>
            </column>
            <column name="case_status" type="VARCHAR(20)">
                <constraints nullable="true"/>
            </column>
            <column name="case_category" type="VARCHAR(50)">
                <constraints nullable="true"/>
            </column>
            <column name="case_summary" type="TEXT">
                <constraints nullable="true"/>
            </column>
            <column name="chunk_index" type="INTEGER">
                <constraints nullable="false"/>
            </column>
            <column name="content" type="TEXT">
                <constraints nullable="false"/>
            </column>
            <column name="content_tsvector" type="tsvector">
                <constraints nullable="true"/>
            </column>
            <column name="embedding" type="vector(768)">
                <constraints nullable="false"/>
            </column>
            <column name="created_at" type="TIMESTAMP" defaultValueComputed="CURRENT_TIMESTAMP">
                <constraints nullable="false"/>
            </column>
            <column name="updated_at" type="TIMESTAMP" defaultValueComputed="CURRENT_TIMESTAMP">
                <constraints nullable="false"/>
            </column>
        </createTable>
        
        <sql>
            -- Partition by case_date (range partitioning)
            ALTER TABLE case_search_index PARTITION BY RANGE (case_date);
        </sql>
        
        <rollback>
            DROP TABLE IF EXISTS case_search_index CASCADE;
        </rollback>
    </changeSet>

</databaseChangeLog>
```

### Changeset 003: Create Indexes

**File**: `db/changelog/changesets/003-create-indexes.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<databaseChangeLog
    xmlns="http://www.liquibase.org/xml/ns/dbchangelog"
    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
    xsi:schemaLocation="http://www.liquibase.org/xml/ns/dbchangelog
    http://www.liquibase.org/xml/ns/dbchangelog/dbchangelog-4.20.xsd">

    <changeSet id="003-create-indexes" author="system">
        <comment>Create indexes for hybrid search performance</comment>
        
        <sql>
            -- HNSW Index for fast vector similarity search
            CREATE INDEX idx_vector_hnsw ON case_search_index 
            USING hnsw (embedding vector_cosine_ops)
            WITH (m = 16, ef_construction = 64);
            
            -- GIN Index for fast full-text search
            CREATE INDEX idx_tsvector_gin ON case_search_index 
            USING GIN (content_tsvector);
            
            -- B-Tree Indexes for structured filtering
            CREATE INDEX idx_case_filters ON case_search_index 
            (case_id, case_status, case_date);
            
            CREATE INDEX idx_document_id ON case_search_index (document_id);
            CREATE INDEX idx_case_date ON case_search_index (case_date);
        </sql>
        
        <rollback>
            DROP INDEX IF EXISTS idx_vector_hnsw;
            DROP INDEX IF EXISTS idx_tsvector_gin;
            DROP INDEX IF EXISTS idx_case_filters;
            DROP INDEX IF EXISTS idx_document_id;
            DROP INDEX IF EXISTS idx_case_date;
        </rollback>
    </changeSet>

</databaseChangeLog>
```

### Changeset 004: Create Partitions

**File**: `db/changelog/changesets/004-create-partitions.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<databaseChangeLog
    xmlns="http://www.liquibase.org/xml/ns/dbchangelog"
    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
    xsi:schemaLocation="http://www.liquibase.org/xml/ns/dbchangelog
    http://www.liquibase.org/xml/ns/dbchangelog/dbchangelog-4.20.xsd">

    <changeSet id="004-create-partitions" author="system">
        <comment>Create initial partitions for case_search_index table</comment>
        
        <sql>
            -- Create partitions by year (example: 2020-2024)
            CREATE TABLE case_search_index_2020 PARTITION OF case_search_index
            FOR VALUES FROM ('2020-01-01') TO ('2021-01-01');
            
            CREATE TABLE case_search_index_2021 PARTITION OF case_search_index
            FOR VALUES FROM ('2021-01-01') TO ('2022-01-01');
            
            CREATE TABLE case_search_index_2022 PARTITION OF case_search_index
            FOR VALUES FROM ('2022-01-01') TO ('2023-01-01');
            
            CREATE TABLE case_search_index_2023 PARTITION OF case_search_index
            FOR VALUES FROM ('2023-01-01') TO ('2024-01-01');
            
            CREATE TABLE case_search_index_2024 PARTITION OF case_search_index
            FOR VALUES FROM ('2024-01-01') TO ('2025-01-01');
            
            -- Default partition for future dates
            CREATE TABLE case_search_index_default PARTITION OF case_search_index
            DEFAULT;
        </sql>
        
        <rollback>
            DROP TABLE IF EXISTS case_search_index_2020 CASCADE;
            DROP TABLE IF EXISTS case_search_index_2021 CASCADE;
            DROP TABLE IF EXISTS case_search_index_2022 CASCADE;
            DROP TABLE IF EXISTS case_search_index_2023 CASCADE;
            DROP TABLE IF EXISTS case_search_index_2024 CASCADE;
            DROP TABLE IF EXISTS case_search_index_default CASCADE;
        </rollback>
    </changeSet>

</databaseChangeLog>
```

### Changeset 005: Create Stored Procedures

**File**: `db/changelog/changesets/005-create-stored-procedures.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<databaseChangeLog
    xmlns="http://www.liquibase.org/xml/ns/dbchangelog"
    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
    xsi:schemaLocation="http://www.liquibase.org/xml/ns/dbchangelog
    http://www.liquibase.org/xml/ns/dbchangelog/dbchangelog-4.20.xsd">

    <changeSet id="005-create-stored-procedures" author="system">
        <comment>Create stored procedure for RRF hybrid search</comment>
        
        <sql>
            CREATE OR REPLACE FUNCTION hybrid_search_rrf(
                query_vector vector(768),
                keyword_query TEXT,
                filter_conditions TEXT DEFAULT NULL,
                limit_results INTEGER DEFAULT 10,
                k1 INTEGER DEFAULT 60,
                k2 INTEGER DEFAULT 60
            )
            RETURNS TABLE (
                chunk_id UUID,
                case_id VARCHAR(50),
                document_id UUID,
                content TEXT,
                rrf_score NUMERIC,
                vector_rank INTEGER,
                keyword_rank INTEGER
            )
            LANGUAGE plpgsql
            AS $$
            DECLARE
                vector_results RECORD;
                keyword_results RECORD;
                combined_results RECORD;
            BEGIN
                -- Vector similarity search
                WITH vector_search AS (
                    SELECT 
                        chunk_id,
                        case_id,
                        document_id,
                        content,
                        1 - (embedding <=> query_vector) AS similarity_score,
                        ROW_NUMBER() OVER (ORDER BY embedding <=> query_vector) AS rank
                    FROM case_search_index
                    WHERE ($3 IS NULL OR $3 = '')
                    ORDER BY embedding <=> query_vector
                    LIMIT k1
                ),
                -- Keyword search
                keyword_search AS (
                    SELECT 
                        chunk_id,
                        case_id,
                        document_id,
                        content,
                        ts_rank(content_tsvector, plainto_tsquery('english', keyword_query)) AS rank_score,
                        ROW_NUMBER() OVER (ORDER BY ts_rank(content_tsvector, plainto_tsquery('english', keyword_query)) DESC) AS rank
                    FROM case_search_index
                    WHERE content_tsvector @@ plainto_tsquery('english', keyword_query)
                    AND ($3 IS NULL OR $3 = '')
                    LIMIT k2
                )
                -- Reciprocal Rank Fusion
                SELECT 
                    COALESCE(v.chunk_id, k.chunk_id) AS chunk_id,
                    COALESCE(v.case_id, k.case_id) AS case_id,
                    COALESCE(v.document_id, k.document_id) AS document_id,
                    COALESCE(v.content, k.content) AS content,
                    (1.0 / (k1 + COALESCE(v.rank, k1 + 1)) + 1.0 / (k2 + COALESCE(k.rank, k2 + 1))) AS rrf_score,
                    v.rank AS vector_rank,
                    k.rank AS keyword_rank
                FROM vector_search v
                FULL OUTER JOIN keyword_search k ON v.chunk_id = k.chunk_id
                ORDER BY rrf_score DESC
                LIMIT limit_results;
            END;
            $$;
        </sql>
        
        <rollback>
            DROP FUNCTION IF EXISTS hybrid_search_rrf(vector, TEXT, TEXT, INTEGER, INTEGER, INTEGER);
        </rollback>
    </changeSet>

</databaseChangeLog>
```

---

## API Specifications

### Backend API - OpenAPI Specification

**File**: `backend-api/src/main/resources/openapi/api-spec.yaml`

```yaml
openapi: 3.0.3
info:
  title: Hybrid Search API
  version: 1.0.0
  description: Enterprise-grade hybrid search API combining semantic and keyword search

servers:
  - url: http://localhost:8080/api/v1
    description: Local development server
  - url: https://api.example.com/api/v1
    description: Production server

paths:
  /documents/upload:
    post:
      summary: Upload and process a document
      operationId: uploadDocument
      tags:
        - Documents
      requestBody:
        required: true
        content:
          multipart/form-data:
            schema:
              type: object
              required:
                - file
                - caseId
              properties:
                file:
                  type: string
                  format: binary
                caseId:
                  type: string
                  example: "CASE-2024-001"
                caseDate:
                  type: string
                  format: date-time
                  example: "2024-01-15T10:00:00Z"
                caseStatus:
                  type: string
                  enum: [OPEN, CLOSED, PENDING]
                  example: "OPEN"
                caseCategory:
                  type: string
                  example: "Legal"
                caseSummary:
                  type: string
                  example: "Contract review case"
      responses:
        '201':
          description: Document uploaded and processed successfully
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/DocumentProcessedResponse'
        '400':
          $ref: '#/components/responses/BadRequest'
        '500':
          $ref: '#/components/responses/InternalServerError'

  /search:
    post:
      summary: Perform hybrid search
      operationId: searchDocuments
      tags:
        - Search
      requestBody:
        required: true
        content:
          application/json:
            schema:
              $ref: '#/components/schemas/SearchRequest'
      responses:
        '200':
          description: Search results
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/SearchResponse'
        '400':
          $ref: '#/components/responses/BadRequest'
        '500':
          $ref: '#/components/responses/InternalServerError'

  /documents/{documentId}:
    get:
      summary: Get document by ID
      operationId: getDocument
      tags:
        - Documents
      parameters:
        - name: documentId
          in: path
          required: true
          schema:
            type: string
            format: uuid
      responses:
        '200':
          description: Document details
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/DocumentResponse'
        '404':
          $ref: '#/components/responses/NotFound'

components:
  schemas:
    SearchRequest:
      type: object
      required:
        - query
      properties:
        query:
          type: string
          description: Search query text
          example: "contract breach terms"
        filters:
          $ref: '#/components/schemas/SearchFilters'
        limit:
          type: integer
          default: 10
          minimum: 1
          maximum: 100
        offset:
          type: integer
          default: 0
          minimum: 0

    SearchFilters:
      type: object
      properties:
        caseId:
          type: string
        caseStatus:
          type: string
          enum: [OPEN, CLOSED, PENDING]
        caseDateFrom:
          type: string
          format: date-time
        caseDateTo:
          type: string
          format: date-time
        caseCategory:
          type: string
        # Add up to 100 filter fields as needed

    SearchResponse:
      type: object
      properties:
        results:
          type: array
          items:
            $ref: '#/components/schemas/SearchResult'
        total:
          type: integer
        page:
          type: integer
        pageSize:
          type: integer

    SearchResult:
      type: object
      properties:
        chunkId:
          type: string
          format: uuid
        documentId:
          type: string
          format: uuid
        caseId:
          type: string
        caseDate:
          type: string
          format: date-time
        caseStatus:
          type: string
        highlightedContent:
          type: string
          description: Content with highlighted search terms
        score:
          type: number
          format: float
          description: RRF score
        metadata:
          type: object

    DocumentProcessedResponse:
      type: object
      properties:
        documentId:
          type: string
          format: uuid
        status:
          type: string
          enum: [PROCESSING, COMPLETED, FAILED]
        chunksProcessed:
          type: integer
        message:
          type: string

    DocumentResponse:
      type: object
      properties:
        documentId:
          type: string
          format: uuid
        caseId:
          type: string
        fileName:
          type: string
        fileSize:
          type: integer
        mimeType:
          type: string
        uploadedAt:
          type: string
          format: date-time
        status:
          type: string

  responses:
    BadRequest:
      description: Bad request
      content:
        application/json:
          schema:
            $ref: '#/components/schemas/ErrorResponse'
    NotFound:
      description: Resource not found
      content:
        application/json:
          schema:
            $ref: '#/components/schemas/ErrorResponse'
    InternalServerError:
      description: Internal server error
      content:
        application/json:
          schema:
            $ref: '#/components/schemas/ErrorResponse'

    ErrorResponse:
      type: object
      properties:
        error:
          type: string
        message:
          type: string
        timestamp:
          type: string
          format: date-time
```

### Embedding Service - OpenAPI Specification

**File**: `embedding-service/openapi/api-spec.yaml`

```yaml
openapi: 3.0.3
info:
  title: Embedding Service API
  version: 1.0.0
  description: Microservice for generating text embeddings using Google Gemini API

servers:
  - url: http://localhost:8000/api/v1
    description: Local development server

paths:
  /embeddings:
    post:
      summary: Generate embedding for text
      operationId: generateEmbedding
      tags:
        - Embeddings
      requestBody:
        required: true
        content:
          application/json:
            schema:
              $ref: '#/components/schemas/EmbeddingRequest'
      responses:
        '200':
          description: Embedding generated successfully
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/EmbeddingResponse'
        '400':
          $ref: '#/components/responses/BadRequest'
        '500':
          $ref: '#/components/responses/InternalServerError'

  /embeddings/batch:
    post:
      summary: Generate embeddings for multiple texts
      operationId: generateBatchEmbeddings
      tags:
        - Embeddings
      requestBody:
        required: true
        content:
          application/json:
            schema:
              $ref: '#/components/schemas/BatchEmbeddingRequest'
      responses:
        '200':
          description: Embeddings generated successfully
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/BatchEmbeddingResponse'

  /health:
    get:
      summary: Health check endpoint
      operationId: healthCheck
      tags:
        - Health
      responses:
        '200':
          description: Service is healthy
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/HealthResponse'

components:
  schemas:
    EmbeddingRequest:
      type: object
      required:
        - text
      properties:
        text:
          type: string
          description: Text to generate embedding for
          example: "This is a sample text for embedding"

    EmbeddingResponse:
      type: object
      properties:
        embedding:
          type: array
          items:
            type: number
          description: Vector embedding (768 dimensions)
        model:
          type: string
          example: "text-embedding-004"
        dimensions:
          type: integer
          example: 768

    BatchEmbeddingRequest:
      type: object
      required:
        - texts
      properties:
        texts:
          type: array
          items:
            type: string
          maxItems: 100

    BatchEmbeddingResponse:
      type: object
      properties:
        embeddings:
          type: array
          items:
            $ref: '#/components/schemas/EmbeddingResponse'

    HealthResponse:
      type: object
      properties:
        status:
          type: string
          example: "healthy"
        version:
          type: string

  responses:
    BadRequest:
      description: Bad request
    InternalServerError:
      description: Internal server error
```

---

## Implementation Steps

### Phase 1: Project Setup & Infrastructure

#### Step 1.1: Initialize Backend API (Java Spring Boot)

1. **Create Spring Boot Project**
   ```bash
   # Use Spring Initializr or create manually
   - Group: com.example
   - Artifact: hybrid-search-api
   - Dependencies:
     * Spring Web
     * Spring Data JPA
     * PostgreSQL Driver
     * Liquibase
     * jOOQ Code Generation
     * SpringDoc OpenAPI
     * Apache Tika
   ```

2. **Project Structure**
   ```
   backend-api/
   ├── src/main/java/com/example/hybridsearch/
   │   ├── HybridSearchApplication.java
   │   ├── config/
   │   │   ├── JooqConfig.java
   │   │   ├── LiquibaseConfig.java
   │   │   └── OpenApiConfig.java
   │   ├── controller/
   │   │   ├── DocumentController.java
   │   │   └── SearchController.java
   │   ├── service/
   │   │   ├── DocumentService.java
   │   │   ├── SearchService.java
   │   │   ├── ChunkingService.java
   │   │   └── EmbeddingClientService.java
   │   ├── repository/
   │   │   └── CaseSearchIndexRepository.java
   │   ├── dto/
   │   │   ├── SearchRequest.java
   │   │   ├── SearchResponse.java
   │   │   └── DocumentProcessedResponse.java
   │   ├── model/
   │   │   └── Document.java
   │   └── util/
   │       └── TextExtractor.java
   ├── src/main/resources/
   │   ├── application.yml
   │   ├── db/changelog/
   │   └── openapi/
   └── pom.xml
   ```

3. **Configure application.yml**
   ```yaml
   spring:
     application:
       name: hybrid-search-api
     datasource:
       url: jdbc:postgresql://localhost:5432/hybrid_search
       username: ${DB_USERNAME:postgres}
       password: ${DB_PASSWORD:postgres}
       driver-class-name: org.postgresql.Driver
       hikari:
         maximum-pool-size: 20
         minimum-idle: 5
     jpa:
       hibernate:
         ddl-auto: none
       show-sql: false
     liquibase:
       change-log: classpath:db/changelog/db.changelog-master.xml
   
   embedding:
     service:
       url: http://localhost:8000/api/v1
       timeout: 30000
   
   chunking:
     chunk-size: 500
     overlap: 50
   
   server:
     port: 8080
   
   springdoc:
     api-docs:
       path: /api-docs
     swagger-ui:
       path: /swagger-ui.html
   ```

#### Step 1.2: Initialize Embedding Service (Python FastAPI)

1. **Create Python Project**
   ```bash
   mkdir embedding-service
   cd embedding-service
   python -m venv venv
   source venv/bin/activate  # On Windows: venv\Scripts\activate
   ```

2. **Project Structure**
   ```
   embedding-service/
   ├── app/
   │   ├── __init__.py
   │   ├── main.py
   │   ├── models/
   │   │   ├── __init__.py
   │   │   ├── embedding_request.py
   │   │   └── embedding_response.py
   │   ├── services/
   │   │   ├── __init__.py
   │   │   └── gemini_service.py
   │   └── config.py
   ├── requirements.txt
   ├── .env
   └── Dockerfile
   ```

3. **Create requirements.txt**
   ```
   fastapi==0.104.1
   uvicorn[standard]==0.24.0
   google-generativeai==0.3.1
   pydantic==2.5.0
   pydantic-settings==2.1.0
   python-dotenv==1.0.0
   ```

4. **Create .env file**
   ```
   GEMINI_API_KEY=your_api_key_here
   PORT=8000
   LOG_LEVEL=INFO
   ```

#### Step 1.3: Initialize Frontend (React TypeScript)

1. **Create React Project**
   ```bash
   npm create vite@latest frontend -- --template react-ts
   cd frontend
   npm install
   ```

2. **Install Dependencies**
   ```bash
   npm install axios react-query @mui/material @emotion/react @emotion/styled
   npm install @mui/icons-material
   npm install --save-dev @types/node
   ```

3. **Project Structure**
   ```
   frontend/
   ├── src/
   │   ├── components/
   │   │   ├── SearchBar.tsx
   │   │   ├── SearchResults.tsx
   │   │   ├── DocumentUpload.tsx
   │   │   └── FilterPanel.tsx
   │   ├── services/
   │   │   ├── api.ts
   │   │   └── searchService.ts
   │   ├── hooks/
   │   │   └── useSearch.ts
   │   ├── types/
   │   │   └── index.ts
   │   ├── App.tsx
   │   └── main.tsx
   ├── package.json
   └── vite.config.ts
   ```

#### Step 1.4: Setup PostgreSQL Database

1. **Install PostgreSQL 15+**
   ```bash
   # macOS
   brew install postgresql@15
   
   # Ubuntu
   sudo apt-get install postgresql-15
   ```

2. **Install pgvector Extension**
   ```bash
   # macOS
   brew install pgvector
   
   # Or compile from source
   git clone --branch v0.5.1 https://github.com/pgvector/pgvector.git
   cd pgvector
   make
   make install
   ```

3. **Create Database**
   ```sql
   CREATE DATABASE hybrid_search;
   \c hybrid_search
   CREATE EXTENSION vector;
   CREATE EXTENSION "uuid-ossp";
   ```

### Phase 2: Database Implementation

#### Step 2.1: Configure Liquibase

1. **Add Liquibase Dependencies to pom.xml**
   ```xml
   <dependency>
       <groupId>org.liquibase</groupId>
       <artifactId>liquibase-core</artifactId>
   </dependency>
   ```

2. **Create all changeset files** (as defined in Database Schema section)

3. **Test Migration**
   ```bash
   # Run Spring Boot application to trigger Liquibase
   mvn spring-boot:run
   ```

#### Step 2.2: Configure jOOQ Code Generation

1. **Add jOOQ Dependencies**
   ```xml
   <dependency>
       <groupId>org.jooq</groupId>
       <artifactId>jooq</artifactId>
   </dependency>
   <dependency>
       <groupId>org.jooq</groupId>
       <artifactId>jooq-codegen-maven</artifactId>
       <scope>provided</scope>
   </dependency>
   ```

2. **Configure jOOQ Maven Plugin**
   ```xml
   <plugin>
       <groupId>org.jooq</groupId>
       <artifactId>jooq-codegen-maven</artifactId>
       <executions>
           <execution>
               <goals>
                   <goal>generate</goal>
               </goals>
           </execution>
       </executions>
       <configuration>
           <jdbc>
               <driver>org.postgresql.Driver</driver>
               <url>jdbc:postgresql://localhost:5432/hybrid_search</url>
               <user>postgres</user>
               <password>postgres</password>
           </jdbc>
           <generator>
               <database>
                   <name>org.jooq.meta.postgres.PostgresDatabase</name>
                   <includes>case_search_index</includes>
               </database>
               <target>
                   <packageName>com.example.hybridsearch.jooq</packageName>
                   <directory>src/main/java</directory>
               </target>
           </generator>
       </configuration>
   </plugin>
   ```

3. **Generate jOOQ Classes**
   ```bash
   mvn clean compile jooq-codegen:generate
   ```

### Phase 3: Backend API Implementation

#### Step 3.1: Implement Document Service

**File**: `src/main/java/com/example/hybridsearch/service/DocumentService.java`

```java
@Service
@Slf4j
public class DocumentService {
    
    @Autowired
    private TextExtractor textExtractor;
    
    @Autowired
    private ChunkingService chunkingService;
    
    @Autowired
    private EmbeddingClientService embeddingClient;
    
    @Autowired
    private CaseSearchIndexRepository repository;
    
    @Transactional
    public DocumentProcessedResponse processDocument(
            MultipartFile file,
            String caseId,
            LocalDateTime caseDate,
            String caseStatus,
            String caseCategory,
            String caseSummary) {
        
        try {
            // 1. Extract text using Apache Tika
            TextExtractionResult extraction = textExtractor.extract(file);
            
            // 2. Chunk the document
            List<TextChunk> chunks = chunkingService.chunk(
                extraction.getText(),
                500, // chunk size
                50   // overlap
            );
            
            // 3. Process chunks in parallel
            List<CompletableFuture<ChunkProcessingResult>> futures = chunks.stream()
                .map(chunk -> processChunkAsync(chunk, caseId, caseDate, caseStatus, 
                                               caseCategory, caseSummary, extraction.getMetadata()))
                .collect(Collectors.toList());
            
            // 4. Wait for all chunks to be processed
            List<ChunkProcessingResult> results = futures.stream()
                .map(CompletableFuture::join)
                .collect(Collectors.toList());
            
            return DocumentProcessedResponse.builder()
                .status("COMPLETED")
                .chunksProcessed(results.size())
                .build();
                
        } catch (Exception e) {
            log.error("Error processing document", e);
            throw new DocumentProcessingException("Failed to process document", e);
        }
    }
    
    private CompletableFuture<ChunkProcessingResult> processChunkAsync(
            TextChunk chunk, String caseId, LocalDateTime caseDate,
            String caseStatus, String caseCategory, String caseSummary,
            Map<String, String> metadata) {
        
        return CompletableFuture.supplyAsync(() -> {
            try {
                // 1. Generate embedding
                EmbeddingResponse embedding = embeddingClient.generateEmbedding(
                    buildEmbeddingText(chunk, caseSummary, caseCategory)
                );
                
                // 2. Generate tsvector
                String tsvector = generateTsvector(chunk.getText());
                
                // 3. Save to database
                CaseSearchIndexEntity entity = new CaseSearchIndexEntity();
                entity.setChunkId(UUID.randomUUID());
                entity.setCaseId(caseId);
                entity.setCaseDate(caseDate);
                entity.setCaseStatus(caseStatus);
                entity.setCaseCategory(caseCategory);
                entity.setContent(chunk.getText());
                entity.setContentTsvector(tsvector);
                entity.setEmbedding(embedding.getEmbedding());
                entity.setChunkIndex(chunk.getIndex());
                
                repository.save(entity);
                
                return ChunkProcessingResult.success();
            } catch (Exception e) {
                log.error("Error processing chunk", e);
                return ChunkProcessingResult.failure(e.getMessage());
            }
        });
    }
    
    private String buildEmbeddingText(TextChunk chunk, String caseSummary, String caseCategory) {
        StringBuilder sb = new StringBuilder();
        if (caseSummary != null) {
            sb.append("Summary: ").append(caseSummary).append(". ");
        }
        if (caseCategory != null) {
            sb.append("Category: ").append(caseCategory).append(". ");
        }
        sb.append(chunk.getText());
        return sb.toString();
    }
    
    private String generateTsvector(String text) {
        // Use PostgreSQL's to_tsvector function
        // This will be done in the database via native query
        return text;
    }
}
```

#### Step 3.2: Implement Chunking Service

**File**: `src/main/java/com/example/hybridsearch/service/ChunkingService.java`

```java
@Service
@Slf4j
public class ChunkingService {
    
    public List<TextChunk> chunk(String text, int chunkSize, int overlap) {
        // Simple token-based chunking (can be enhanced with sentence-aware chunking)
        List<String> tokens = tokenize(text);
        List<TextChunk> chunks = new ArrayList<>();
        
        int index = 0;
        int chunkIndex = 0;
        
        while (index < tokens.size()) {
            int endIndex = Math.min(index + chunkSize, tokens.size());
            List<String> chunkTokens = tokens.subList(index, endIndex);
            String chunkText = String.join(" ", chunkTokens);
            
            chunks.add(TextChunk.builder()
                .index(chunkIndex++)
                .text(chunkText)
                .startOffset(index)
                .endOffset(endIndex)
                .build());
            
            // Move forward with overlap
            index += (chunkSize - overlap);
        }
        
        return chunks;
    }
    
    private List<String> tokenize(String text) {
        // Simple whitespace tokenization
        // Can be enhanced with proper NLP tokenization
        return Arrays.asList(text.split("\\s+"));
    }
}
```

#### Step 3.3: Implement Search Service with jOOQ

**File**: `src/main/java/com/example/hybridsearch/service/SearchService.java`

```java
@Service
@Slf4j
public class SearchService {
    
    @Autowired
    private DSLContext dsl;
    
    @Autowired
    private EmbeddingClientService embeddingClient;
    
    public SearchResponse search(SearchRequest request) {
        // 1. Generate query embedding
        EmbeddingResponse queryEmbedding = embeddingClient.generateEmbedding(request.getQuery());
        
        // 2. Build hybrid query using jOOQ
        List<SearchResult> results = executeHybridSearch(
            queryEmbedding.getEmbedding(),
            request.getQuery(),
            request.getFilters(),
            request.getLimit()
        );
        
        return SearchResponse.builder()
            .results(results)
            .total(results.size())
            .page(request.getOffset() / request.getLimit() + 1)
            .pageSize(request.getLimit())
            .build();
    }
    
    private List<SearchResult> executeHybridSearch(
            List<Float> queryVector,
            String keywordQuery,
            SearchFilters filters,
            int limit) {
        
        // Build WHERE conditions using jOOQ
        Condition whereCondition = buildWhereConditions(filters);
        
        // Build RRF query
        String sql = buildRRFQuery(queryVector, keywordQuery, whereCondition, limit);
        
        // Execute native query
        List<Map<String, Object>> rows = dsl.fetch(sql).intoMaps();
        
        // Map to SearchResult DTOs
        return rows.stream()
            .map(this::mapToSearchResult)
            .collect(Collectors.toList());
    }
    
    private Condition buildWhereConditions(SearchFilters filters) {
        Condition condition = DSL.trueCondition();
        CaseSearchIndex table = CaseSearchIndex.CASE_SEARCH_INDEX;
        
        if (filters.getCaseId() != null) {
            condition = condition.and(table.CASE_ID.eq(filters.getCaseId()));
        }
        
        if (filters.getCaseStatus() != null) {
            condition = condition.and(table.CASE_STATUS.eq(filters.getCaseStatus()));
        }
        
        if (filters.getCaseDateFrom() != null && filters.getCaseDateTo() != null) {
            condition = condition.and(
                table.CASE_DATE.between(
                    filters.getCaseDateFrom(),
                    filters.getCaseDateTo()
                )
            );
        }
        
        // Add more filter conditions as needed (up to 100 fields)
        
        return condition;
    }
    
    private String buildRRFQuery(
            List<Float> queryVector,
            String keywordQuery,
            Condition whereCondition,
            int limit) {
        
        // Convert vector to PostgreSQL array format
        String vectorArray = queryVector.stream()
            .map(String::valueOf)
            .collect(Collectors.joining(", ", "[", "]"));
        
        // Build SQL with RRF
        return String.format(
            "WITH vector_search AS (" +
            "  SELECT chunk_id, case_id, document_id, content, " +
            "         1 - (embedding <=> '%s'::vector) AS similarity, " +
            "         ROW_NUMBER() OVER (ORDER BY embedding <=> '%s'::vector) AS rank " +
            "  FROM case_search_index " +
            "  WHERE %s " +
            "  LIMIT 60" +
            "), " +
            "keyword_search AS (" +
            "  SELECT chunk_id, case_id, document_id, content, " +
            "         ts_rank(content_tsvector, plainto_tsquery('english', '%s')) AS rank_score, " +
            "         ROW_NUMBER() OVER (ORDER BY ts_rank DESC) AS rank " +
            "  FROM case_search_index " +
            "  WHERE content_tsvector @@ plainto_tsquery('english', '%s') " +
            "    AND %s " +
            "  LIMIT 60" +
            ") " +
            "SELECT " +
            "  COALESCE(v.chunk_id, k.chunk_id) AS chunk_id, " +
            "  COALESCE(v.case_id, k.case_id) AS case_id, " +
            "  COALESCE(v.document_id, k.document_id) AS document_id, " +
            "  COALESCE(v.content, k.content) AS content, " +
            "  (1.0 / (60 + COALESCE(v.rank, 61)) + 1.0 / (60 + COALESCE(k.rank, 61))) AS rrf_score " +
            "FROM vector_search v " +
            "FULL OUTER JOIN keyword_search k ON v.chunk_id = k.chunk_id " +
            "ORDER BY rrf_score DESC " +
            "LIMIT %d",
            vectorArray, vectorArray, whereCondition.toString(),
            keywordQuery, keywordQuery, whereCondition.toString(),
            limit
        );
    }
    
    private SearchResult mapToSearchResult(Map<String, Object> row) {
        // Map database row to SearchResult DTO
        // Include highlighted content using ts_headline
        return SearchResult.builder()
            .chunkId((UUID) row.get("chunk_id"))
            .caseId((String) row.get("case_id"))
            .highlightedContent((String) row.get("highlighted_content"))
            .score(((Number) row.get("rrf_score")).doubleValue())
            .build();
    }
}
```

#### Step 3.4: Implement REST Controllers

**File**: `src/main/java/com/example/hybridsearch/controller/DocumentController.java`

```java
@RestController
@RequestMapping("/api/v1/documents")
@Tag(name = "Documents", description = "Document management endpoints")
public class DocumentController {
    
    @Autowired
    private DocumentService documentService;
    
    @PostMapping("/upload")
    @Operation(summary = "Upload and process a document")
    public ResponseEntity<DocumentProcessedResponse> uploadDocument(
            @RequestParam("file") MultipartFile file,
            @RequestParam("caseId") String caseId,
            @RequestParam(value = "caseDate", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime caseDate,
            @RequestParam(value = "caseStatus", required = false) String caseStatus,
            @RequestParam(value = "caseCategory", required = false) String caseCategory,
            @RequestParam(value = "caseSummary", required = false) String caseSummary) {
        
        DocumentProcessedResponse response = documentService.processDocument(
            file, caseId, caseDate, caseStatus, caseCategory, caseSummary
        );
        
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
```

**File**: `src/main/java/com/example/hybridsearch/controller/SearchController.java`

```java
@RestController
@RequestMapping("/api/v1/search")
@Tag(name = "Search", description = "Hybrid search endpoints")
public class SearchController {
    
    @Autowired
    private SearchService searchService;
    
    @PostMapping
    @Operation(summary = "Perform hybrid search")
    public ResponseEntity<SearchResponse> search(@RequestBody SearchRequest request) {
        SearchResponse response = searchService.search(request);
        return ResponseEntity.ok(response);
    }
}
```

### Phase 4: Embedding Service Implementation

#### Step 4.1: Implement Gemini Service

**File**: `app/services/gemini_service.py`

```python
import google.generativeai as genai
from typing import List
from app.config import settings

class GeminiService:
    def __init__(self):
        genai.configure(api_key=settings.GEMINI_API_KEY)
        self.model = genai.GenerativeModel('text-embedding-004')
    
    def generate_embedding(self, text: str) -> List[float]:
        """Generate embedding for a single text"""
        result = self.model.embed_content(text)
        return result['embedding']
    
    def generate_batch_embeddings(self, texts: List[str]) -> List[List[float]]:
        """Generate embeddings for multiple texts"""
        embeddings = []
        for text in texts:
            embedding = self.generate_embedding(text)
            embeddings.append(embedding)
        return embeddings
```

#### Step 4.2: Implement FastAPI Endpoints

**File**: `app/main.py`

```python
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from app.models.embedding_request import EmbeddingRequest, BatchEmbeddingRequest
from app.models.embedding_response import EmbeddingResponse, BatchEmbeddingResponse
from app.services.gemini_service import GeminiService
from app.config import settings

app = FastAPI(
    title="Embedding Service API",
    version="1.0.0",
    description="Microservice for generating text embeddings"
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

gemini_service = GeminiService()

@app.post("/api/v1/embeddings", response_model=EmbeddingResponse)
async def generate_embedding(request: EmbeddingRequest):
    try:
        embedding = gemini_service.generate_embedding(request.text)
        return EmbeddingResponse(
            embedding=embedding,
            model="text-embedding-004",
            dimensions=len(embedding)
        )
    except Exception as e:
        raise HTTPException(status_code=500, detail=str(e))

@app.post("/api/v1/embeddings/batch", response_model=BatchEmbeddingResponse)
async def generate_batch_embeddings(request: BatchEmbeddingRequest):
    try:
        embeddings = gemini_service.generate_batch_embeddings(request.texts)
        return BatchEmbeddingResponse(
            embeddings=[
                EmbeddingResponse(
                    embedding=emb,
                    model="text-embedding-004",
                    dimensions=len(emb)
                )
                for emb in embeddings
            ]
        )
    except Exception as e:
        raise HTTPException(status_code=500, detail=str(e))

@app.get("/health")
async def health_check():
    return {"status": "healthy", "version": "1.0.0"}

if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="0.0.0.0", port=settings.PORT)
```

### Phase 5: Frontend Implementation

#### Step 5.1: Create API Service

**File**: `src/services/api.ts`

```typescript
import axios from 'axios';

const api = axios.create({
  baseURL: 'http://localhost:8080/api/v1',
  headers: {
    'Content-Type': 'application/json',
  },
});

export default api;
```

#### Step 5.2: Create Search Service

**File**: `src/services/searchService.ts`

```typescript
import api from './api';
import { SearchRequest, SearchResponse } from '../types';

export const searchService = {
  search: async (request: SearchRequest): Promise<SearchResponse> => {
    const response = await api.post<SearchResponse>('/search', request);
    return response.data;
  },
  
  uploadDocument: async (formData: FormData): Promise<any> => {
    const response = await api.post('/documents/upload', formData, {
      headers: {
        'Content-Type': 'multipart/form-data',
      },
    });
    return response.data;
  },
};
```

#### Step 5.3: Create Search Component

**File**: `src/components/SearchBar.tsx`

```typescript
import React, { useState } from 'react';
import { TextField, Button, Box } from '@mui/material';
import SearchIcon from '@mui/icons-material/Search';

interface SearchBarProps {
  onSearch: (query: string) => void;
  loading?: boolean;
}

export const SearchBar: React.FC<SearchBarProps> = ({ onSearch, loading }) => {
  const [query, setQuery] = useState('');

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    onSearch(query);
  };

  return (
    <Box component="form" onSubmit={handleSubmit} sx={{ display: 'flex', gap: 2, mb: 3 }}>
      <TextField
        fullWidth
        label="Search documents"
        value={query}
        onChange={(e) => setQuery(e.target.value)}
        placeholder="Enter your search query..."
        disabled={loading}
      />
      <Button
        type="submit"
        variant="contained"
        startIcon={<SearchIcon />}
        disabled={loading || !query.trim()}
      >
        Search
      </Button>
    </Box>
  );
};
```

#### Step 5.4: Create Search Results Component

**File**: `src/components/SearchResults.tsx`

```typescript
import React from 'react';
import { Box, Card, CardContent, Typography, Chip } from '@mui/material';
import { SearchResult } from '../types';

interface SearchResultsProps {
  results: SearchResult[];
  loading?: boolean;
}

export const SearchResults: React.FC<SearchResultsProps> = ({ results, loading }) => {
  if (loading) {
    return <Typography>Loading...</Typography>;
  }

  if (results.length === 0) {
    return <Typography>No results found</Typography>;
  }

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
      {results.map((result) => (
        <Card key={result.chunkId}>
          <CardContent>
            <Box sx={{ display: 'flex', justifyContent: 'space-between', mb: 1 }}>
              <Typography variant="h6">{result.caseId}</Typography>
              <Chip label={`Score: ${result.score.toFixed(4)}`} size="small" />
            </Box>
            <Typography variant="body2" color="text.secondary" sx={{ mb: 1 }}>
              {result.caseDate} • {result.caseStatus}
            </Typography>
            <Typography
              variant="body1"
              dangerouslySetInnerHTML={{ __html: result.highlightedContent }}
            />
          </CardContent>
        </Card>
      ))}
    </Box>
  );
};
```

### Phase 6: Testing & Optimization

#### Step 6.1: Unit Tests

- **Backend**: JUnit tests for services
- **Frontend**: Jest + React Testing Library
- **Python**: pytest for embedding service

#### Step 6.2: Integration Tests

- Test full ingestion pipeline
- Test search pipeline end-to-end
- Performance testing (target: <200ms)

#### Step 6.3: Database Optimization

- Monitor query performance
- Adjust HNSW index parameters (m, ef_construction)
- Tune GIN index parameters
- Optimize partition strategy

---

## Testing Strategy

### Unit Tests
- Service layer tests (mocked dependencies)
- Repository tests (test containers)
- Component tests (React)

### Integration Tests
- End-to-end ingestion flow
- End-to-end search flow
- API contract tests

### Performance Tests
- Load testing with JMeter/k6
- Query performance benchmarks
- Concurrent user simulation

---

## Deployment Strategy

### Development
- Docker Compose for local development
- Hot reload for all services

### Production
- Kubernetes deployment
- Horizontal scaling for stateless services
- Database connection pooling
- Monitoring with Prometheus/Grafana
- Logging with ELK stack

### Docker Compose Example

```yaml
version: '3.8'

services:
  postgres:
    image: pgvector/pgvector:pg15
    environment:
      POSTGRES_DB: hybrid_search
      POSTGRES_USER: postgres
      POSTGRES_PASSWORD: postgres
    ports:
      - "5432:5432"
    volumes:
      - postgres_data:/var/lib/postgresql/data

  backend-api:
    build: ./backend-api
    ports:
      - "8080:8080"
    environment:
      SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/hybrid_search
    depends_on:
      - postgres
      - embedding-service

  embedding-service:
    build: ./embedding-service
    ports:
      - "8000:8000"
    environment:
      GEMINI_API_KEY: ${GEMINI_API_KEY}

  frontend:
    build: ./frontend
    ports:
      - "3000:3000"
    depends_on:
      - backend-api

volumes:
  postgres_data:
```

---

## Next Steps

1. **Review and approve this plan**
2. **Set up development environment**
3. **Initialize Git repositories**
4. **Begin Phase 1 implementation**
5. **Set up CI/CD pipeline**
6. **Configure monitoring and logging**

---

## Notes

- All API endpoints should follow RESTful conventions
- Use proper error handling and logging throughout
- Implement rate limiting for production
- Add authentication/authorization (OAuth2/JWT)
- Consider caching strategies for frequently accessed data
- Implement retry logic for external API calls
- Add comprehensive logging and monitoring

Phase 1:
PRD: Phase 1 – Document Ingestion & Extraction Service
1. Project Overview
Objective: Develop a Spring Boot service to ingest, parse, and persist document content and images while maintaining domain-specific metadata for partitioning and security.

Tech Stack: * Framework: Spring Boot 3.5.7, Java 21

Extraction: Apache Tika 3.2.3 (Latest Stable)

Persistence: PostgreSQL 16+

Migrations: Liquibase

API: OpenAPI 3.0 (SpringDoc)

2. Functional Requirements
FR-1: Multi-Format Document Upload

The system must expose a multipart/form-data endpoint to accept files (PDF, DOCX, PPTX, EML, MSG, PNG, JPG).

The system must accept domain metadata (Investigation Unit (IU), Region) at the time of upload.

FR-2: Recursive Content Extraction

Text Extraction: Extract all human-readable text from the document.

Embedded Document Extraction: If a document contains nested files (e.g., an image inside a Word doc or an attachment inside an EML), Tika must recursively extract them.

Inline Image Extraction: Specifically enable PDFParserConfig.setExtractInlineImages(true) to pull images from PDF layers.

FR-3: Metadata & Domain Persistence

System Metadata: Store file size, MIME type, MD5 hash (deduplication), and extraction timestamp.

Domain Metadata: Associate every document with an IU_ID and REGION_ID for partitioning and future entitlement checks.

3. Technical Architecture
C4 Level 2: Container Diagram

The service acts as an orchestrator between the API, the Tika engine, and the partitioned database.

UML Sequence Diagram: Extraction Flow

This diagram demonstrates the recursive nature of the extraction process to handle embedded images.

4. Database Design & Partitioning Strategy
To handle 350GB+ of data and millions of rows, we utilize PostgreSQL Declarative Partitioning.

Entity Relationship Overview

domain_reference: Stores Investigation Units and Regions.

document_metadata: Stores file-level info.

document_content (Partitioned): Stores the heavy text data. Partitioned by region_id or iu_id.

Liquibase Master Changelog (Excerpt)

The partition key must be part of the primary key in PostgreSQL partitioned tables.

SQL
-- file: db/changelog/v1_create_schema.sql
CREATE TABLE document_metadata (
    id UUID NOT NULL,
    file_name VARCHAR(255),
    file_hash VARCHAR(64), -- MD5/SHA256
    region_id INT NOT NULL,
    iu_id INT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_doc_metadata PRIMARY KEY (id, region_id) -- Partition key included
) PARTITION BY LIST (region_id);

CREATE TABLE document_content (
    id UUID NOT NULL,
    metadata_id UUID NOT NULL,
    extracted_text TEXT,
    region_id INT NOT NULL,
    CONSTRAINT pk_doc_content PRIMARY KEY (id, region_id)
) PARTITION BY LIST (region_id);
5. API Specification (OpenAPI)
The API is designed for high-throughput batching or single file uploads.

YAML
openapi: 3.0.3
info:
  title: Document Ingestion Service
  version: 1.0.0
paths:
  /api/v1/ingest:
    post:
      summary: Upload and process a document
      requestBody:
        content:
          multipart/form-data:
            schema:
              type: object
              properties:
                file:
                  type: string
                  format: binary
                regionId:
                  type: integer
                iuId:
                  type: integer
      responses:
        '202':
          description: Document accepted for processing
6. Tika Implementation Strategy (Internal Logic)
To fulfill the requirement of extracting images from within other documents, the TikaService must implement a custom EmbeddedDocumentExtractor.

Key Configuration:

PDFParserConfig: setExtractInlineImages(true).

RecursiveParserWrapper: Used to handle the "Document-in-Document" hierarchy.

Image Handling: During parseEmbedded, images are detected. Since images shouldn't be stored as TEXT, the service should save them to a specialized document_images table or S3 and store the reference in the database.

7. Non-Functional Requirements
Scalability: Partitioning ensures that when data grows to 350GB, queries for a specific Region do not scan the entire 350GB dataset.

Security: The region_id and iu_id columns are indexed and mandatory, allowing future "Row Level Security" (RLS) to be applied easily.

Performance: All text processing is asynchronous (handled via Spring @Async or a TaskExecutor).

Postgresql DB details as below:jdbc:postgresql://db.nrhsoabqeskybrznxfyi.supabase.co:5432/postgres?user=postgres&password=Sreeja1608!@