package com.library.persistence.web;

import com.library.persistence.dto.LoanDto;
import com.library.persistence.dto.LoanMetricsDto;
import com.library.persistence.dto.MemberDto;
import com.library.persistence.service.LibraryCatalogFacadeService;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

/**
 * Thin REST controller delegating member and loan workflows to {@link LibraryCatalogFacadeService}
 * and returning immutable DTOs.
 */
@RestController
@RequestMapping("/api")
public class LibraryLoanController {

    private final LibraryCatalogFacadeService facadeService;

    public LibraryLoanController(LibraryCatalogFacadeService facadeService) {
        this.facadeService = facadeService;
    }

    @PostMapping("/members")
    public ResponseEntity<?> registerMember(@RequestBody(required = false) Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Member payload must not be empty."));
        }
        return facadeService.registerMemberFromRawInputs(
                payload.get("memberCode"),
                payload.get("fullName"),
                payload.get("email"),
                payload.get("active"),
                payload.get("maxConcurrentLoans")
            )
            .<ResponseEntity<?>>map(saved -> ResponseEntity.status(HttpStatus.CREATED).body(saved))
            .orElseGet(() -> ResponseEntity.badRequest().body(
                Map.of("error", "Invalid member data. Check logs for validation details.")
            ));
    }

    @GetMapping("/members/{memberCode}")
    public ResponseEntity<MemberDto> findMember(@PathVariable String memberCode) {
        return facadeService.findMemberByCode(memberCode)
            .map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/loans/borrow")
    public ResponseEntity<?> borrowBook(@RequestBody(required = false) Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Borrow payload must not be empty."));
        }
        return facadeService.borrowBookFromRawInputs(
                payload.get("isbn"),
                payload.get("memberCode"),
                payload.get("loanDays"),
                payload.get("borrowDate")
            )
            .<ResponseEntity<?>>map(loan -> ResponseEntity.status(HttpStatus.CREATED).body(loan))
            .orElseGet(() -> ResponseEntity.badRequest().body(
                Map.of("error", "Borrow request rejected. Check availability, member status, or input types.")
            ));
    }

    @PostMapping("/loans/{loanId}/return")
    public ResponseEntity<?> returnBook(
        @PathVariable String loanId,
        @RequestParam(required = false) String returnDate
    ) {
        return facadeService.returnBookFromRawInputs(loanId, returnDate)
            .<ResponseEntity<?>>map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.badRequest().body(
                Map.of("error", "Return request rejected. Check loanId, loan state, or returnDate format.")
            ));
    }

    @GetMapping("/loans/active")
    public Page<LoanDto> listActiveLoans(
        @RequestParam(required = false) String memberCode,
        @RequestParam(required = false) String isbn,
        @RequestParam(required = false) Integer page,
        @RequestParam(required = false) Integer size,
        @RequestParam(defaultValue = "dueDate") String sortBy,
        @RequestParam(defaultValue = "asc") String sortDir
    ) {
        return facadeService.listActiveLoans(memberCode, isbn, page, size, sortBy, sortDir);
    }

    @GetMapping("/loans/overdue")
    public Page<LoanDto> listOverdueLoans(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOfDate,
        @RequestParam(required = false) String memberCode,
        @RequestParam(required = false) Integer page,
        @RequestParam(required = false) Integer size,
        @RequestParam(defaultValue = "dueDate") String sortBy,
        @RequestParam(defaultValue = "asc") String sortDir
    ) {
        return facadeService.listOverdueLoans(asOfDate, memberCode, page, size, sortBy, sortDir);
    }

    @GetMapping("/loans/summary")
    public LoanMetricsDto getLoanSummary(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOfDate
    ) {
        return facadeService.getLoanMetrics(asOfDate);
    }
}
