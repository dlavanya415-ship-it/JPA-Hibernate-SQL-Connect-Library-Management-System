package com.library.persistence.mapper;

import com.library.persistence.config.LibraryPersistenceProperties;
import com.library.persistence.dto.BookDto;
import com.library.persistence.dto.CatalogInventoryDto;
import com.library.persistence.dto.LoanDto;
import com.library.persistence.dto.LoanMetricsDto;
import com.library.persistence.dto.MemberDto;
import com.library.persistence.entity.BookEntity;
import com.library.persistence.entity.LoanEntity;
import com.library.persistence.entity.LoanStatus;
import com.library.persistence.entity.MemberEntity;
import com.library.persistence.repository.InventoryAggregate;
import com.library.persistence.repository.LoanSummaryAggregate;
import com.library.persistence.service.BookRecord;
import com.library.persistence.service.LoanRecord;
import com.library.persistence.service.MemberRecord;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * Stateless service-layer mapper converting JPA entities, repository projections,
 * and internal records into immutable API/service DTOs without exposing persistence proxies.
 */
@Component
public class LibraryDtoMapper {

    private final LibraryPersistenceProperties properties;

    public LibraryDtoMapper(LibraryPersistenceProperties properties) {
        this.properties = properties;
    }

    public BookDto toBookDto(BookEntity entity) {
        if (entity == null) {
            return null;
        }
        int total = entity.getTotalCopies() != null ? entity.getTotalCopies() : 0;
        int avail = entity.getAvailableCopies() != null ? entity.getAvailableCopies() : 0;
        int checkedOut = Math.max(0, total - avail);
        return new BookDto(
            entity.getId(),
            entity.getIsbnRaw(),
            entity.getIsbnNormalized(),
            entity.getTitle(),
            entity.getAuthor(),
            entity.getCategory(),
            entity.getPublicationYear() != null ? entity.getPublicationYear() : 0,
            total,
            avail,
            checkedOut,
            avail > 0,
            entity.getCreatedAt(),
            entity.getUpdatedAt()
        );
    }

    public BookDto toBookDto(BookRecord record) {
        if (record == null) {
            return null;
        }
        int checkedOut = Math.max(0, record.totalCopies() - record.availableCopies());
        return new BookDto(
            record.id(),
            record.isbnRaw(),
            record.isbnNormalized(),
            record.title(),
            record.author(),
            record.category(),
            record.publicationYear(),
            record.totalCopies(),
            record.availableCopies(),
            checkedOut,
            record.availableCopies() > 0,
            record.createdAt(),
            record.updatedAt()
        );
    }

    public MemberDto toMemberDto(MemberEntity entity) {
        if (entity == null) {
            return null;
        }
        int defaultLimit = properties.getLoan().getMaxActiveLoansPerMember();
        int effectiveLimit = entity.getMaxConcurrentLoans() != null
            ? entity.getMaxConcurrentLoans()
            : defaultLimit;
        return new MemberDto(
            entity.getId(),
            entity.getMemberCode(),
            entity.getFullName(),
            entity.getEmail(),
            entity.isActive(),
            effectiveLimit,
            entity.getMaxConcurrentLoans(),
            entity.getCreatedAt(),
            entity.getUpdatedAt()
        );
    }

    public MemberDto toMemberDto(MemberRecord record) {
        if (record == null) {
            return null;
        }
        int defaultLimit = properties.getLoan().getMaxActiveLoansPerMember();
        int effectiveLimit = record.maxConcurrentLoans() != null
            ? record.maxConcurrentLoans()
            : defaultLimit;
        return new MemberDto(
            record.id(),
            record.memberCode(),
            record.fullName(),
            record.email(),
            record.active(),
            effectiveLimit,
            record.maxConcurrentLoans(),
            record.createdAt(),
            record.updatedAt()
        );
    }

    public LoanDto toLoanDto(LoanEntity entity, LocalDate asOfDate) {
        if (entity == null) {
            return null;
        }
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        long overdueDays = entity.computeOverdueDays(effectiveDate);
        boolean overdue = entity.getStatus() == LoanStatus.ACTIVE && overdueDays > 0;
        BigDecimal fine = entity.getFineAccrued() != null
            ? entity.getFineAccrued().setScale(2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        return new LoanDto(
            entity.getId(),
            entity.getBook().getIsbnNormalized(),
            entity.getBook().getTitle(),
            entity.getMember().getMemberCode(),
            entity.getMember().getFullName(),
            entity.getBorrowedDate(),
            entity.getDueDate(),
            entity.getReturnedDate(),
            entity.getStatus(),
            overdue,
            overdueDays,
            fine,
            entity.getCreatedAt(),
            entity.getUpdatedAt()
        );
    }

    public LoanDto toLoanDto(LoanRecord record) {
        if (record == null) {
            return null;
        }
        boolean overdue = record.status() == LoanStatus.ACTIVE && record.overdueDays() > 0;
        BigDecimal fine = record.fineAccrued() != null
            ? record.fineAccrued().setScale(2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        return new LoanDto(
            record.id(),
            record.isbnNormalized(),
            record.bookTitle(),
            record.memberCode(),
            record.memberName(),
            record.borrowedDate(),
            record.dueDate(),
            record.returnedDate(),
            record.status(),
            overdue,
            record.overdueDays(),
            fine,
            record.createdAt(),
            record.updatedAt()
        );
    }

    public CatalogInventoryDto toCatalogInventoryDto(String categoryFilter, InventoryAggregate aggregate) {
        if (aggregate == null || aggregate.totalCopies() == 0L) {
            return CatalogInventoryDto.empty(categoryFilter);
        }
        long checkedOut = aggregate.checkedOutCopies();
        double rate = Math.round(((double) aggregate.availableCopies() / (double) aggregate.totalCopies()) * 10_000.0) / 100.0;
        return new CatalogInventoryDto(
            categoryFilter,
            aggregate.distinctTitles(),
            aggregate.totalCopies(),
            aggregate.availableCopies(),
            checkedOut,
            rate
        );
    }

    public LoanMetricsDto toLoanMetricsDto(LocalDate asOfDate, LoanSummaryAggregate summary) {
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        if (summary == null) {
            return LoanMetricsDto.empty(effectiveDate);
        }
        long returned = Math.max(0L, summary.totalLoans() - summary.activeLoans());
        return new LoanMetricsDto(
            effectiveDate,
            summary.totalLoans(),
            summary.activeLoans(),
            summary.overdueLoans(),
            returned,
            summary.totalFinesAccrued()
        );
    }
}
