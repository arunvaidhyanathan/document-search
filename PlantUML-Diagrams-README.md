# Document Search Service - PlantUML Diagrams

This directory contains PlantUML diagrams for the Document Search Service following the C4 model pattern.

## Diagrams Overview

### 1. System Context Diagram (Level 1)
**File:** `document-search-context-c4.puml`

Shows the high-level view of the Document Search Service and its interactions with users and external systems.

**Key Elements:**
- Users: Financial Crimes Analysts, Investigators, Compliance Officers
- Main System: Document Search Service
- External Systems: Case Management, Authentication, Audit, Oracle Database
- System boundaries and relationships

### 2. Architecture Diagram (Level 2 & 3)
**File:** `document-search-architecture-c4.puml`

Detailed architecture showing containers and components within the Document Search Service.

**Key Elements:**
- API Layer (Controllers)
- Service Layer (Business Logic)
- Data Access Layer (Repositories, Specifications)
- External Libraries (Apache Tika, HikariCP)
- Database Layer (Oracle tables and indexes)
- Cache Layer
- Maintenance & Monitoring

### 3. Complete Flow Diagram
**File:** `document-search-flow-diagram.puml`

Detailed sequence diagram showing end-to-end flows for all major operations.

**Flows Included:**
1. **Document Upload Flow**
   - File validation
   - Duplicate detection via SHA-256 hash
   - Text extraction using Apache Tika
   - Database persistence (3 tables)
   - Oracle Text index synchronization

2. **Document Search Flow**
   - Full-text search using Oracle CONTAINS
   - Wildcard search with substring indexes
   - Pagination and filtering
   - Relevance scoring

3. **Document Download Flow**
   - Metadata retrieval
   - BLOB content fetching
   - File streaming to client

4. **Advanced Search with Scoring Flow**
   - Native SQL queries with FIRST_ROWS hint
   - Relevance score calculation
   - Result mapping to DTOs

5. **Background Maintenance**
   - Weekly index optimization
   - Monthly document purging

## Viewing the Diagrams

### Online Viewers

1. **PlantUML Online Server**
   - Visit: http://www.plantuml.com/plantuml/uml/
   - Copy and paste diagram code
   - View rendered diagram

2. **VS Code Extension**
   - Install: "PlantUML" by jebbs
   - Open .puml file
   - Press `Alt+D` to preview

3. **IntelliJ IDEA Plugin**
   - Install: "PlantUML integration" plugin
   - Right-click .puml file → "Show PlantUML Diagram"

### Local Generation

```bash
# Install PlantUML (requires Java)
brew install plantuml  # macOS
apt-get install plantuml  # Ubuntu/Debian

# Generate PNG images
plantuml document-search-context-c4.puml
plantuml document-search-architecture-c4.puml
plantuml document-search-flow-diagram.puml

# Generate SVG (scalable)
plantuml -tsvg document-search-context-c4.puml
plantuml -tsvg document-search-architecture-c4.puml
plantuml -tsvg document-search-flow-diagram.puml
```

## C4 Model Hierarchy

The diagrams follow the C4 model pattern:

```
Level 1: System Context
└── Shows the system in its environment
    └── Users, External Systems, High-level interactions

Level 2: Container
└── Shows the containers (applications, data stores)
    └── API, Services, Database, Cache

Level 3: Component
└── Shows components within containers
    └── Controllers, Services, Repositories

Level 4: Code (Not included - implementation details)
└── Class diagrams, method signatures
```

## Key Architectural Patterns

### 1. Three-Table Design
```
case_documents (metadata)
    ├── Fast queries without BLOB/CLOB
    └── FK to cases table

case_document_content (binary)
    ├── BLOB storage
    └── Lazy loaded only when needed

case_document_text (extracted text)
    ├── CLOB storage
    └── Oracle Text indexed for search
```

### 2. Search Performance Strategy
- **Oracle Text CONTAINS**: 10-50ms queries
- **Substring Index**: Wildcard support
- **B-Tree Indexes**: Metadata filtering
- **FIRST_ROWS Hint**: Optimized pagination

### 3. Processing Flow
```
Upload → Validate → Hash → Extract → Store → Index → Return
   ↓         ↓        ↓       ↓        ↓       ↓       ↓
  API    Service   Tika    Tika   Database  Oracle  Response
```

## Technology Stack (from Diagrams)

| Component | Technology | Purpose |
|-----------|-----------|---------|
| **API Layer** | Spring REST | HTTP endpoints |
| **Service Layer** | Spring Service | Business logic |
| **Data Layer** | Spring Data JPA | Data access |
| **Text Extraction** | Apache Tika 3.2.3 | Document parsing |
| **Connection Pool** | HikariCP | Database connections |
| **Cache** | Caffeine | In-memory caching |
| **Database** | Oracle 19c | Data persistence |
| **Full-Text Search** | Oracle Text | Search indexing |
| **Async Processing** | Spring @Async | Background tasks |

## Performance Characteristics

From the flow diagram, expected response times:

| Operation | Response Time | Details |
|-----------|--------------|---------|
| Document Upload | 200-2000ms | Includes text extraction |
| Full-Text Search | 10-50ms | Oracle CONTAINS query |
| Wildcard Search | 50-200ms | Substring index |
| Metadata Query | 5-20ms | B-tree index |
| Document Download | 100-500ms | BLOB retrieval |

## Maintenance Schedule

As shown in the flow diagram:

- **Weekly**: Index optimization (Sunday 2 AM)
- **Monthly**: Purge deleted documents (1st day 3 AM)
- **Daily**: Statistics gathering (1 AM)

## Security Considerations

1. **Authentication**: Required for all operations
2. **Authorization**: Role-based access control
3. **Audit Logging**: All document operations logged
4. **PII Compliance**: No external search engines
5. **Data Encryption**: In transit (HTTPS) and at rest (TDE)

## Integration Points

From the context diagram:

1. **Case Management System**
   - Foreign key to cases table
   - Document-to-case association

2. **Authentication System**
   - SSO/LDAP integration
   - Token-based auth

3. **Audit System**
   - Async audit event publishing
   - Compliance tracking

## Usage in Documentation

These diagrams should be used in:

1. **System Design Documents**: Include context and architecture diagrams
2. **Developer Onboarding**: Use flow diagram to understand processes
3. **Deployment Planning**: Reference component structure
4. **Performance Tuning**: Analyze flow for bottlenecks
5. **Compliance Reviews**: Show data flow and security measures

## Updating Diagrams

When making changes to the system:

1. Update the PlantUML source files
2. Regenerate the images
3. Update this README if new diagrams are added
4. Version control all .puml files
5. Include in architectural review process

## Related Documentation

- `Document-Search-Implementation-Architecture.md` - Complete implementation guide
- Database schema scripts
- API documentation (Swagger/OpenAPI)
- Deployment runbooks

## Questions or Issues

For questions about the architecture or diagrams:
- Review the implementation architecture document
- Check Oracle Text documentation
- Reference Apache Tika official docs
- Consult Spring Data JPA documentation

---

**Last Updated:** November 2025  
**Diagram Format:** PlantUML  
**Architecture Pattern:** C4 Model  
**System Version:** 1.0
