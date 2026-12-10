# Library Management System — Level 7 JPA / Hibernate SQL Connect + Day 8 DTOs, Caching & Integration Tests

A Spring Boot 3.4 + Spring Data JPA + Hibernate 6 persistence and service architecture for a Library Management System featuring `BookEntity`, `MemberEntity`, and `LoanEntity` with lazy `@ManyToOne`/`@OneToMany` associations, `@Transactional` borrow/return workflows, service-level DTO mapping (`LibraryDtoMapper`), bounded Caffeine caching with `@Transactional(readOnly = true)` queries, 100% externalized YAML/environment configuration, SLF4J/Logback error isolation, and automated `@DataJpaTest` + `@SpringBootTest` integration tests.

---

## Project Layout

```text
src/
├── main/
│   ├── java/com/library/persistence/
│   │   ├── LibraryApplication.java
│   │   ├── config/
│   │   │   ├── CacheConfig.java
│   │   │   └── LibraryPersistenceProperties.java
│   │   ├── dto/
│   │   │   ├── BookDto.java
│   │   │   ├── CatalogInventoryDto.java
│   │   │   ├── LoanDto.java
│   │   │   ├── LoanMetricsDto.java
│   │   │   └── MemberDto.java
│   │   ├── entity/
│   │   │   ├── BookEntity.java
│   │   │   ├── LoanEntity.java
│   │   │   ├── LoanStatus.java
│   │   │   └── MemberEntity.java
│   │   ├── mapper/
│   │   │   └── LibraryDtoMapper.java
│   │   ├── repository/
│   │   │   ├── BookJpaRepository.java
│   │   │   ├── InventoryAggregate.java
│   │   │   ├── LoanJpaRepository.java
│   │   │   ├── LoanSummaryAggregate.java
│   │   │   └── MemberJpaRepository.java
│   │   ├── service/
│   │   │   ├── BookRecord.java
│   │   │   ├── BookSearchCriteria.java
│   │   │   ├── BookUpsertCommand.java
│   │   │   ├── LibraryCatalogFacadeService.java
│   │   │   ├── LibraryLoanService.java
│   │   │   ├── LibraryPersistenceService.java
│   │   │   ├── LibraryReadQueryExecutor.java
│   │   │   ├── LoanRecord.java
│   │   │   ├── LoanTransactionExecutor.java
│   │   │   ├── MemberRecord.java
│   │   │   └── MemberUpsertCommand.java
│   │   └── web/
│   │       ├── GlobalRequestExceptionHandler.java
│   │       ├── LibraryCatalogController.java
│   │       └── LibraryLoanController.java
│   └── resources/
│       ├── application.yml
│       └── logback-spring.xml
└── test/
    ├── java/com/library/persistence/
    │   ├── integration/LibraryEndToEndIntegrationTest.java
    │   ├── mapper/LibraryDtoMapperTest.java
    │   ├── repository/BookJpaRepositoryDataJpaTest.java
    │   └── service/
    │       ├── LibraryLoanServiceResilienceTest.java
    │       ├── LibraryPersistenceServiceDataJpaTest.java
    │       ├── LibraryPersistenceServiceResilienceTest.java
    │       └── LoanAndMemberDataJpaTest.java
    └── resources/application-test.yml
```

---

## Key Design Notes

### 1. Externalized Environment Configuration (`application.yml` & `@ConfigurationProperties`)
- **Zero hardcoded credentials or environment values in Java source**: JDBC settings (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_DRIVER_CLASS_NAME`), HikariCP pool bounds, Hibernate options, logging levels, operational limits, loan/fine policies (`LIBRARY_LOAN_*`), and Caffeine cache settings (`LIBRARY_CACHE_*`) all resolve via `${ENV_VAR:default}` in `src/main/resources/application.yml`.
- **Startup validation**: `LibraryPersistenceProperties` validates catalog, loan, and cache configuration blocks (`@Validated` + Jakarta Bean Validation) before serving traffic.

### 2. Service-Level DTO Mapping (`LibraryDtoMapper` & `com.library.persistence.dto`)
- **Zero JPA entity exposure at API boundaries**: `LibraryCatalogController` and `LibraryLoanController` return immutable records (`BookDto`, `MemberDto`, `LoanDto`, `CatalogInventoryDto`, `LoanMetricsDto`).
- **Computed read fields**: `LibraryDtoMapper` computes `checkedOutCopies`, `available`, `availabilityRatePercent`, `effectiveLoanLimit`, `overdue`, `overdueDays`, and `returnedLoans` safely from entities, records, and repository aggregates inside read-only transactions.

### 3. Controlled Caching & `@Transactional(readOnly = true)` (`CacheConfig` & `LibraryReadQueryExecutor`)
- **Read-only transactions**: `LibraryReadQueryExecutor` executes all reads inside `@Transactional(readOnly = true)` boundaries so Hibernate skips dirty-checking overhead and initializes DTO projections cleanly with `open-in-view: false`.
- **Bounded TTL Caching**: `CacheConfig` configures Caffeine caches (`booksByIsbn`, `distinctCategories`, `catalogSummary`, `membersByCode`, `loanSummary`) using externalized `ttl-seconds`, `max-entries`, and `record-stats` settings (falling back to `NoOpCacheManager` when `LIBRARY_CACHE_ENABLED=false`).
- **Negative-cache protection & write eviction**: `@Cacheable` uses `unless = "#result == null || #result.isEmpty()"` so empty lookups and error fallbacks are never cached. `LibraryCatalogFacadeService` deterministically evicts affected caches after successful book, member, borrow, return, and bulk-import mutations.

### 4. Non-Crashing Error Boundaries & SLF4J/Logback
- Upfront validation in `BookEntity`, `MemberEntity`, `LoanEntity`, `LibraryPersistenceService`, and `LibraryLoanService` rejects invalid ranges and wrong-type inputs cleanly without throwing `ClassCastException`, `NumberFormatException`, or `DateTimeParseException`.
- `GlobalRequestExceptionHandler` translates malformed JSON payloads and wrong-type query/path parameters into structured `400 Bad Request` JSON responses.
- `DataAccessException`, `PersistenceException`, and `TransactionException` failures are caught outside transaction boundaries, logged at `ERROR` via SLF4J/Logback (`logback-spring.xml`), and mapped to safe defaults (`Optional.empty()`, `Page.empty()`, `List.of()`, empty summary DTOs).

### 5. Automated Testing (`@DataJpaTest`, Unit, Resilience & `@SpringBootTest`)
- `LibraryEndToEndIntegrationTest` (`@SpringBootTest` + `MockMvc`): verifies empty-DB endpoints, full HTTP borrow/return lifecycle, DTO mapping, Caffeine cache hits and write evictions, wrong-type/malformed JSON `400` responses, and 1,500-book bulk import + paged HTTP queries.
- `BookJpaRepositoryDataJpaTest`, `LibraryPersistenceServiceDataJpaTest`, `LoanAndMemberDataJpaTest` (`@DataJpaTest`): cover empty edge cases, `FetchType.LAZY` verification, wrong-type inputs, and 2,200–3,000-row datasets.
- `LibraryPersistenceServiceResilienceTest`, `LibraryLoanServiceResilienceTest`, `LibraryDtoMapperTest`: verify `DataAccessException` SLF4J error logging, safe defaults, and mapper null-safety.

---

## Environment Setup

### Prerequisites
- **Java 17+** (JDK 17 or 21 recommended)
- **Apache Maven 3.9+**
- Optional: **PostgreSQL 15+** (defaults use in-memory H2 in PostgreSQL compatibility mode)

### Configure Environment Variables
Copy `.env.example` or export variables before running against PostgreSQL:

```bash
export DB_URL="jdbc:postgresql://localhost:5432/library_db"
export DB_USERNAME="library_user"
export DB_PASSWORD="your_strong_password"
export DB_DRIVER_CLASS_NAME="org.postgresql.Driver"
export HIBERNATE_DDL_AUTO="validate"

# Controlled Caffeine Caching
export LIBRARY_CACHE_ENABLED="true"
export LIBRARY_CACHE_TTL_SECONDS="120"
export LIBRARY_CACHE_MAX_ENTRIES="5000"
export LIBRARY_CACHE_RECORD_STATS="true"
```

---

## Running Automated Tests

```bash
mvn test
```

Runs all unit, `@DataJpaTest` slice, Mockito/Logback resilience, and `@SpringBootTest` end-to-end integration tests under the `test` profile (`src/test/resources/application-test.yml`).

---

## Running the Application

```bash
mvn spring-boot:run
```

Starts the Spring Boot service on `SERVER_PORT` (default `8080`) exposing DTO-backed endpoints:
- **Catalog (`/api/books`)**: `GET /api/books`, `GET /api/books/{isbn}`, `GET /api/books/categories`, `GET /api/books/summary`, `POST /api/books`, `POST /api/books/bulk`, `PATCH /api/books/{isbn}/copies?delta=-1`, `DELETE /api/books/{isbn}`
- **Members (`/api/members`)**: `POST /api/members`, `GET /api/members/{memberCode}`
- **Loans (`/api/loans`)**: `POST /api/loans/borrow`, `POST /api/loans/{loanId}/return`, `GET /api/loans/active`, `GET /api/loans/overdue`, `GET /api/loans/summary`
