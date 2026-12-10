package com.library.persistence.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.library.persistence.config.LibraryPersistenceProperties;
import com.library.persistence.repository.LoanJpaRepository;
import com.library.persistence.repository.LoanSummaryAggregate;
import com.library.persistence.repository.MemberJpaRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Page;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LibraryLoanServiceResilienceTest {

    @Mock
    private MemberJpaRepository memberRepository;

    @Mock
    private LoanJpaRepository loanRepository;

    @Mock
    private LoanTransactionExecutor txExecutor;

    private LibraryLoanService loanService;
    private ListAppender<ILoggingEvent> logAppender;
    private Logger serviceLogger;

    @BeforeEach
    void setUp() {
        LibraryPersistenceProperties props = new LibraryPersistenceProperties();
        loanService = new LibraryLoanService(memberRepository, loanRepository, txExecutor, props);

        serviceLogger = (Logger) LoggerFactory.getLogger(LibraryLoanService.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        serviceLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        serviceLogger.detachAppender(logAppender);
    }

    @Test
    @DisplayName("DataAccessException failures in loan/member flows log SLF4J ERROR and return safe defaults")
    void dataAccessExceptionsReturnSafeDefaultsAndLogErrors() {
        DataAccessResourceFailureException dbDown =
            new DataAccessResourceFailureException("Simulated database outage");

        when(txExecutor.upsertMemberTx(any())).thenThrow(dbDown);
        when(memberRepository.findByMemberCode(anyString())).thenThrow(dbDown);
        when(txExecutor.borrowBookTx(anyString(), anyString(), anyInt(), any())).thenThrow(dbDown);
        when(txExecutor.returnBookTx(anyLong(), any())).thenThrow(dbDown);
        when(loanRepository.findActiveLoans(any(), any(), any())).thenThrow(dbDown);
        when(loanRepository.findOverdueLoans(any(), any(), any())).thenThrow(dbDown);
        when(loanRepository.aggregateLoanSummary(any())).thenThrow(dbDown);

        assertThat(loanService.registerMember(new MemberUpsertCommand(
            "MEM-3001", "Ada Lovelace", "ada@library.org", true, 5
        ))).isEmpty();
        assertThat(loanService.findMemberByCode("MEM-3001")).isEmpty();
        assertThat(loanService.borrowBook("978-0-13-468599-1", "MEM-3001", 14, LocalDate.of(2026, 5, 1))).isEmpty();
        assertThat(loanService.returnBook(1L, LocalDate.of(2026, 5, 10))).isEmpty();

        Page<LoanRecord> active = loanService.listActiveLoans(null, null, 0, 20, "dueDate", "asc");
        assertThat(active.isEmpty()).isTrue();

        Page<LoanRecord> overdue = loanService.listOverdueLoans(LocalDate.of(2026, 5, 10), null, 0, 20, "dueDate", "asc");
        assertThat(overdue.isEmpty()).isTrue();

        assertThat(loanService.getLoanSummary(LocalDate.of(2026, 5, 10))).isEqualTo(LoanSummaryAggregate.empty());

        long errorLogs = logAppender.list.stream()
            .filter(event -> event.getLevel() == Level.ERROR)
            .count();
        assertThat(errorLogs).isEqualTo(7L);
    }
}
