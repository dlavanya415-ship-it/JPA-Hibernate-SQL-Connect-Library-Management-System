package com.library.persistence.service;

import com.library.persistence.config.LibraryPersistenceProperties;
import com.library.persistence.entity.BookEntity;
import com.library.persistence.entity.LoanEntity;
import com.library.persistence.entity.MemberEntity;
import com.library.persistence.repository.BookJpaRepository;
import com.library.persistence.repository.LoanJpaRepository;
import com.library.persistence.repository.MemberJpaRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Transactional core executing atomic borrow, return, and member persistence operations.
 * Isolated from {@link LibraryLoanService} so Spring {@code @Transactional} proxies roll back
 * cleanly before the outer service boundary catches and logs persistence exceptions.
 */
@Component
public class LoanTransactionExecutor {

    private final BookJpaRepository bookRepository;
    private final MemberJpaRepository memberRepository;
    private final LoanJpaRepository loanRepository;
    private final LibraryPersistenceProperties properties;

    public LoanTransactionExecutor(
        BookJpaRepository bookRepository,
        MemberJpaRepository memberRepository,
        LoanJpaRepository loanRepository,
        LibraryPersistenceProperties properties
    ) {
        this.bookRepository = bookRepository;
        this.memberRepository = memberRepository;
        this.loanRepository = loanRepository;
        this.properties = properties;
    }

    @Transactional(noRollbackFor = {IllegalArgumentException.class, IllegalStateException.class})
    public MemberRecord upsertMemberTx(MemberEntity candidate) {
        Optional<MemberEntity> existingOpt = memberRepository.findByMemberCode(candidate.getMemberCode());
        if (existingOpt.isPresent()) {
            MemberEntity existing = existingOpt.get();
            existing.setFullName(candidate.getFullName());
            existing.setEmail(candidate.getEmail());
            existing.setActive(candidate.isActive());
            existing.setMaxConcurrentLoans(candidate.getMaxConcurrentLoans());
            return MemberRecord.fromEntity(memberRepository.saveAndFlush(existing));
        }
        return MemberRecord.fromEntity(memberRepository.saveAndFlush(candidate));
    }

    @Transactional(noRollbackFor = {IllegalArgumentException.class, IllegalStateException.class})
    public LoanRecord borrowBookTx(
        String normalizedIsbn,
        String normalizedMemberCode,
        int loanDays,
        LocalDate borrowDate
    ) {
        BookEntity book = bookRepository.findByNormalizedIsbn(normalizedIsbn)
            .orElseThrow(() -> new IllegalStateException(
                "Cannot borrow: book with normalized ISBN '" + normalizedIsbn + "' does not exist."
            ));

        MemberEntity member = memberRepository.findByMemberCode(normalizedMemberCode)
            .orElseThrow(() -> new IllegalStateException(
                "Cannot borrow: member '" + normalizedMemberCode + "' does not exist."
            ));

        if (!member.isActive()) {
            throw new IllegalStateException(
                "Cannot borrow: member '" + normalizedMemberCode + "' is inactive."
            );
        }

        if (book.getAvailableCopies() <= 0) {
            throw new IllegalStateException(
                "Cannot borrow: no available copies remaining for ISBN '" + normalizedIsbn + "'."
            );
        }

        if (loanRepository.existsActiveLoanForMemberAndBook(member.getId(), book.getId())) {
            throw new IllegalStateException(
                "Cannot borrow: member '" + normalizedMemberCode + "' already holds an active loan for ISBN '"
                    + normalizedIsbn + "'."
            );
        }

        LibraryPersistenceProperties.LoanProperties loanProps = properties.getLoan();
        if (!loanProps.isAllowBorrowWithOverdue()) {
            long overdueCount = loanRepository.countOverdueLoansByMemberId(member.getId(), borrowDate);
            if (overdueCount > 0) {
                throw new IllegalStateException(
                    "Cannot borrow: member '" + normalizedMemberCode + "' has " + overdueCount + " overdue loan(s)."
                );
            }
        }

        int effectiveLimit = member.getMaxConcurrentLoans() != null
            ? member.getMaxConcurrentLoans()
            : loanProps.getMaxActiveLoansPerMember();
        long currentActiveLoans = loanRepository.countActiveLoansByMemberId(member.getId());
        if (currentActiveLoans >= effectiveLimit) {
            throw new IllegalStateException(
                "Cannot borrow: member '" + normalizedMemberCode + "' reached concurrent loan limit ("
                    + currentActiveLoans + "/" + effectiveLimit + ")."
            );
        }

        book.setAvailableCopies(book.getAvailableCopies() - 1);
        bookRepository.saveAndFlush(book);

        LocalDate dueDate = borrowDate.plusDays(loanDays);
        LoanEntity loan = new LoanEntity(book, member, borrowDate, dueDate);
        LoanEntity savedLoan = loanRepository.saveAndFlush(loan);
        return LoanRecord.fromEntity(savedLoan, borrowDate);
    }

    @Transactional(noRollbackFor = {IllegalArgumentException.class, IllegalStateException.class})
    public LoanRecord returnBookTx(Long loanId, LocalDate returnDate) {
        LoanEntity loan = loanRepository.findByIdWithAssociations(loanId)
            .orElseThrow(() -> new IllegalStateException(
                "Cannot return: loan #" + loanId + " was not found."
            ));

        LibraryPersistenceProperties.LoanProperties loanProps = properties.getLoan();
        loan.markReturned(
            returnDate,
            loanProps.getGracePeriodDays(),
            loanProps.getDailyFineAmount(),
            loanProps.getMaxFinePerLoan()
        );

        BookEntity book = loan.getBook();
        if (book.getAvailableCopies() >= book.getTotalCopies()) {
            throw new IllegalStateException(
                "Cannot return loan #" + loanId + ": availableCopies (" + book.getAvailableCopies()
                    + ") already equals totalCopies (" + book.getTotalCopies() + ")."
            );
        }
        book.setAvailableCopies(book.getAvailableCopies() + 1);

        bookRepository.saveAndFlush(book);
        LoanEntity savedLoan = loanRepository.saveAndFlush(loan);
        return LoanRecord.fromEntity(savedLoan, returnDate);
    }
}
