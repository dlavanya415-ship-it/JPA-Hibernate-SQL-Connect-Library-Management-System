package com.library.persistence.service;

import com.library.persistence.entity.BookEntity;
import com.library.persistence.entity.LoanEntity;
import com.library.persistence.entity.LoanStatus;
import com.library.persistence.entity.MemberEntity;
import com.library.persistence.repository.BookJpaRepository;
import com.library.persistence.repository.LoanJpaRepository;
import com.library.persistence.repository.LoanSummaryAggregate;
import com.library.persistence.repository.MemberJpaRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@ActiveProfiles("test")
@Import({
    LibraryPersistenceService.class,
    LibraryLoanService.class,
    LoanTransactionExecutor.class
})
class LoanAndMemberDataJpaTest {

    @Autowired
    private LibraryPersistenceService bookService;

    @Autowired
    private LibraryLoanService loanService;

    @Autowired
    private BookJpaRepository bookRepository;

    @Autowired
    private MemberJpaRepository memberRepository;

    @Autowired
    private LoanJpaRepository loanRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("Associations use FetchType.LAZY and empty database returns safe loan/member defaults")
    void lazyFetchConfigAndEmptyEdgeCases() throws NoSuchFieldException {
        ManyToOne bookAssoc = LoanEntity.class.getDeclaredField("book").getAnnotation(ManyToOne.class);
        ManyToOne memberAssoc = LoanEntity.class.getDeclaredField("member").getAnnotation(ManyToOne.class);
        OneToMany memberLoans = MemberEntity.class.getDeclaredField("loans").getAnnotation(OneToMany.class);
        OneToMany bookLoans = BookEntity.class.getDeclaredField("loans").getAnnotation(OneToMany.class);

        assertThat(bookAssoc.fetch()).isEqualTo(FetchType.LAZY);
        assertThat(memberAssoc.fetch()).isEqualTo(FetchType.LAZY);
        assertThat(memberLoans.fetch()).isEqualTo(FetchType.LAZY);
        assertThat(bookLoans.fetch()).isEqualTo(FetchType.LAZY);

        assertThat(loanService.findMemberByCode(null)).isEmpty();
        assertThat(loanService.findMemberByCode("MEM-9999")).isEmpty();
        assertThat(loanService.listActiveLoans(null, null, 0, 20, null, null).isEmpty()).isTrue();
        assertThat(loanService.listOverdueLoans(LocalDate.of(2026, 5, 1), null, 0, 20, null, null).isEmpty()).isTrue();
        assertThat(loanService.returnBook(999L, LocalDate.of(2026, 5, 1))).isEmpty();

        LoanSummaryAggregate emptySummary = loanService.getLoanSummary(LocalDate.of(2026, 5, 1));
        assertThat(emptySummary).isEqualTo(LoanSummaryAggregate.empty());
        assertThat(emptySummary.totalLoans()).isZero();
        assertThat(emptySummary.totalFinesAccrued()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("Transactional borrow and return update inventory, enforce business rules, and compute capped fines")
    void transactionalBorrowReturnAndFineCalculation() {
        bookService.saveBook(new BookUpsertCommand(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java", 2018, 2, 2
        ));
        bookService.saveBook(new BookUpsertCommand(
            "978-0-13-235088-4", "Clean Code", "Robert C. Martin", "Software", 2008, 1, 0
        ));

        loanService.registerMember(new MemberUpsertCommand(
            "mem-1001", "Alice Lovelace", "ALICE@LIBRARY.ORG", true, 2
        ));
        loanService.registerMember(new MemberUpsertCommand(
            "mem-inactive", "Suspended Patron", "suspended@library.org", false, null
        ));

        LocalDate borrowDate = LocalDate.of(2026, 3, 1);

        // Inactive member and zero-copy book are rejected cleanly
        assertThat(loanService.borrowBook("978-0-13-468599-1", "MEM-INACTIVE", 14, borrowDate)).isEmpty();
        assertThat(loanService.borrowBook("978-0-13-235088-4", "MEM-1001", 14, borrowDate)).isEmpty();

        // Successful borrow decrements available copies and sets dueDate = borrowDate + 14
        Optional<LoanRecord> activeLoanOpt = loanService.borrowBook("978-0-13-468599-1", "mem-1001", null, borrowDate);
        assertThat(activeLoanOpt).isPresent();
        LoanRecord activeLoan = activeLoanOpt.get();
        assertThat(activeLoan.dueDate()).isEqualTo(LocalDate.of(2026, 3, 15));
        assertThat(activeLoan.status()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(bookService.findByIsbn("9780134685991").orElseThrow().availableCopies()).isEqualTo(1);

        // Duplicate active loan for same member + book rejected
        assertThat(loanService.borrowBook("9780134685991", "MEM-1001", 7, borrowDate)).isEmpty();

        entityManager.clear();

        // Query overdue loans as of 2026-03-20 (5 days past dueDate 2026-03-15)
        Page<LoanRecord> overduePage = loanService.listOverdueLoans(
            LocalDate.of(2026, 3, 20), "MEM-1001", 0, 10, "dueDate", "asc"
        );
        assertThat(overduePage.getTotalElements()).isEqualTo(1L);
        assertThat(overduePage.getContent().get(0).overdueDays()).isEqualTo(5L);

        // Return on 2026-03-20: 5 raw overdue days - 1 grace day (test profile) = 4 billable days * $0.50 = $2.00
        Optional<LoanRecord> returnedOpt = loanService.returnBook(activeLoan.id(), LocalDate.of(2026, 3, 20));
        assertThat(returnedOpt).isPresent();
        LoanRecord returned = returnedOpt.get();
        assertThat(returned.status()).isEqualTo(LoanStatus.RETURNED);
        assertThat(returned.fineAccrued()).isEqualByComparingTo("2.00");
        assertThat(bookService.findByIsbn("9780134685991").orElseThrow().availableCopies()).isEqualTo(2);

        // Double return is rejected cleanly
        assertThat(loanService.returnBook(activeLoan.id(), LocalDate.of(2026, 3, 21))).isEmpty();
    }

    @Test
    @DisplayName("Wrong-type and invalid inputs for members, borrows, and returns are rejected without crashing")
    void wrongTypeAndInvalidLoanInputs() {
        // Invalid member inputs
        assertThat(loanService.registerMember(null)).isEmpty();
        assertThat(loanService.registerMemberFromRawInputs("bad", "Jane", "jane@lib.org", true, 3)).isEmpty();
        assertThat(loanService.registerMemberFromRawInputs("MEM-2001", Map.of("x", 1), "jane@lib.org", true, 3)).isEmpty();
        assertThat(loanService.registerMemberFromRawInputs("MEM-2001", "Jane", "not-an-email", true, 3)).isEmpty();
        assertThat(loanService.registerMemberFromRawInputs("MEM-2001", "Jane", "jane@lib.org", "maybe", 3)).isEmpty();
        assertThat(loanService.registerMemberFromRawInputs("MEM-2001", "Jane", "jane@lib.org", true, "five")).isEmpty();

        // Register valid book & member, then test wrong-type borrow/return inputs
        bookService.saveBook(new BookUpsertCommand(
            "978-0-321-35668-0", "Java Concurrency in Practice", "Brian Goetz", "Concurrency", 2006, 3, 3
        ));
        loanService.registerMember(new MemberUpsertCommand(
            "MEM-2002", "Grace Hopper", "grace@library.org", true, 3
        ));

        assertThat(loanService.borrowBookFromRawInputs("bad-isbn", "MEM-2002", 14, "2026-04-01")).isEmpty();
        assertThat(loanService.borrowBookFromRawInputs("978-0-321-35668-0", "MEM-2002", "fourteen", "2026-04-01")).isEmpty();
        assertThat(loanService.borrowBookFromRawInputs("978-0-321-35668-0", "MEM-2002", 500, "2026-04-01")).isEmpty();
        assertThat(loanService.borrowBookFromRawInputs("978-0-321-35668-0", "MEM-2002", 14, "2026-99-99")).isEmpty();
        assertThat(loanService.borrowBookFromRawInputs("978-0-321-35668-0", "MEM-2002", 14, 12345)).isEmpty();

        LoanRecord validLoan = loanService.borrowBookFromRawInputs(
            "978-0-321-35668-0", "MEM-2002", "10", "2026-04-01"
        ).orElseThrow();

        // Wrong-type return inputs & return date before borrow date
        assertThat(loanService.returnBookFromRawInputs("not-a-long", "2026-04-05")).isEmpty();
        assertThat(loanService.returnBookFromRawInputs(12.5, "2026-04-05")).isEmpty();
        assertThat(loanService.returnBookFromRawInputs(validLoan.id(), "invalid-date")).isEmpty();
        assertThat(loanService.returnBookFromRawInputs(validLoan.id(), "2026-03-15")).isEmpty();

        // LoanEntity invariant check directly
        BookEntity book = bookRepository.findByNormalizedIsbn("9780321356680").orElseThrow();
        MemberEntity member = memberRepository.findByMemberCode("MEM-2002").orElseThrow();
        assertThatThrownBy(() -> new LoanEntity(book, member, LocalDate.of(2026, 4, 10), LocalDate.of(2026, 4, 1)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("cannot precede borrowed date");
    }

    @Test
    @DisplayName("Very large dataset (1,000 books, 500 members, 2,500 loans) paginates active and overdue JPQL queries")
    void largeDatasetActiveAndOverduePagedJpql() {
        List<BookEntity> books = new ArrayList<>(1_000);
        for (int i = 0; i < 1_000; i++) {
            String isbn = String.format("978-3-0000-%05d", i);
            books.add(new BookEntity(isbn, "Catalog Book " + i, "Author " + (i % 50), "Science", 2015, 10, 5));
        }
        bookRepository.saveAllAndFlush(books);

        List<MemberEntity> members = new ArrayList<>(500);
        for (int i = 0; i < 500; i++) {
            members.add(new MemberEntity(
                String.format("MEM-%04d", i),
                "Member Name " + i,
                String.format("member%04d@library.org", i),
                true,
                20
            ));
        }
        memberRepository.saveAllAndFlush(members);

        LocalDate referenceDate = LocalDate.of(2026, 6, 15);
        List<LoanEntity> loans = new ArrayList<>(500);
        long expectedActive = 0L;
        long expectedOverdue = 0L;
        BigDecimal expectedFines = BigDecimal.ZERO;

        for (int i = 0; i < 2_500; i++) {
            BookEntity book = books.get(i % 1_000);
            MemberEntity member = members.get(i % 500);
            LocalDate borrowed = referenceDate.minusDays(20 + (i % 25));
            LocalDate due = borrowed.plusDays(14);
            LoanEntity loan = new LoanEntity(book, member, borrowed, due);

            if (i % 4 == 0) {
                // Returned loan
                LocalDate returned = due.plusDays(3);
                BigDecimal fine = loan.markReturned(returned, 1, new BigDecimal("0.50"), new BigDecimal("50.00"));
                expectedFines = expectedFines.add(fine);
            } else {
                expectedActive++;
                if (due.isBefore(referenceDate)) {
                    expectedOverdue++;
                }
            }

            loans.add(loan);
            if (loans.size() == 500) {
                loanRepository.saveAllAndFlush(loans);
                entityManager.clear();
                loans.clear();
            }
        }
        if (!loans.isEmpty()) {
            loanRepository.saveAllAndFlush(loans);
            entityManager.clear();
        }

        LoanSummaryAggregate summary = loanService.getLoanSummary(referenceDate);
        assertThat(summary.totalLoans()).isEqualTo(2_500L);
        assertThat(summary.activeLoans()).isEqualTo(expectedActive);
        assertThat(summary.overdueLoans()).isEqualTo(expectedOverdue);
        assertThat(summary.totalFinesAccrued()).isEqualByComparingTo(expectedFines);

        Page<LoanRecord> activePage0 = loanService.listActiveLoans(null, null, 0, 100, "dueDate", "asc");
        assertThat(activePage0.getTotalElements()).isEqualTo(expectedActive);
        assertThat(activePage0.getContent()).hasSize(100);

        Page<LoanRecord> overduePage0 = loanService.listOverdueLoans(referenceDate, null, 0, 100, "dueDate", "asc");
        assertThat(overduePage0.getTotalElements()).isEqualTo(expectedOverdue);
        assertThat(overduePage0.getContent()).allSatisfy(record -> {
            assertThat(record.status()).isEqualTo(LoanStatus.ACTIVE);
            assertThat(record.overdueDays()).isPositive();
            assertThat(record.bookTitle()).startsWith("Catalog Book");
            assertThat(record.memberName()).startsWith("Member Name");
        });
    }
}
