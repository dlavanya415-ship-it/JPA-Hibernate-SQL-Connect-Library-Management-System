package com.library.persistence.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.library.persistence.config.CacheConfig;
import com.library.persistence.repository.BookJpaRepository;
import com.library.persistence.repository.LoanJpaRepository;
import com.library.persistence.repository.MemberJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LibraryEndToEndIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private LoanJpaRepository loanRepository;

    @Autowired
    private BookJpaRepository bookRepository;

    @Autowired
    private MemberJpaRepository memberRepository;

    @BeforeEach
    void cleanDatabaseAndCaches() {
        loanRepository.deleteAllInBatch();
        bookRepository.deleteAllInBatch();
        memberRepository.deleteAllInBatch();
        for (String name : CacheConfig.ALL_CACHE_NAMES) {
            Cache cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        }
    }

    @Test
    @DisplayName("Empty database HTTP endpoints return safe empty DTO payloads without errors")
    void emptyDatabaseEndpoints() throws Exception {
        mockMvc.perform(get("/api/books"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0))
            .andExpect(jsonPath("$.content").isEmpty());

        mockMvc.perform(get("/api/books/categories"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$").isEmpty());

        mockMvc.perform(get("/api/books/summary"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.distinctTitles").value(0))
            .andExpect(jsonPath("$.totalCopies").value(0))
            .andExpect(jsonPath("$.availabilityRatePercent").value(0.0));

        mockMvc.perform(get("/api/books/9780134685991"))
            .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/members/MEM-0000"))
            .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/loans/active"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/loans/overdue").param("asOfDate", "2026-05-01"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/loans/summary").param("asOfDate", "2026-05-01"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalLoans").value(0))
            .andExpect(jsonPath("$.totalFinesAccrued").value(0));
    }

    @Test
    @DisplayName("End-to-end HTTP lifecycle verifies DTO mapping, Caffeine cache hits, and write eviction")
    void endToEndLifecycleAndCacheEviction() throws Exception {
        // 1. Create book via HTTP POST
        mockMvc.perform(post("/api/books")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "isbn", "978-0-13-468599-1",
                    "title", "Effective Java",
                    "author", "Joshua Bloch",
                    "category", "Java",
                    "publicationYear", 2018,
                    "totalCopies", 4,
                    "availableCopies", 4
                ))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.isbnNormalized").value("9780134685991"))
            .andExpect(jsonPath("$.checkedOutCopies").value(0))
            .andExpect(jsonPath("$.available").value(true));

        CaffeineCache bookCache = (CaffeineCache) Objects.requireNonNull(
            cacheManager.getCache(CacheConfig.CACHE_BOOKS_BY_ISBN)
        );
        CacheStats statsBefore = bookCache.getNativeCache().stats();

        // 2. First GET populates cache (miss), second GET serves from cache (hit)
        mockMvc.perform(get("/api/books/978-0-13-468599-1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.availableCopies").value(4));

        mockMvc.perform(get("/api/books/9780134685991"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.availableCopies").value(4));

        CacheStats statsAfterRead = bookCache.getNativeCache().stats();
        assertThat(statsAfterRead.hitCount() - statsBefore.hitCount()).isGreaterThanOrEqualTo(1L);

        // 3. Register member & borrow book -> must evict cached BookDto and CatalogInventoryDto
        mockMvc.perform(post("/api/members")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "memberCode", "mem-1001",
                    "fullName", "Ada Lovelace",
                    "email", "ada@library.org",
                    "active", true,
                    "maxConcurrentLoans", 3
                ))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.memberCode").value("MEM-1001"))
            .andExpect(jsonPath("$.effectiveLoanLimit").value(3));

        MvcResult borrowResult = mockMvc.perform(post("/api/loans/borrow")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "isbn", "978-0-13-468599-1",
                    "memberCode", "MEM-1001",
                    "loanDays", 14,
                    "borrowDate", "2026-04-01"
                ))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.dueDate").value("2026-04-15"))
            .andReturn();

        JsonNode loanJson = objectMapper.readTree(borrowResult.getResponse().getContentAsString());
        long loanId = loanJson.get("id").asLong();

        // 4. Subsequent GET /api/books/{isbn} must reflect 3 available copies (not stale 4)
        mockMvc.perform(get("/api/books/9780134685991"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.availableCopies").value(3))
            .andExpect(jsonPath("$.checkedOutCopies").value(1));

        // 5. Overdue loan query as of 2026-04-20
        mockMvc.perform(get("/api/loans/overdue").param("asOfDate", "2026-04-20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].overdue").value(true))
            .andExpect(jsonPath("$.content[0].overdueDays").value(5));

        // 6. Return book -> restores 4 available copies and accrues $2.00 fine (5 overdue - 1 grace = 4 * $0.50)
        mockMvc.perform(post("/api/loans/{id}/return", loanId)
                .param("returnDate", "2026-04-20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("RETURNED"))
            .andExpect(jsonPath("$.fineAccrued").value(2.0));

        mockMvc.perform(get("/api/books/9780134685991"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.availableCopies").value(4));

        mockMvc.perform(get("/api/loans/summary").param("asOfDate", "2026-04-20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalLoans").value(1))
            .andExpect(jsonPath("$.returnedLoans").value(1))
            .andExpect(jsonPath("$.totalFinesAccrued").value(2.0));
    }

    @Test
    @DisplayName("Wrong-type JSON payloads, malformed syntax, and unsafe query params return safe 400/200 without 500s")
    void wrongTypeAndMalformedHttpRequests() throws Exception {
        // Malformed JSON syntax
        mockMvc.perform(post("/api/books")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{broken-json"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").exists());

        // Wrong-type book fields
        mockMvc.perform(post("/api/books")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "isbn", "978-0-13-468599-1",
                    "title", "Effective Java",
                    "author", "Joshua Bloch",
                    "category", "Java",
                    "publicationYear", "twenty-eighteen",
                    "totalCopies", 5,
                    "availableCopies", 3
                ))))
            .andExpect(status().isBadRequest());

        // Wrong-type member maxConcurrentLoans
        mockMvc.perform(post("/api/members")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "memberCode", "MEM-9999",
                    "fullName", "Bad Type",
                    "email", "badtype@lib.org",
                    "maxConcurrentLoans", "five"
                ))))
            .andExpect(status().isBadRequest());

        // Non-numeric loanId and bad borrow date
        mockMvc.perform(post("/api/loans/not-a-number/return"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/loans/borrow")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "isbn", "978-0-13-468599-1",
                    "memberCode", "MEM-1001",
                    "loanDays", "fourteen",
                    "borrowDate", "2026-99-99"
                ))))
            .andExpect(status().isBadRequest());

        // Wrong-type query param on PATCH copies
        mockMvc.perform(patch("/api/books/9780134685991/copies").param("delta", "abc"))
            .andExpect(status().isBadRequest());

        // Negative page, oversized page size, and unsafe sort column clamp safely
        mockMvc.perform(get("/api/books")
                .param("page", "-5")
                .param("size", "99999")
                .param("sortBy", "title; DROP TABLE books--"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.number").value(0))
            .andExpect(jsonPath("$.size").value(200));
    }

    @Test
    @DisplayName("Large dataset (1,500 books) end-to-end bulk import, paged search, and cached summary")
    void largeDatasetHttpBulkAndPagedSearch() throws Exception {
        List<Map<String, Object>> payloads = new ArrayList<>(1_500);
        List<String> categories = List.of("Algorithms", "Architecture", "Databases", "Security", "Systems");

        for (int i = 0; i < 1_500; i++) {
            payloads.add(Map.of(
                "isbn", String.format("978-4-%04d-%05d", i / 1000, i),
                "title", String.format("Enterprise Volume %04d", i),
                "author", String.format("Author %03d", i % 50),
                "category", categories.get(i % categories.size()),
                "publicationYear", 1980 + (i % 45),
                "totalCopies", 5,
                "availableCopies", 3
            ));
        }

        mockMvc.perform(post("/api/books/bulk")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(payloads)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.requested").value(1500))
            .andExpect(jsonPath("$.persisted").value(1500));

        mockMvc.perform(get("/api/books")
                .param("page", "14")
                .param("size", "50")
                .param("sortBy", "title")
                .param("sortDir", "asc"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1500))
            .andExpect(jsonPath("$.totalPages").value(30))
            .andExpect(jsonPath("$.content.length()").value(50));

        mockMvc.perform(get("/api/books/summary"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.distinctTitles").value(1500))
            .andExpect(jsonPath("$.totalCopies").value(7500))
            .andExpect(jsonPath("$.availableCopies").value(4500))
            .andExpect(jsonPath("$.checkedOutCopies").value(3000))
            .andExpect(jsonPath("$.availabilityRatePercent").value(60.0));

        mockMvc.perform(get("/api/books/categories"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(5));
    }
}
