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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class LibraryDtoMapperTest {

    private final LibraryPersistenceProperties properties = new LibraryPersistenceProperties();
    private final LibraryDtoMapper mapper = new LibraryDtoMapper(properties);

    @Test
    @DisplayName("Null inputs map safely without throwing NullPointerException")
    void nullSafety() {
        assertThat(mapper.toBookDto((BookEntity) null)).isNull();
        assertThat(mapper.toMemberDto((MemberEntity) null)).isNull();
        assertThat(mapper.toLoanDto((LoanEntity) null, LocalDate.now())).isNull();

        CatalogInventoryDto zeroInventory = mapper.toCatalogInventoryDto("Science", InventoryAggregate.empty());
        assertThat(zeroInventory.availabilityRatePercent()).isZero();
        assertThat(zeroInventory.checkedOutCopies()).isZero();

        LoanMetricsDto emptyMetrics = mapper.toLoanMetricsDto(LocalDate.of(2026, 5, 1), null);
        assertThat(emptyMetrics.totalLoans()).isZero();
        assertThat(emptyMetrics.totalFinesAccrued()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("Entities and aggregates map accurately with computed availability and overdue flags")
    void entityAndAggregateMapping() {
        BookEntity book = new BookEntity(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java", 2018, 10, 4
        );
        BookDto bookDto = mapper.toBookDto(book);
        assertThat(bookDto.isbnNormalized()).isEqualTo("9780134685991");
        assertThat(bookDto.checkedOutCopies()).isEqualTo(6);
        assertThat(bookDto.available()).isTrue();

        MemberEntity member = new MemberEntity("mem-1", "Ada Lovelace", "ADA@LIB.ORG", true, null);
        MemberDto memberDto = mapper.toMemberDto(member);
        assertThat(memberDto.effectiveLoanLimit()).isEqualTo(properties.getLoan().getMaxActiveLoansPerMember());

        LoanEntity loan = new LoanEntity(book, member, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 15));
        LoanDto overdueDto = mapper.toLoanDto(loan, LocalDate.of(2026, 4, 20));
        assertThat(overdueDto.status()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(overdueDto.overdue()).isTrue();
        assertThat(overdueDto.overdueDays()).isEqualTo(5L);

        CatalogInventoryDto inventoryDto = mapper.toCatalogInventoryDto(
            null, new InventoryAggregate(2L, 10L, 4L)
        );
        assertThat(inventoryDto.checkedOutCopies()).isEqualTo(6L);
        assertThat(inventoryDto.availabilityRatePercent()).isEqualTo(40.0);

        LoanMetricsDto metricsDto = mapper.toLoanMetricsDto(
            LocalDate.of(2026, 4, 20),
            new LoanSummaryAggregate(10L, 4L, 1L, new BigDecimal("7.50"))
        );
        assertThat(metricsDto.returnedLoans()).isEqualTo(6L);
        assertThat(metricsDto.totalFinesAccrued()).isEqualByComparingTo("7.50");
    }
}
