This is a comprehensive plan for building a high-performance, enterprise-grade Hybrid Search system. The architecture is designed to minimize model risk and maximize query speed by offloading complexity to PostgreSQL and using jOOQ for dynamic, optimized SQL generation.

I. Architecture and Component Overview
The solution follows a Polyglot Microservices architecture based on the C4 Model (Container Level).

C4 Container Diagram: Hybrid Search System

The system is composed of four main containers, each serving a distinct purpose:

Container	Technology	Purpose
Frontend (SPA)	React/TypeScript	User interface for search, filtering, and displaying highlighted results.
Backend API	Java Spring Boot	Manages REST endpoints, handles all business logic, orchestrates search, uses jOOQ for complex query building, and manages DB transactions.
Embedding Service	Python (FastAPI)	A dedicated microservice using the Gemini API for text embedding generation (Ingestion and Query time). Isolates AI logic from Java backend.
Database	PostgreSQL + PGVector	The central data store. Stores structured case data, extracted text, tsvector data for keywords, and vector data for semantic search.
II. Implementation Plan & Pipeline Design
The solution is divided into two phases: Ingestion Pipeline (data loading) and Search Pipeline (retrieval).

A. Activity Diagram: Ingestion Pipeline (Data Loading)

This process handles file processing, text extraction, and creation of the Hybrid Search Index.

Ingestion Steps (Java Spring Boot Orchestration):

Step	Component	Action	Key Technology
1. File Upload	Frontend → Spring Boot	User uploads file (or bulk job is started).	React, Spring Boot Controller
2. Text Extraction	Spring Boot	The DocumentService uses Apache Tika to extract content and metadata from the file (Word, PDF, EML, etc.). Tika also handles image OCR (Tesseract dependent).	Apache Tika (Java)
3. Chunking	Spring Boot	Split the large text document into smaller, contextually coherent chunks (e.g., 500 tokens with 50-token overlap).	Custom Java logic
4. Embeddings	Spring Boot → Python Service	Spring Boot calls the Python Embedding Service via REST for each text chunk.	REST/HTTP
5. Vector Generation	Python Service	Python uses the Gemini Embedding API to convert the text chunk into a vector array.	Python, Google GenAI SDK
6. Persistence	Spring Boot	Store the chunk text, the generated vector, the metadata (case ID, date), and the tsvector (Full Text Search index) in the PostgreSQL Denormalized Search Table.	Spring Data, PostgreSQL
B. UML Sequence Diagram: Search Pipeline (Query Retrieval)

This sequence details the high-performance Hybrid Search using jOOQ and Reciprocal Rank Fusion (RRF).

Search Steps (Sub-200ms Target):

Step	From	To	Action	Detail
1. Query/Filter	Frontend	Spring Boot	POST /search	Sends search text, and Criteria DTO (100 fields).
2. Embed Query	Spring Boot	Python Service	GET /embedding?q=...	Converts the user's text search into a vector.
3. Build Hybrid Query	Spring Boot	jOOQ Query Builder	buildHybridQuery(criteria, vector)	jOOQ generates the complex Native SQL containing RRF, the WHERE clause (from 100 fields), ts_vector, and pgvector operators.
4. Execute Query	Spring Boot	PostgreSQL	Execute Native SQL	PostgreSQL runs the highly optimized query against its HNSW and GIN indexes, returning the ranked (ID, RRF_Score).
5. Highlight Content	Spring Boot	PostgreSQL	Execute ts_headline()	Fetches the final content for the top 10 results and uses the native Postgres ts_headline function for highlighting based on keywords.
6. Response	Spring Boot	Frontend	200 OK (DTO List)	Returns the list of SearchResultDTOs containing the title, metadata, and the highlighted snippet.
III. Implementation Ideas and Logic
1. Structured Data Embedding (Point 3)

You stated a requirement to create embeddings for structured data. This is generally discouraged for performance/accuracy.

The Hybrid Solution: Do not embed structured data (like case_date or status). Instead, Denormalize it into the search table and use it as a Hard Filter via jOOQ.

The Only Exception: If you have structured fields that have semantic meaning (e.g., a short case_summary or case_category), you should concatenate these fields with the document text before creating the Gemini embedding.

Example: [Case ID: 123. Status: Open. Summary: Failed inspection on electrical systems.] {Document Text...}

2. PGVector Schema and Indexing

The denormalized table must be created with the proper indexes to support the high-speed hybrid search:

SQL
CREATE TABLE case_search_index (
    chunk_id UUID PRIMARY KEY,
    case_id VARCHAR(50) NOT NULL,
    -- STRUCTURED FILTER FIELDS (Filter/Join efficiency)
    case_date TIMESTAMP,
    case_status VARCHAR(20),
    -- UNSTRUCTURED FIELDS (Search efficiency)
    content TEXT,
    content_tsvector tsvector,        -- For Keyword Search (GIN Index)
    embedding vector(768)             -- For Semantic Search (HNSW Index)
) PARTITION BY RANGE (case_date); -- Critical for managing 350GB scale

-- 1. HNSW Index (Fast Vector Search)
CREATE INDEX idx_vector_hnsw ON case_search_index USING hnsw (embedding vector_cosine_ops);
-- 2. GIN Index (Fast Full Text Search)
CREATE INDEX idx_tsvector_gin ON case_search_index USING GIN (content_tsvector);
-- 3. B-Tree Index (Fast Structured Filtering)
CREATE INDEX idx_case_filters ON case_search_index (case_id, case_status, case_date);
3. jOOQ Implementation for Filtering (Point 4)

jOOQ is used to build the complete query, safely handling the 100 fields without string concatenation or SQL injection risk.

Code Generation: Use jOOQ to generate type-safe Java classes representing the case_search_index table.

Dynamic Filtering: Use jOOQ's DSL.conditions() to generate the WHERE clause from the criteria DTO.

RRF Native Query: Use jOOQ to execute the RRF logic as a Native Query or a Stored Procedure, passing the complex WHERE conditions and the vector array as parameters.

jOOQ Benefit: This allows you to write:

Java
// Example jOOQ condition building
Condition filter = DSL.trueCondition();

if (criteria.getDateStart() != null) {
    filter = filter.and(CASE_SEARCH_INDEX.CASE_DATE.between(criteria.getDateStart(), criteria.getDateEnd()));
}

if (criteria.getContentKeyword() != null) {
    // Dynamically adds the ts_vector search to the RRF query
    filter = filter.and(CASE_SEARCH_INDEX.CONTENT_TSVECTOR.matches(DSL.plain(criteria.getContentKeyword())));
}
// jOOQ safely translates this to optimized SQL for the DB to execute.
IV. Component and Activity Diagrams
A. UML Component Diagram

This shows the separation of concerns and dependencies.

B. Activity Diagram (Simplified RAG Cycle)

This visually summarizes the search sequence's internal decision flow.