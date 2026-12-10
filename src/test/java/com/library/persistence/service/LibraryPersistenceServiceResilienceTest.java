package com.library.persistence.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.library.persistence.config.LibraryPersistenceProperties;
import com.library.persistence.repository.BookJpaRepository;
import com.library.persistence.repository.InventoryAggregate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Page;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LibraryPersistenceServiceResilienceTest {

    @Mock
    private BookJpaRepository repository;

    @Mock
    private ObjectProvider<PlatformTransactionManager> txManagerProvider;

    private LibraryPersistenceService service;
    private ListAppender<ILoggingEvent> logAppender;
    private Logger serviceLogger;

    @BeforeEach
    void setUp() {
        when(txManagerProvider.getIfAvailable()).thenReturn(null);
        LibraryPersistenceProperties props = new LibraryPersistenceProperties();
        service = new LibraryPersistenceService(repository, props, txManagerProvider);

        serviceLogger = (Logger) LoggerFactory.getLogger(LibraryPersistenceService.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        serviceLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        serviceLogger.detachAppender(logAppender);
    }

    @Test
    @DisplayName("DataAccessException failures are caught, logged at ERROR via SLF4J/Logback, and return safe defaults")
    void dataAccessExceptionsReturnSafeDefaultsAndLogErrors() {
        DataAccessResourceFailureException dbDown =
            new DataAccessResourceFailureException("Connection pool exhausted");

        when(repository.findByNormalizedIsbn(anyString())).thenThrow(dbDown);
        when(repository.searchCatalog(any(), any(), any(), any(), anyBoolean(), any())).thenThrow(dbDown);
        when(repository.findDistinctCategories()).thenThrow(dbDown);
        when(repository.aggregateInventoryByCategory(any())).thenThrow(dbDown);
        when(repository.deleteByNormalizedIsbn(anyString())).thenThrow(dbDown);
        when(repository.saveAllAndFlush(any())).thenThrow(dbDown);

        assertThat(service.saveBook(new BookUpsertCommand(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java", 2018, 5, 5
        ))).isEmpty();

        assertThat(service.findByIsbn("978-0-13-468599-1")).isEmpty();

        Page<BookRecord> page = service.searchBooks(BookSearchCriteria.empty(), 0, 20, "title", "asc");
        assertThat(page.isEmpty()).isTrue();

        assertThat(service.listDistinctCategories()).isEmpty();
        assertThat(service.getInventorySummary("Java")).isEqualTo(InventoryAggregate.empty());
        assertThat(service.adjustAvailableCopies("978-0-13-468599-1", -1)).isEmpty();
        assertThat(service.deleteByIsbn("978-0-13-468599-1")).isFalse();
        assertThat(service.saveAllInBatches(List.of(new BookUpsertCommand(
            "978-0-13-468599-1", "Effective Java", "Joshua Bloch", "Java", 2018, 5, 5
        )))).isZero();

        long errorLogs = logAppender.list.stream()
            .filter(event -> event.getLevel() == Level.ERROR)
            .count();
        assertThat(errorLogs).isGreaterThanOrEqualTo(8L);
    }
}
