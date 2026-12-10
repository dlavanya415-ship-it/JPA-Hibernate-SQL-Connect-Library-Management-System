package com.library.persistence.web;

import com.library.persistence.dto.BookDto;
import com.library.persistence.dto.CatalogInventoryDto;
import com.library.persistence.service.BookSearchCriteria;
import com.library.persistence.service.BookUpsertCommand;
import com.library.persistence.service.LibraryCatalogFacadeService;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Thin REST controller delegating catalog operations to {@link LibraryCatalogFacadeService}
 * and returning service-layer DTOs without exposing JPA entities.
 */
@RestController
@RequestMapping("/api/books")
public class LibraryCatalogController {

    private final LibraryCatalogFacadeService facadeService;

    public LibraryCatalogController(LibraryCatalogFacadeService facadeService) {
        this.facadeService = facadeService;
    }

    @GetMapping
    public Page<BookDto> searchBooks(
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String category,
        @RequestParam(required = false) Integer minYear,
        @RequestParam(required = false) Integer maxYear,
        @RequestParam(defaultValue = "false") boolean onlyAvailable,
        @RequestParam(required = false) Integer page,
        @RequestParam(required = false) Integer size,
        @RequestParam(defaultValue = "title") String sortBy,
        @RequestParam(defaultValue = "asc") String sortDir
    ) {
        return facadeService.searchBooks(
            new BookSearchCriteria(keyword, category, minYear, maxYear, onlyAvailable),
            page,
            size,
            sortBy,
            sortDir
        );
    }

    @GetMapping("/{isbn}")
    public ResponseEntity<BookDto> findByIsbn(@PathVariable String isbn) {
        return facadeService.findBookByIsbn(isbn)
            .map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/categories")
    public List<String> listCategories() {
        return facadeService.listDistinctCategories();
    }

    @GetMapping("/summary")
    public CatalogInventoryDto getInventorySummary(@RequestParam(required = false) String category) {
        return facadeService.getCatalogInventory(category);
    }

    @PostMapping
    public ResponseEntity<?> upsertBook(@RequestBody(required = false) Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Book payload must not be empty."));
        }
        return facadeService.saveBookFromRawInputs(
                payload.get("isbn"),
                payload.get("title"),
                payload.get("author"),
                payload.get("category"),
                payload.get("publicationYear"),
                payload.get("totalCopies"),
                payload.get("availableCopies")
            )
            .<ResponseEntity<?>>map(saved -> ResponseEntity.status(HttpStatus.CREATED).body(saved))
            .orElseGet(() -> ResponseEntity.badRequest().body(
                Map.of("error", "Invalid or unprocessable book data. Check logs for validation details.")
            ));
    }

    @PostMapping("/bulk")
    public ResponseEntity<?> bulkImportBooks(@RequestBody(required = false) List<Map<String, Object>> payloads) {
        if (payloads == null || payloads.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Bulk payload list must not be empty."));
        }
        List<BookUpsertCommand> commands = new ArrayList<>(payloads.size());
        for (Map<String, Object> row : payloads) {
            if (row == null) {
                commands.add(null);
                continue;
            }
            commands.add(new BookUpsertCommand(
                asStringOrNull(row.get("isbn")),
                asStringOrNull(row.get("title")),
                asStringOrNull(row.get("author")),
                asStringOrNull(row.get("category")),
                asIntOrNull(row.get("publicationYear")),
                asIntOrNull(row.get("totalCopies")),
                asIntOrNull(row.get("availableCopies"))
            ));
        }
        int persisted = facadeService.saveAllBooksInBatches(commands);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
            "requested", payloads.size(),
            "persisted", persisted
        ));
    }

    @PatchMapping("/{isbn}/copies")
    public ResponseEntity<BookDto> adjustCopies(
        @PathVariable String isbn,
        @RequestParam int delta
    ) {
        return facadeService.adjustAvailableCopies(isbn, delta)
            .map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.badRequest().build());
    }

    @DeleteMapping("/{isbn}")
    public ResponseEntity<Void> deleteBook(@PathVariable String isbn) {
        return facadeService.deleteBookByIsbn(isbn)
            ? ResponseEntity.noContent().build()
            : ResponseEntity.notFound().build();
    }

    private static String asStringOrNull(Object raw) {
        return raw instanceof String s ? s : null;
    }

    private static Integer asIntOrNull(Object raw) {
        if (raw instanceof Integer i) {
            return i;
        }
        if (raw instanceof Long l && l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
            return l.intValue();
        }
        if (raw instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }
}
