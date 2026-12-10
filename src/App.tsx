import { useMemo, useState } from 'react';
import {
  AlertTriangle,
  Check,
  Copy,
  Database,
  Play,
  RotateCcw,
  Search,
  ShieldAlert,
  Trash2,
} from 'lucide-react';

type ActiveSection = 'sandbox' | 'loans' | 'jpql' | 'config' | 'tests';

interface BookRow {
  id: number;
  isbnRaw: string;
  isbnNormalized: string;
  title: string;
  author: string;
  category: string;
  publicationYear: number;
  totalCopies: number;
  availableCopies: number;
}

interface MemberRow {
  id: number;
  memberCode: string;
  fullName: string;
  email: string;
  active: boolean;
  maxConcurrentLoans: number | null;
}

interface LoanRow {
  id: number;
  isbnNormalized: string;
  bookTitle: string;
  memberCode: string;
  memberName: string;
  borrowedDate: string;
  dueDate: string;
  returnedDate: string | null;
  status: 'ACTIVE' | 'RETURNED';
  fineAccrued: number;
}

interface LogEntry {
  id: number;
  timestamp: string;
  level: 'INFO' | 'WARN' | 'ERROR';
  logger: string;
  message: string;
}

const DEFAULT_MIN_YEAR = 1450;
const DEFAULT_MAX_YEAR = 2100;
const DEFAULT_MAX_COPIES = 100000;
const MAX_PAGE_SIZE = 200;

const LOAN_POLICY = {
  defaultLoanDays: 14,
  maxLoanDays: 90,
  maxActiveLoansPerMember: 5,
  dailyFineAmount: 0.5,
  maxFinePerLoan: 50.0,
  gracePeriodDays: 0,
  allowBorrowWithOverdue: false,
};

const INITIAL_BOOKS: BookRow[] = [
  {
    id: 1,
    isbnRaw: '978-0-13-468599-1',
    isbnNormalized: '9780134685991',
    title: 'Effective Java',
    author: 'Joshua Bloch',
    category: 'Software Engineering',
    publicationYear: 2018,
    totalCopies: 8,
    availableCopies: 4,
  },
  {
    id: 2,
    isbnRaw: '978-0-13-235088-4',
    isbnNormalized: '9780132350884',
    title: 'Clean Code',
    author: 'Robert C. Martin',
    category: 'Software Engineering',
    publicationYear: 2008,
    totalCopies: 6,
    availableCopies: 2,
  },
  {
    id: 3,
    isbnRaw: '0-201-63361-x',
    isbnNormalized: '020163361X',
    title: 'Design Patterns',
    author: 'Erich Gamma',
    category: 'Architecture',
    publicationYear: 1994,
    totalCopies: 4,
    availableCopies: 0,
  },
  {
    id: 4,
    isbnRaw: '978-1-449-37332-0',
    isbnNormalized: '9781449373320',
    title: 'Designing Data-Intensive Applications',
    author: 'Martin Kleppmann',
    category: 'Databases',
    publicationYear: 2017,
    totalCopies: 10,
    availableCopies: 6,
  },
  {
    id: 5,
    isbnRaw: '978-0-262-03384-8',
    isbnNormalized: '9780262033848',
    title: 'Introduction to Algorithms',
    author: 'Thomas H. Cormen',
    category: 'Algorithms',
    publicationYear: 2009,
    totalCopies: 5,
    availableCopies: 4,
  },
];

const INITIAL_MEMBERS: MemberRow[] = [
  {
    id: 1,
    memberCode: 'MEM-1001',
    fullName: 'Ada Lovelace',
    email: 'ada@library.org',
    active: true,
    maxConcurrentLoans: 5,
  },
  {
    id: 2,
    memberCode: 'MEM-1002',
    fullName: 'Grace Hopper',
    email: 'grace@library.org',
    active: true,
    maxConcurrentLoans: 3,
  },
  {
    id: 3,
    memberCode: 'MEM-1003',
    fullName: 'Suspended Patron',
    email: 'suspended@library.org',
    active: false,
    maxConcurrentLoans: null,
  },
];

const INITIAL_LOANS: LoanRow[] = [
  {
    id: 1,
    isbnNormalized: '9780134685991',
    bookTitle: 'Effective Java',
    memberCode: 'MEM-1001',
    memberName: 'Ada Lovelace',
    borrowedDate: '2026-11-15',
    dueDate: '2026-11-29',
    returnedDate: null,
    status: 'ACTIVE',
    fineAccrued: 0,
  },
  {
    id: 2,
    isbnNormalized: '9781449373320',
    bookTitle: 'Designing Data-Intensive Applications',
    memberCode: 'MEM-1002',
    memberName: 'Grace Hopper',
    borrowedDate: '2026-12-01',
    dueDate: '2026-12-15',
    returnedDate: null,
    status: 'ACTIVE',
    fineAccrued: 0,
  },
];

const CATEGORIES_FOR_SEED = [
  'Algorithms',
  'Architecture',
  'Biology',
  'Databases',
  'Distributed Systems',
  'Economics',
  'History',
  'Mathematics',
  'Physics',
  'Security',
];

const TABLE_INDEXES = [
  {
    table: 'books',
    name: 'idx_books_isbn_normalized',
    columns: 'isbn_normalized',
    uniqueness: 'UNIQUE',
    purpose: 'Constant-time normalized ISBN-10/ISBN-13 lookup and duplicate rejection',
  },
  {
    table: 'books',
    name: 'idx_books_category_title',
    columns: 'category, title',
    uniqueness: 'NON-UNIQUE',
    purpose: 'Category-filtered searchCatalog queries ordered by title',
  },
  {
    table: 'members',
    name: 'idx_members_code',
    columns: 'member_code',
    uniqueness: 'UNIQUE',
    purpose: 'Normalized member code lookup during borrow and member registration',
  },
  {
    table: 'members',
    name: 'idx_members_email',
    columns: 'email',
    uniqueness: 'UNIQUE',
    purpose: 'Case-insensitive email uniqueness enforcement',
  },
  {
    table: 'loans',
    name: 'idx_loans_member_status',
    columns: 'member_id, status',
    uniqueness: 'NON-UNIQUE',
    purpose: 'Concurrent active loan counts and member-filtered active loan pages',
  },
  {
    table: 'loans',
    name: 'idx_loans_status_due_date',
    columns: 'status, due_date',
    uniqueness: 'NON-UNIQUE',
    purpose: 'Overdue loan JPQL scans (status = ACTIVE AND dueDate < :asOfDate)',
  },
];

const JPQL_QUERIES = [
  {
    method: 'BookJpaRepository.searchCatalog(...)',
    returns: 'Page<BookEntity>',
    jpql: `SELECT b FROM BookEntity b
WHERE (:keyword IS NULL OR :keyword = ''
       OR LOWER(b.title) LIKE LOWER(CONCAT('%', :keyword, '%'))
       OR LOWER(b.author) LIKE LOWER(CONCAT('%', :keyword, '%'))
       OR LOWER(b.isbnNormalized) LIKE LOWER(CONCAT('%', :keyword, '%')))
  AND (:category IS NULL OR :category = '' OR LOWER(b.category) = LOWER(:category))
  AND (:minYear IS NULL OR b.publicationYear >= :minYear)
  AND (:maxYear IS NULL OR b.publicationYear <= :maxYear)
  AND (:onlyAvailable = false OR b.availableCopies > 0)`,
  },
  {
    method: 'LoanJpaRepository.findActiveLoans(memberCode, isbnNormalized, pageable)',
    returns: 'Page<LoanEntity>',
    jpql: `SELECT l FROM LoanEntity l
JOIN FETCH l.book b
JOIN FETCH l.member m
WHERE l.status = com.library.persistence.entity.LoanStatus.ACTIVE
  AND (:memberCode IS NULL OR :memberCode = '' OR m.memberCode = :memberCode)
  AND (:isbnNormalized IS NULL OR :isbnNormalized = '' OR b.isbnNormalized = :isbnNormalized)`,
  },
  {
    method: 'LoanJpaRepository.findOverdueLoans(asOfDate, memberCode, pageable)',
    returns: 'Page<LoanEntity>',
    jpql: `SELECT l FROM LoanEntity l
JOIN FETCH l.book b
JOIN FETCH l.member m
WHERE l.status = com.library.persistence.entity.LoanStatus.ACTIVE
  AND l.dueDate < :asOfDate
  AND (:memberCode IS NULL OR :memberCode = '' OR m.memberCode = :memberCode)`,
  },
  {
    method: 'LoanJpaRepository.aggregateLoanSummary(asOfDate)',
    returns: 'LoanSummaryAggregate',
    jpql: `SELECT new com.library.persistence.repository.LoanSummaryAggregate(
    COUNT(l),
    COALESCE(SUM(CASE WHEN l.status = com.library.persistence.entity.LoanStatus.ACTIVE THEN 1L ELSE 0L END), 0L),
    COALESCE(SUM(CASE WHEN l.status = com.library.persistence.entity.LoanStatus.ACTIVE AND l.dueDate < :asOfDate THEN 1L ELSE 0L END), 0L),
    SUM(l.fineAccrued)
)
FROM LoanEntity l`,
  },
];

const EXTERNAL_CONFIG_ITEMS = [
  { key: 'spring.datasource.url', env: 'DB_URL', defaultVal: 'jdbc:h2:mem:librarydb;MODE=PostgreSQL;...', scope: 'Datasource' },
  { key: 'spring.datasource.hikari.maximum-pool-size', env: 'DB_POOL_MAX_SIZE', defaultVal: '15', scope: 'HikariCP' },
  { key: 'spring.jpa.open-in-view', env: 'JPA_OPEN_IN_VIEW', defaultVal: 'false', scope: 'Hibernate' },
  { key: 'spring.jpa.properties.hibernate.jdbc.batch_size', env: 'HIBERNATE_JDBC_BATCH_SIZE', defaultVal: '100', scope: 'Hibernate' },
  { key: 'library.persistence.default-page-size', env: 'LIBRARY_DEFAULT_PAGE_SIZE', defaultVal: '20', scope: 'Catalog' },
  { key: 'library.persistence.max-page-size', env: 'LIBRARY_MAX_PAGE_SIZE', defaultVal: '200', scope: 'Catalog' },
  { key: 'library.persistence.max-bulk-batch-size', env: 'LIBRARY_MAX_BULK_BATCH_SIZE', defaultVal: '500', scope: 'Catalog' },
  { key: 'library.persistence.loan.default-loan-days', env: 'LIBRARY_LOAN_DEFAULT_DAYS', defaultVal: '14', scope: 'Loan Policy' },
  { key: 'library.persistence.loan.max-loan-days', env: 'LIBRARY_LOAN_MAX_DAYS', defaultVal: '90', scope: 'Loan Policy' },
  { key: 'library.persistence.loan.max-active-loans-per-member', env: 'LIBRARY_LOAN_MAX_ACTIVE_PER_MEMBER', defaultVal: '5', scope: 'Loan Policy' },
  { key: 'library.persistence.loan.daily-fine-amount', env: 'LIBRARY_LOAN_DAILY_FINE', defaultVal: '0.50', scope: 'Fine Policy' },
  { key: 'library.persistence.loan.max-fine-per-loan', env: 'LIBRARY_LOAN_MAX_FINE_PER_LOAN', defaultVal: '50.00', scope: 'Fine Policy' },
  { key: 'library.persistence.loan.grace-period-days', env: 'LIBRARY_LOAN_GRACE_DAYS', defaultVal: '0', scope: 'Fine Policy' },
  { key: 'library.persistence.loan.allow-borrow-with-overdue', env: 'LIBRARY_LOAN_ALLOW_BORROW_WITH_OVERDUE', defaultVal: 'false', scope: 'Loan Policy' },
  { key: 'library.persistence.cache.enabled', env: 'LIBRARY_CACHE_ENABLED', defaultVal: 'true', scope: 'Caffeine Cache' },
  { key: 'library.persistence.cache.ttl-seconds', env: 'LIBRARY_CACHE_TTL_SECONDS', defaultVal: '120', scope: 'Caffeine Cache' },
  { key: 'library.persistence.cache.max-entries', env: 'LIBRARY_CACHE_MAX_ENTRIES', defaultVal: '5000', scope: 'Caffeine Cache' },
  { key: 'library.persistence.cache.record-stats', env: 'LIBRARY_CACHE_RECORD_STATS', defaultVal: 'true', scope: 'Caffeine Cache' },
];

const TEST_SUITES = [
  {
    file: 'src/test/java/com/library/persistence/repository/BookJpaRepositoryDataJpaTest.java',
    annotation: '@DataJpaTest · @ActiveProfiles("test")',
    cases: [
      'Empty database returns empty categories, 0 copy aggregates, empty Optional, and empty Page',
      'Upfront entity validation rejects invalid ISBNs, blank titles, out-of-range years, and available > total',
      'Normalized ISBN-10 ending in X matches uppercase and enforces unique constraint',
      '3,000-row dataset verifies paged JPQL queries, category filters, aggregates, and indexed tail lookup',
    ],
  },
  {
    file: 'src/test/java/com/library/persistence/service/LibraryPersistenceServiceDataJpaTest.java',
    annotation: '@DataJpaTest · @Import(LibraryPersistenceService.class)',
    cases: [
      'Empty database returns safe defaults across searchBooks, listDistinctCategories, getInventorySummary, deleteByIsbn',
      'Wrong-type raw inputs fail safely with Optional.empty()',
      'Negative page index, oversized page size, and unsafe sort column sanitize cleanly',
      '2,200-row bulk batching skips malformed records and persists valid batches',
    ],
  },
  {
    file: 'src/test/java/com/library/persistence/service/LoanAndMemberDataJpaTest.java',
    annotation: '@DataJpaTest · @Import({LibraryPersistenceService, LibraryLoanService, LoanTransactionExecutor})',
    cases: [
      'Asserts FetchType.LAZY on @ManyToOne/@OneToMany associations and safe empty-DB loan defaults',
      'Verifies @Transactional borrow/return copy updates, member limits, duplicate rejection, and capped overdue fines',
      'Validates wrong-type member, borrow, and return inputs without throwing parsing or persistence exceptions',
      '2,500-loan scale test across 1,000 books and 500 members verifies paged active/overdue JPQL and aggregate fines',
    ],
  },
  {
    file: 'src/test/java/com/library/persistence/service/LibraryLoanServiceResilienceTest.java',
    annotation: '@ExtendWith(MockitoExtension.class) · Logback ListAppender',
    cases: [
      'Simulates DataAccessResourceFailureException across member registration, borrow, return, active/overdue queries, and summary',
      'Asserts SLF4J/Logback emits ERROR events and every service method returns safe defaults',
    ],
  },
  {
    file: 'src/test/java/com/library/persistence/mapper/LibraryDtoMapperTest.java',
    annotation: 'JUnit 5 Unit Test',
    cases: [
      'Verifies null-safety for entities, records, and empty inventory/loan aggregates',
      'Validates computed DTO fields: checkedOutCopies, availabilityRatePercent, effectiveLoanLimit, overdueDays',
    ],
  },
  {
    file: 'src/test/java/com/library/persistence/integration/LibraryEndToEndIntegrationTest.java',
    annotation: '@SpringBootTest · @AutoConfigureMockMvc · @ActiveProfiles("test")',
    cases: [
      'Verifies empty-DB HTTP endpoints return safe empty DTOs or 404 without 500 errors',
      'Asserts Caffeine cache hits on GET /api/books/{isbn} and immediate eviction after borrow/return mutations',
      'Tests wrong-type JSON, malformed bodies, invalid path IDs (400), and clamped pagination',
      'Bulk imports 1,500 books via POST /api/books/bulk and validates paged search, categories, and utilization summary',
    ],
  },
];

function normalizeIsbn(raw: string): { ok: true; value: string } | { ok: false; error: string } {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { ok: false, error: 'ISBN must not be null or blank.' };
  }
  if (trimmed.length > 32) {
    return { ok: false, error: `Raw ISBN exceeds maximum length of 32 characters (received length ${trimmed.length}).` };
  }
  const normalized = trimmed.replace(/[\s-]+/g, '').toUpperCase();
  if (!/^(\d{9}[\dX]|\d{13})$/.test(normalized)) {
    return {
      ok: false,
      error: `Invalid ISBN format '${trimmed}'. Expected 10-character ISBN-10 or 13-digit ISBN-13.`,
    };
  }
  return { ok: true, value: normalized };
}

function parseStrictInt(raw: string, fieldName: string): { ok: true; value: number } | { ok: false; error: string } {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { ok: false, error: `Missing value for '${fieldName}'.` };
  }
  if (!/^-?\d+$/.test(trimmed)) {
    return { ok: false, error: `Type-mismatch for '${fieldName}': '${trimmed}' is not a valid integer.` };
  }
  const parsed = Number(trimmed);
  if (!Number.isSafeInteger(parsed) || parsed < -2147483648 || parsed > 2147483647) {
    return { ok: false, error: `Numeric overflow for '${fieldName}': exceeds 32-bit integer bounds.` };
  }
  return { ok: true, value: parsed };
}

function daysBetween(startIso: string, endIso: string): number {
  const start = new Date(`${startIso}T00:00:00Z`).getTime();
  const end = new Date(`${endIso}T00:00:00Z`).getTime();
  return Math.round((end - start) / 86400000);
}

function addDaysIso(startIso: string, days: number): string {
  const d = new Date(`${startIso}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}

export default function App() {
  const [activeSection, setActiveSection] = useState<ActiveSection>('sandbox');
  const [books, setBooks] = useState<BookRow[]>(INITIAL_BOOKS);
  const [members, setMembers] = useState<MemberRow[]>(INITIAL_MEMBERS);
  const [loans, setLoans] = useState<LoanRow[]>(INITIAL_LOANS);
  const [simulateDbFailure, setSimulateDbFailure] = useState(false);

  // Catalog filter & pagination state
  const [keyword, setKeyword] = useState('');
  const [selectedCategory, setSelectedCategory] = useState('');
  const [onlyAvailable, setOnlyAvailable] = useState(false);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(20);
  const [sortBy, setSortBy] = useState<'title' | 'publicationYear' | 'availableCopies'>('title');

  // Book upsert form state
  const [formIsbn, setFormIsbn] = useState('978-0-321-35668-0');
  const [formTitle, setFormTitle] = useState('Java Concurrency in Practice');
  const [formAuthor, setFormAuthor] = useState('Brian Goetz');
  const [formCategory, setFormCategory] = useState('Concurrency');
  const [formYear, setFormYear] = useState('2006');
  const [formTotalCopies, setFormTotalCopies] = useState('6');
  const [formAvailableCopies, setFormAvailableCopies] = useState('4');
  const [formFeedback, setFormFeedback] = useState<{ kind: 'success' | 'warn' | 'error'; text: string } | null>(null);

  // Loan workflow state
  const [loanFilterView, setLoanFilterView] = useState<'active' | 'overdue' | 'all'>('active');
  const [referenceDate, setReferenceDate] = useState('2026-12-10');
  const [borrowIsbn, setBorrowIsbn] = useState('978-0-13-235088-4');
  const [borrowMemberCode, setBorrowMemberCode] = useState('MEM-1001');
  const [borrowDays, setBorrowDays] = useState('14');
  const [borrowDate, setBorrowDate] = useState('2026-12-10');
  const [loanFeedback, setLoanFeedback] = useState<{ kind: 'success' | 'warn' | 'error'; text: string } | null>(null);

  // Member registration form
  const [memberCodeInput, setMemberCodeInput] = useState('MEM-1004');
  const [memberNameInput, setMemberNameInput] = useState('Alan Turing');
  const [memberEmailInput, setMemberEmailInput] = useState('alan@library.org');
  const [memberMaxLoansInput, setMemberMaxLoansInput] = useState('5');

  // Config filter & copy feedback
  const [configFilter, setConfigFilter] = useState('');
  const [copiedKey, setCopiedKey] = useState<string | null>(null);

  const [logs, setLogs] = useState<LogEntry[]>([
    {
      id: 1,
      timestamp: new Date().toISOString(),
      level: 'INFO',
      logger: 'c.l.p.s.LibraryLoanService',
      message: 'Initialized 5 BookEntity rows, 3 MemberEntity rows, and 2 active LoanEntity rows.',
    },
  ]);

  const appendLog = (level: LogEntry['level'], logger: string, message: string) => {
    setLogs((prev) => [
      {
        id: Date.now() + Math.floor(Math.random() * 1000),
        timestamp: new Date().toISOString(),
        level,
        logger,
        message,
      },
      ...prev.slice(0, 14),
    ]);
  };

  const handleSeed3000 = () => {
    const generated: BookRow[] = [];
    for (let i = 0; i < 3000; i++) {
      const cat = CATEGORIES_FOR_SEED[i % CATEGORIES_FOR_SEED.length];
      const total = 1 + (i % 10);
      const avail = i % 5 === 0 ? 0 : Math.min(total, (i % total) + 1);
      generated.push({
        id: i + 1,
        isbnRaw: `978-1-${String(Math.floor(i / 1000)).padStart(4, '0')}-${String(i).padStart(5, '0')}`,
        isbnNormalized: `9781${String(Math.floor(i / 1000)).padStart(4, '0')}${String(i).padStart(5, '0')}`,
        title: `${cat} Compendium ${String(i).padStart(4, '0')}`,
        author: `Author ${String(i % 120).padStart(3, '0')}`,
        category: cat,
        publicationYear: 1950 + (i % 75),
        totalCopies: total,
        availableCopies: avail,
      });
    }
    setBooks(generated);
    setPage(0);
    setFormFeedback({ kind: 'success', text: 'Seeded 3,000 BookEntity rows in 500-row chunks.' });
    appendLog('INFO', 'c.l.p.s.LibraryPersistenceService', 'saveAllInBatches persisted 3000 valid records across 6 chunks.');
  };

  const handleClearDb = () => {
    setBooks([]);
    setLoans([]);
    setPage(0);
    setSelectedCategory('');
    setFormFeedback({ kind: 'warn', text: 'Database cleared (0 rows). Aggregates and search return safe empty defaults.' });
    appendLog('INFO', 'c.l.p.s.LibraryPersistenceService', 'Cleared catalog and loans; empty-database defaults active.');
  };

  const handleUpsertBook = (e: React.FormEvent) => {
    e.preventDefault();
    if (simulateDbFailure) {
      appendLog('ERROR', 'c.l.p.s.LibraryPersistenceService', `Database failure saving ISBN '${formIsbn}': Simulated DataAccessResourceFailureException`);
      setFormFeedback({
        kind: 'error',
        text: 'DataAccessException caught and logged via SLF4J; returned Optional.empty() without crashing.',
      });
      return;
    }

    const isbnCheck = normalizeIsbn(formIsbn);
    if (!isbnCheck.ok) {
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', `Validation failed: ${isbnCheck.error}`);
      setFormFeedback({ kind: 'warn', text: isbnCheck.error });
      return;
    }

    const title = formTitle.trim();
    const author = formAuthor.trim();
    const category = formCategory.trim();
    if (!title || title.length > 200) {
      const msg = !title ? 'Book title must not be blank.' : 'Book title exceeds 200 characters.';
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', msg);
      setFormFeedback({ kind: 'warn', text: msg });
      return;
    }
    if (!author || author.length > 150) {
      const msg = !author ? 'Author name must not be blank.' : 'Author name exceeds 150 characters.';
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', msg);
      setFormFeedback({ kind: 'warn', text: msg });
      return;
    }
    if (!category || category.length > 80) {
      const msg = !category ? 'Category must not be blank.' : 'Category exceeds 80 characters.';
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', msg);
      setFormFeedback({ kind: 'warn', text: msg });
      return;
    }

    const yearCheck = parseStrictInt(formYear, 'publicationYear');
    if (!yearCheck.ok) {
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', yearCheck.error);
      setFormFeedback({ kind: 'warn', text: yearCheck.error });
      return;
    }
    if (yearCheck.value < DEFAULT_MIN_YEAR || yearCheck.value > DEFAULT_MAX_YEAR) {
      const msg = `Publication year ${yearCheck.value} must be between ${DEFAULT_MIN_YEAR} and ${DEFAULT_MAX_YEAR}.`;
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', msg);
      setFormFeedback({ kind: 'warn', text: msg });
      return;
    }

    const totalCheck = parseStrictInt(formTotalCopies, 'totalCopies');
    if (!totalCheck.ok) {
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', totalCheck.error);
      setFormFeedback({ kind: 'warn', text: totalCheck.error });
      return;
    }
    if (totalCheck.value < 0 || totalCheck.value > DEFAULT_MAX_COPIES) {
      const msg = `Total copies ${totalCheck.value} must be between 0 and ${DEFAULT_MAX_COPIES}.`;
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', msg);
      setFormFeedback({ kind: 'warn', text: msg });
      return;
    }

    const availCheck = parseStrictInt(formAvailableCopies, 'availableCopies');
    if (!availCheck.ok) {
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', availCheck.error);
      setFormFeedback({ kind: 'warn', text: availCheck.error });
      return;
    }
    if (availCheck.value < 0 || availCheck.value > DEFAULT_MAX_COPIES) {
      const msg = `Available copies ${availCheck.value} must be between 0 and ${DEFAULT_MAX_COPIES}.`;
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', msg);
      setFormFeedback({ kind: 'warn', text: msg });
      return;
    }
    if (availCheck.value > totalCheck.value) {
      const msg = `Available copies (${availCheck.value}) cannot exceed total copies (${totalCheck.value}).`;
      appendLog('WARN', 'c.l.p.s.LibraryPersistenceService', msg);
      setFormFeedback({ kind: 'warn', text: msg });
      return;
    }

    setBooks((prev) => {
      const idx = prev.findIndex((b) => b.isbnNormalized === isbnCheck.value);
      if (idx >= 0) {
        const next = [...prev];
        next[idx] = {
          ...next[idx],
          isbnRaw: formIsbn.trim(),
          title,
          author,
          category,
          publicationYear: yearCheck.value,
          totalCopies: totalCheck.value,
          availableCopies: availCheck.value,
        };
        return next;
      }
      return [
        {
          id: prev.length > 0 ? Math.max(...prev.map((b) => b.id)) + 1 : 1,
          isbnRaw: formIsbn.trim(),
          isbnNormalized: isbnCheck.value,
          title,
          author,
          category,
          publicationYear: yearCheck.value,
          totalCopies: totalCheck.value,
          availableCopies: availCheck.value,
        },
        ...prev,
      ];
    });

    setFormFeedback({
      kind: 'success',
      text: `Saved '${title}' (normalized ISBN ${isbnCheck.value}).`,
    });
    appendLog('INFO', 'c.l.p.s.LibraryPersistenceService', `Upserted BookEntity isbnNormalized=${isbnCheck.value}`);
  };

  const handleRegisterMember = (e: React.FormEvent) => {
    e.preventDefault();
    if (simulateDbFailure) {
      appendLog('ERROR', 'c.l.p.s.LibraryLoanService', `Database failure saving member '${memberCodeInput}': Simulated DataAccessException`);
      setLoanFeedback({ kind: 'error', text: 'DataAccessException logged via SLF4J; returned Optional.empty().' });
      return;
    }
    const normalizedCode = memberCodeInput.trim().toUpperCase();
    if (!/^[A-Z0-9-]{4,24}$/.test(normalizedCode)) {
      const msg = `Invalid member code '${memberCodeInput}'. Expected 4-24 characters using A-Z, 0-9, or '-'.`;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }
    const fullName = memberNameInput.trim();
    const email = memberEmailInput.trim().toLowerCase();
    if (!fullName || !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) {
      const msg = !fullName ? 'Full name must not be blank.' : `Invalid email address '${memberEmailInput}'.`;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }
    const maxLoansParsed = parseStrictInt(memberMaxLoansInput, 'maxConcurrentLoans');
    if (!maxLoansParsed.ok || maxLoansParsed.value < 1 || maxLoansParsed.value > 100) {
      const msg = maxLoansParsed.ok ? 'maxConcurrentLoans must be between 1 and 100.' : maxLoansParsed.error;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }

    setMembers((prev) => {
      const existing = prev.find((m) => m.memberCode === normalizedCode);
      if (existing) {
        return prev.map((m) =>
          m.memberCode === normalizedCode
            ? { ...m, fullName, email, maxConcurrentLoans: maxLoansParsed.value }
            : m
        );
      }
      return [
        ...prev,
        {
          id: prev.length + 1,
          memberCode: normalizedCode,
          fullName,
          email,
          active: true,
          maxConcurrentLoans: maxLoansParsed.value,
        },
      ];
    });
    setBorrowMemberCode(normalizedCode);
    setLoanFeedback({ kind: 'success', text: `Registered MemberEntity '${normalizedCode}' (${fullName}).` });
    appendLog('INFO', 'c.l.p.s.LibraryLoanService', `Registered member ${normalizedCode}`);
  };

  const handleBorrowBook = (e: React.FormEvent) => {
    e.preventDefault();
    if (simulateDbFailure) {
      appendLog('ERROR', 'c.l.p.s.LibraryLoanService', `Database failure borrowing '${borrowIsbn}': Simulated DataAccessException`);
      setLoanFeedback({ kind: 'error', text: 'DataAccessException logged; transaction rolled back and returned Optional.empty().' });
      return;
    }

    const isbnCheck = normalizeIsbn(borrowIsbn);
    if (!isbnCheck.ok) {
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', isbnCheck.error);
      setLoanFeedback({ kind: 'warn', text: isbnCheck.error });
      return;
    }

    const normalizedCode = borrowMemberCode.trim().toUpperCase();
    const member = members.find((m) => m.memberCode === normalizedCode);
    if (!member) {
      const msg = `Cannot borrow: member '${normalizedCode}' does not exist.`;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }
    if (!member.active) {
      const msg = `Cannot borrow: member '${normalizedCode}' is inactive.`;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }

    const daysParsed = parseStrictInt(borrowDays, 'loanDays');
    if (!daysParsed.ok || daysParsed.value < 1 || daysParsed.value > LOAN_POLICY.maxLoanDays) {
      const msg = daysParsed.ok
        ? `Requested loanDays (${daysParsed.value}) outside range [1, ${LOAN_POLICY.maxLoanDays}].`
        : daysParsed.error;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }

    if (!/^\d{4}-\d{2}-\d{2}$/.test(borrowDate.trim())) {
      const msg = `Type-mismatch for 'borrowDate': '${borrowDate}' is not a valid ISO-8601 date (yyyy-MM-dd).`;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }

    const book = books.find((b) => b.isbnNormalized === isbnCheck.value);
    if (!book) {
      const msg = `Cannot borrow: book with normalized ISBN '${isbnCheck.value}' does not exist.`;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }
    if (book.availableCopies <= 0) {
      const msg = `Cannot borrow: no available copies remaining for ISBN '${isbnCheck.value}'.`;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }

    const duplicate = loans.some(
      (l) => l.status === 'ACTIVE' && l.memberCode === normalizedCode && l.isbnNormalized === isbnCheck.value
    );
    if (duplicate) {
      const msg = `Cannot borrow: member '${normalizedCode}' already holds an active loan for ISBN '${isbnCheck.value}'.`;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }

    if (!LOAN_POLICY.allowBorrowWithOverdue) {
      const overdueCount = loans.filter(
        (l) => l.status === 'ACTIVE' && l.memberCode === normalizedCode && l.dueDate < borrowDate
      ).length;
      if (overdueCount > 0) {
        const msg = `Cannot borrow: member '${normalizedCode}' has ${overdueCount} overdue loan(s).`;
        appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
        setLoanFeedback({ kind: 'warn', text: msg });
        return;
      }
    }

    const effectiveLimit = member.maxConcurrentLoans ?? LOAN_POLICY.maxActiveLoansPerMember;
    const activeCount = loans.filter((l) => l.status === 'ACTIVE' && l.memberCode === normalizedCode).length;
    if (activeCount >= effectiveLimit) {
      const msg = `Cannot borrow: member '${normalizedCode}' reached concurrent loan limit (${activeCount}/${effectiveLimit}).`;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }

    const dueDate = addDaysIso(borrowDate, daysParsed.value);
    const nextLoanId = loans.length > 0 ? Math.max(...loans.map((l) => l.id)) + 1 : 1;

    setBooks((prev) =>
      prev.map((b) =>
        b.isbnNormalized === isbnCheck.value ? { ...b, availableCopies: b.availableCopies - 1 } : b
      )
    );
    setLoans((prev) => [
      {
        id: nextLoanId,
        isbnNormalized: book.isbnNormalized,
        bookTitle: book.title,
        memberCode: member.memberCode,
        memberName: member.fullName,
        borrowedDate: borrowDate,
        dueDate,
        returnedDate: null,
        status: 'ACTIVE',
        fineAccrued: 0,
      },
      ...prev,
    ]);

    setLoanFeedback({
      kind: 'success',
      text: `Loan #${nextLoanId} created atomically (@Transactional): '${book.title}' due ${dueDate}.`,
    });
    appendLog('INFO', 'c.l.p.s.LoanTransactionExecutor', `borrowBookTx committed loan #${nextLoanId} for ${member.memberCode}`);
  };

  const handleReturnLoan = (loanId: number) => {
    if (simulateDbFailure) {
      appendLog('ERROR', 'c.l.p.s.LibraryLoanService', `Database failure returning loan #${loanId}: Simulated DataAccessException`);
      setLoanFeedback({ kind: 'error', text: 'DataAccessException logged; return rolled back safely.' });
      return;
    }
    const target = loans.find((l) => l.id === loanId);
    if (!target || target.status !== 'ACTIVE') {
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', `Return rejected for loan #${loanId}: already returned or missing.`);
      return;
    }
    if (referenceDate < target.borrowedDate) {
      const msg = `Return date (${referenceDate}) cannot precede borrowed date (${target.borrowedDate}).`;
      appendLog('WARN', 'c.l.p.s.LibraryLoanService', msg);
      setLoanFeedback({ kind: 'warn', text: msg });
      return;
    }

    const rawOverdueDays = Math.max(0, daysBetween(target.dueDate, referenceDate));
    const billableDays = Math.max(0, rawOverdueDays - LOAN_POLICY.gracePeriodDays);
    const computedFine = Math.min(LOAN_POLICY.maxFinePerLoan, billableDays * LOAN_POLICY.dailyFineAmount);

    setLoans((prev) =>
      prev.map((l) =>
        l.id === loanId
          ? {
              ...l,
              status: 'RETURNED',
              returnedDate: referenceDate,
              fineAccrued: Number(computedFine.toFixed(2)),
            }
          : l
      )
    );
    setBooks((prev) =>
      prev.map((b) =>
        b.isbnNormalized === target.isbnNormalized
          ? { ...b, availableCopies: Math.min(b.totalCopies, b.availableCopies + 1) }
          : b
      )
    );

    setLoanFeedback({
      kind: 'success',
      text: `Returned loan #${loanId} on ${referenceDate} · Fine accrued: $${computedFine.toFixed(2)}.`,
    });
    appendLog('INFO', 'c.l.p.s.LoanTransactionExecutor', `returnBookTx committed loan #${loanId} fine=$${computedFine.toFixed(2)}`);
  };

  const applyInvalidPreset = (preset: 'bad-isbn' | 'bad-type' | 'bad-range') => {
    if (preset === 'bad-isbn') {
      setFormIsbn('123-invalid');
      setFormYear('2020');
      setFormTotalCopies('5');
      setFormAvailableCopies('3');
    } else if (preset === 'bad-type') {
      setFormIsbn('978-0-13-468599-1');
      setFormYear('twenty-twenty');
      setFormTotalCopies('5');
      setFormAvailableCopies('3');
    } else {
      setFormIsbn('978-0-13-468599-1');
      setFormYear('2020');
      setFormTotalCopies('2');
      setFormAvailableCopies('9');
    }
  };

  const categories = useMemo(() => {
    if (simulateDbFailure) return [];
    return Array.from(new Set(books.map((b) => b.category))).sort((a, b) => a.localeCompare(b));
  }, [books, simulateDbFailure]);

  const filteredBooks = useMemo(() => {
    if (simulateDbFailure) return [];
    const kw = keyword.trim().toLowerCase();
    const cat = selectedCategory.trim().toLowerCase();

    const list = books.filter((b) => {
      if (
        kw &&
        !b.title.toLowerCase().includes(kw) &&
        !b.author.toLowerCase().includes(kw) &&
        !b.isbnNormalized.toLowerCase().includes(kw)
      ) {
        return false;
      }
      if (cat && b.category.toLowerCase() !== cat) {
        return false;
      }
      if (onlyAvailable && b.availableCopies <= 0) {
        return false;
      }
      return true;
    });

    list.sort((a, b) => {
      if (sortBy === 'publicationYear') return b.publicationYear - a.publicationYear;
      if (sortBy === 'availableCopies') return b.availableCopies - a.availableCopies;
      return a.title.localeCompare(b.title);
    });

    return list;
  }, [books, keyword, selectedCategory, onlyAvailable, sortBy, simulateDbFailure]);

  const clampedSize = Math.min(Math.max(1, pageSize), MAX_PAGE_SIZE);
  const totalPages = Math.max(1, Math.ceil(filteredBooks.length / clampedSize));
  const safePage = Math.min(Math.max(0, page), totalPages - 1);
  const pagedBooks = filteredBooks.slice(safePage * clampedSize, (safePage + 1) * clampedSize);

  const inventorySummary = useMemo(() => {
    if (simulateDbFailure) {
      return { distinctTitles: 0, totalCopies: 0, availableCopies: 0 };
    }
    return filteredBooks.reduce(
      (acc, row) => ({
        distinctTitles: acc.distinctTitles + 1,
        totalCopies: acc.totalCopies + row.totalCopies,
        availableCopies: acc.availableCopies + row.availableCopies,
      }),
      { distinctTitles: 0, totalCopies: 0, availableCopies: 0 }
    );
  }, [filteredBooks, simulateDbFailure]);

  const loanSummary = useMemo(() => {
    if (simulateDbFailure) {
      return { totalLoans: 0, activeLoans: 0, overdueLoans: 0, totalFines: 0 };
    }
    return loans.reduce(
      (acc, l) => ({
        totalLoans: acc.totalLoans + 1,
        activeLoans: acc.activeLoans + (l.status === 'ACTIVE' ? 1 : 0),
        overdueLoans: acc.overdueLoans + (l.status === 'ACTIVE' && l.dueDate < referenceDate ? 1 : 0),
        totalFines: acc.totalFines + l.fineAccrued,
      }),
      { totalLoans: 0, activeLoans: 0, overdueLoans: 0, totalFines: 0 }
    );
  }, [loans, referenceDate, simulateDbFailure]);

  const displayedLoans = useMemo(() => {
    if (simulateDbFailure) return [];
    return loans.filter((l) => {
      if (loanFilterView === 'active') return l.status === 'ACTIVE';
      if (loanFilterView === 'overdue') return l.status === 'ACTIVE' && l.dueDate < referenceDate;
      return true;
    });
  }, [loans, loanFilterView, referenceDate, simulateDbFailure]);

  const filteredConfig = useMemo(() => {
    const q = configFilter.trim().toLowerCase();
    if (!q) return EXTERNAL_CONFIG_ITEMS;
    return EXTERNAL_CONFIG_ITEMS.filter(
      (item) =>
        item.key.toLowerCase().includes(q) ||
        item.env.toLowerCase().includes(q) ||
        item.scope.toLowerCase().includes(q)
    );
  }, [configFilter]);

  const copyCommand = async (id: string, text: string) => {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedKey(id);
      setTimeout(() => setCopiedKey(null), 1500);
    } catch {
      // Clipboard API unavailable
    }
  };

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900">
      {/* Three-Zone Top Bar */}
      <header className="sticky top-0 z-20 border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-7xl items-center justify-between gap-8 px-6 py-3.5">
          <a
            href="#top"
            onClick={(e) => {
              e.preventDefault();
              setActiveSection('sandbox');
            }}
            className="whitespace-nowrap shrink-0 text-base font-bold tracking-tight text-slate-900"
          >
            Library Persistence Console
          </a>

          <nav className="hidden md:flex items-center gap-6 text-sm font-medium text-slate-600">
            {(
              [
                ['sandbox', 'Catalog Sandbox'],
                ['loans', 'Members & Loans'],
                ['jpql', 'JPQL & Indexes'],
                ['config', 'External Config'],
                ['tests', 'Test Suites'],
              ] as const
            ).map(([key, label]) => (
              <button
                key={key}
                type="button"
                onClick={() => setActiveSection(key)}
                className={`whitespace-nowrap shrink-0 pb-0.5 transition-colors ${
                  activeSection === key
                    ? 'border-b-2 border-slate-900 text-slate-900'
                    : 'hover:text-slate-900'
                }`}
              >
                {label}
              </button>
            ))}
          </nav>

          <div className="shrink-0">
            <button
              type="button"
              onClick={books.length >= 1000 ? handleClearDb : handleSeed3000}
              className="whitespace-nowrap shrink-0 rounded-lg bg-slate-900 px-4 py-2 text-xs font-medium text-white transition-colors hover:bg-slate-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-slate-900"
            >
              {books.length >= 1000 ? 'Clear 3,000 Rows' : 'Seed 3,000 Rows'}
            </button>
          </div>
        </div>
      </header>

      {/* Mobile Nav */}
      <div className="flex items-center gap-2 overflow-x-auto border-b border-slate-200 bg-white px-4 py-2 md:hidden">
        {(
          [
            ['sandbox', 'Catalog Sandbox'],
            ['loans', 'Members & Loans'],
            ['jpql', 'JPQL & Indexes'],
            ['config', 'External Config'],
            ['tests', 'Test Suites'],
          ] as const
        ).map(([key, label]) => (
          <button
            key={key}
            type="button"
            onClick={() => setActiveSection(key)}
            className={`whitespace-nowrap shrink-0 rounded-md px-3 py-1.5 text-xs font-medium ${
              activeSection === key ? 'bg-slate-900 text-white' : 'text-slate-600 hover:bg-slate-100'
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      <main className="mx-auto max-w-7xl px-6 py-8">
        {/* Aggregate Summary Strip */}
        <section className="mb-8 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <div className="rounded-xl border border-slate-200 bg-white p-5">
            <div className="text-xs font-medium text-slate-500">Catalog Inventory</div>
            <div className="mt-1 font-mono text-2xl font-semibold tabular-nums text-slate-900">
              {inventorySummary.availableCopies.toLocaleString()} / {inventorySummary.totalCopies.toLocaleString()}
            </div>
            <div className="mt-1 text-xs text-slate-500">
              {inventorySummary.distinctTitles.toLocaleString()} distinct titles
            </div>
          </div>

          <div className="rounded-xl border border-slate-200 bg-white p-5">
            <div className="text-xs font-medium text-slate-500">Active / Overdue Loans</div>
            <div className="mt-1 font-mono text-2xl font-semibold tabular-nums text-slate-900">
              {loanSummary.activeLoans} / {loanSummary.overdueLoans}
            </div>
            <div className="mt-1 text-xs text-slate-500">
              {loanSummary.totalLoans} total loans as of {referenceDate}
            </div>
          </div>

          <div className="rounded-xl border border-slate-200 bg-white p-5">
            <div className="text-xs font-medium text-slate-500">Accrued Fines</div>
            <div className="mt-1 font-mono text-2xl font-semibold tabular-nums text-slate-900">
              ${loanSummary.totalFines.toFixed(2)}
            </div>
            <div className="mt-1 text-xs text-slate-500">
              ${LOAN_POLICY.dailyFineAmount.toFixed(2)}/day · max ${LOAN_POLICY.maxFinePerLoan.toFixed(2)}
            </div>
          </div>

          <div className="rounded-xl border border-slate-200 bg-white p-5">
            <div className="flex items-center justify-between">
              <span className="text-xs font-medium text-slate-500">Error Boundary Mode</span>
              <button
                type="button"
                onClick={() => {
                  const next = !simulateDbFailure;
                  setSimulateDbFailure(next);
                  if (next) {
                    appendLog('ERROR', 'c.l.p.s.LibraryLoanService', 'Simulated DataAccessResourceFailureException active; returning safe defaults.');
                  } else {
                    appendLog('INFO', 'c.l.p.s.LibraryLoanService', 'Database connection restored; normal query execution resumed.');
                  }
                }}
                className={`whitespace-nowrap shrink-0 rounded-md px-2.5 py-1 text-xs font-medium transition-colors ${
                  simulateDbFailure
                    ? 'bg-red-600 text-white hover:bg-red-700'
                    : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
                }`}
              >
                {simulateDbFailure ? 'Failure Active' : 'Simulate Outage'}
              </button>
            </div>
            <div className="mt-2 text-sm font-semibold text-slate-900">
              {simulateDbFailure ? 'Fallback Safe Defaults' : 'Nominal SQL Connect'}
            </div>
            <div className="mt-1 text-xs text-slate-500">
              {simulateDbFailure ? 'Queries return Page.empty() / $0.00' : 'H2 / PostgreSQL Pool Healthy'}
            </div>
          </div>
        </section>

        {activeSection === 'sandbox' && (
          <div className="grid grid-cols-1 gap-8 lg:grid-cols-12">
            {/* Left Column: Upsert & Validation Tester */}
            <section className="lg:col-span-4 space-y-6">
              <div className="rounded-xl border border-slate-200 bg-white p-6">
                <h2 className="text-base font-semibold text-slate-900">Validation & Upsert Sandbox</h2>
                <p className="mt-1 text-xs text-slate-500">
                  Mirrors <span className="font-mono">BookEntity</span> and{' '}
                  <span className="font-mono">LibraryPersistenceService.saveBookFromRawInputs</span>.
                </p>

                <div className="mt-4 flex flex-wrap gap-2">
                  <button
                    type="button"
                    onClick={() => applyInvalidPreset('bad-isbn')}
                    className="rounded-md border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-100"
                  >
                    Test Bad ISBN
                  </button>
                  <button
                    type="button"
                    onClick={() => applyInvalidPreset('bad-type')}
                    className="rounded-md border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-100"
                  >
                    Test Wrong Type
                  </button>
                  <button
                    type="button"
                    onClick={() => applyInvalidPreset('bad-range')}
                    className="rounded-md border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-100"
                  >
                    Test Copy Overflow
                  </button>
                </div>

                <form onSubmit={handleUpsertBook} className="mt-5 space-y-3.5">
                  <div>
                    <label className="block text-xs font-medium text-slate-700">Raw ISBN (10 or 13)</label>
                    <input
                      type="text"
                      value={formIsbn}
                      onChange={(e) => setFormIsbn(e.target.value)}
                      className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                    />
                  </div>
                  <div>
                    <label className="block text-xs font-medium text-slate-700">Title</label>
                    <input
                      type="text"
                      value={formTitle}
                      onChange={(e) => setFormTitle(e.target.value)}
                      className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 focus:border-slate-900 focus:outline-none"
                    />
                  </div>
                  <div className="grid grid-cols-2 gap-3">
                    <div>
                      <label className="block text-xs font-medium text-slate-700">Author</label>
                      <input
                        type="text"
                        value={formAuthor}
                        onChange={(e) => setFormAuthor(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 focus:border-slate-900 focus:outline-none"
                      />
                    </div>
                    <div>
                      <label className="block text-xs font-medium text-slate-700">Category</label>
                      <input
                        type="text"
                        value={formCategory}
                        onChange={(e) => setFormCategory(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 focus:border-slate-900 focus:outline-none"
                      />
                    </div>
                  </div>
                  <div className="grid grid-cols-3 gap-3">
                    <div>
                      <label className="block text-xs font-medium text-slate-700">Year</label>
                      <input
                        type="text"
                        value={formYear}
                        onChange={(e) => setFormYear(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                      />
                    </div>
                    <div>
                      <label className="block text-xs font-medium text-slate-700">Total</label>
                      <input
                        type="text"
                        value={formTotalCopies}
                        onChange={(e) => setFormTotalCopies(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                      />
                    </div>
                    <div>
                      <label className="block text-xs font-medium text-slate-700">Available</label>
                      <input
                        type="text"
                        value={formAvailableCopies}
                        onChange={(e) => setFormAvailableCopies(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                      />
                    </div>
                  </div>

                  <button
                    type="submit"
                    className="flex w-full items-center justify-center gap-2 rounded-lg bg-slate-900 px-4 py-2.5 text-xs font-medium text-white transition-colors hover:bg-slate-800"
                  >
                    <Play className="h-3.5 w-3.5" />
                    Validate & Save Book
                  </button>
                </form>

                {formFeedback && (
                  <div
                    className={`mt-4 flex items-start gap-2 rounded-lg border p-3 text-xs ${
                      formFeedback.kind === 'success'
                        ? 'border-emerald-200 bg-emerald-50 text-emerald-900'
                        : formFeedback.kind === 'warn'
                          ? 'border-amber-200 bg-amber-50 text-amber-900'
                          : 'border-red-200 bg-red-50 text-red-900'
                    }`}
                  >
                    {formFeedback.kind === 'success' ? (
                      <Check className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                    ) : (
                      <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                    )}
                    <span>{formFeedback.text}</span>
                  </div>
                )}
              </div>

              {/* SLF4J / Logback Trace */}
              <div className="rounded-xl border border-slate-200 bg-white p-6">
                <h3 className="text-sm font-semibold text-slate-900">SLF4J + Logback Event Feed</h3>
                <div className="mt-3 space-y-2.5">
                  {logs.map((entry) => (
                    <div key={entry.id} className="border-b border-slate-100 pb-2 text-xs last:border-b-0 last:pb-0">
                      <div className="flex items-center gap-2 font-mono text-[11px] text-slate-500">
                        <span
                          className={
                            entry.level === 'ERROR'
                              ? 'font-semibold text-red-600'
                              : entry.level === 'WARN'
                                ? 'font-semibold text-amber-700'
                                : 'font-semibold text-emerald-700'
                          }
                        >
                          {entry.level}
                        </span>
                        <span aria-hidden="true">·</span>
                        <span className="truncate">{entry.logger}</span>
                      </div>
                      <p className="mt-0.5 text-slate-700">{entry.message}</p>
                    </div>
                  ))}
                </div>
              </div>
            </section>

            {/* Right Column: Paged Catalog Grid */}
            <section className="lg:col-span-8">
              <div className="rounded-xl border border-slate-200 bg-white p-6">
                <div className="flex flex-wrap items-center justify-between gap-4">
                  <div>
                    <h2 className="text-base font-semibold text-slate-900">Catalog Query Explorer</h2>
                    <p className="mt-0.5 text-xs text-slate-500">
                      Backed by <span className="font-mono">BookJpaRepository.searchCatalog</span> with{' '}
                      <span className="font-mono">Pageable</span> clamping (max {MAX_PAGE_SIZE})
                    </p>
                  </div>
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => {
                        setBooks(INITIAL_BOOKS);
                        setLoans(INITIAL_LOANS);
                        setPage(0);
                        appendLog('INFO', 'c.l.p.s.LibraryPersistenceService', 'Reset catalog to 5 initial reference books.');
                      }}
                      className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
                    >
                      <RotateCcw className="h-3.5 w-3.5" />
                      Reset Sample
                    </button>
                    <button
                      type="button"
                      onClick={handleClearDb}
                      className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                      Empty DB
                    </button>
                  </div>
                </div>

                {/* Filter Controls */}
                <div className="mt-5 grid grid-cols-1 gap-3 sm:grid-cols-12">
                  <div className="relative sm:col-span-5">
                    <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
                    <input
                      type="text"
                      value={keyword}
                      onChange={(e) => {
                        setKeyword(e.target.value);
                        setPage(0);
                      }}
                      placeholder="Keyword: title, author, normalized ISBN..."
                      className="w-full rounded-lg border border-slate-300 py-2 pl-9 pr-3 text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                    />
                  </div>
                  <div className="sm:col-span-3">
                    <select
                      value={selectedCategory}
                      onChange={(e) => {
                        setSelectedCategory(e.target.value);
                        setPage(0);
                      }}
                      className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                    >
                      <option value="">All Categories ({categories.length})</option>
                      {categories.map((cat) => (
                        <option key={cat} value={cat}>
                          {cat}
                        </option>
                      ))}
                    </select>
                  </div>
                  <div className="sm:col-span-2">
                    <select
                      value={sortBy}
                      onChange={(e) => setSortBy(e.target.value as typeof sortBy)}
                      className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                    >
                      <option value="title">Sort: Title</option>
                      <option value="publicationYear">Sort: Year</option>
                      <option value="availableCopies">Sort: Avail</option>
                    </select>
                  </div>
                  <div className="flex items-center sm:col-span-2">
                    <label className="flex cursor-pointer items-center gap-2 text-xs font-medium text-slate-700">
                      <input
                        type="checkbox"
                        checked={onlyAvailable}
                        onChange={(e) => {
                          setOnlyAvailable(e.target.checked);
                          setPage(0);
                        }}
                        className="h-4 w-4 rounded border-slate-300 text-slate-900"
                      />
                      Available
                    </label>
                  </div>
                </div>

                {/* Data Grid */}
                {simulateDbFailure ? (
                  <div className="mt-6 rounded-lg border border-red-200 bg-red-50 p-8 text-center">
                    <ShieldAlert className="mx-auto h-7 w-7 text-red-600" />
                    <h3 className="mt-2 text-sm font-semibold text-red-900">
                      Simulated DataAccessException Active
                    </h3>
                    <p className="mt-1 text-xs text-red-800">
                      Repository queries failed over safely to <span className="font-mono">Page.empty()</span> without
                      crashing the request thread.
                    </p>
                  </div>
                ) : pagedBooks.length === 0 ? (
                  <div className="mt-6 rounded-lg border border-slate-200 bg-slate-50 p-10 text-center">
                    <Database className="mx-auto h-7 w-7 text-slate-400" />
                    <h3 className="mt-2 text-sm font-semibold text-slate-900">No Matching Catalog Rows</h3>
                    <p className="mt-1 text-xs text-slate-500">
                      {books.length === 0
                        ? 'Database is empty. Seed 3,000 rows or save a valid book to verify persistence.'
                        : 'Adjust keyword, category, or availability filters.'}
                    </p>
                  </div>
                ) : (
                  <div className="mt-5 overflow-x-auto">
                    <table className="w-full border-collapse text-left text-xs">
                      <thead>
                        <tr className="border-b border-slate-200 text-slate-500">
                          <th className="py-2.5 pr-4 font-medium">Normalized ISBN</th>
                          <th className="py-2.5 pr-4 font-medium">Title & Author</th>
                          <th className="py-2.5 pr-4 font-medium">Category</th>
                          <th className="py-2.5 pr-4 text-right font-medium">Year</th>
                          <th className="py-2.5 text-right font-medium">Avail / Total</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100">
                        {pagedBooks.map((row) => (
                          <tr key={row.isbnNormalized} className="hover:bg-slate-50">
                            <td className="py-2.5 pr-4 font-mono text-[11px] tabular-nums text-slate-700">
                              {row.isbnNormalized}
                            </td>
                            <td className="py-2.5 pr-4">
                              <div className="font-medium text-slate-900">{row.title}</div>
                              <div className="text-[11px] text-slate-500">{row.author}</div>
                            </td>
                            <td className="py-2.5 pr-4 text-slate-600">{row.category}</td>
                            <td className="py-2.5 pr-4 text-right font-mono tabular-nums text-slate-700">
                              {row.publicationYear}
                            </td>
                            <td className="py-2.5 text-right font-mono tabular-nums">
                              <span className={row.availableCopies === 0 ? 'font-semibold text-amber-700' : 'text-slate-900'}>
                                {row.availableCopies}
                              </span>
                              <span className="text-slate-400"> / {row.totalCopies}</span>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}

                {/* Pagination Bar */}
                <div className="mt-5 flex flex-wrap items-center justify-between gap-4 border-t border-slate-200 pt-4 text-xs text-slate-600">
                  <div className="font-mono tabular-nums">
                    Page {safePage + 1} of {totalPages} · {filteredBooks.length.toLocaleString()} total elements
                  </div>
                  <div className="flex items-center gap-2">
                    <select
                      value={pageSize}
                      onChange={(e) => {
                        setPageSize(Number(e.target.value));
                        setPage(0);
                      }}
                      className="rounded-md border border-slate-300 bg-white px-2 py-1 text-xs text-slate-700"
                    >
                      <option value={20}>20 / page</option>
                      <option value={50}>50 / page</option>
                      <option value={200}>200 / page (max)</option>
                    </select>
                    <button
                      type="button"
                      disabled={safePage === 0}
                      onClick={() => setPage((p) => Math.max(0, p - 1))}
                      className="rounded-md border border-slate-300 px-3 py-1 font-medium text-slate-700 disabled:opacity-40"
                    >
                      Previous
                    </button>
                    <button
                      type="button"
                      disabled={safePage >= totalPages - 1}
                      onClick={() => setPage((p) => Math.min(totalPages - 1, p + 1))}
                      className="rounded-md border border-slate-300 px-3 py-1 font-medium text-slate-700 disabled:opacity-40"
                    >
                      Next
                    </button>
                  </div>
                </div>
              </div>
            </section>
          </div>
        )}

        {activeSection === 'loans' && (
          <div className="grid grid-cols-1 gap-8 lg:grid-cols-12">
            <section className="lg:col-span-4 space-y-6">
              {/* Borrow Form */}
              <div className="rounded-xl border border-slate-200 bg-white p-6">
                <h2 className="text-base font-semibold text-slate-900">Transactional Borrow</h2>
                <p className="mt-1 text-xs text-slate-500">
                  Enforces member status, copy availability, overdue eligibility, and concurrent limits via{' '}
                  <span className="font-mono">@Transactional</span>.
                </p>

                <form onSubmit={handleBorrowBook} className="mt-4 space-y-3">
                  <div>
                    <label className="block text-xs font-medium text-slate-700">ISBN</label>
                    <input
                      type="text"
                      value={borrowIsbn}
                      onChange={(e) => setBorrowIsbn(e.target.value)}
                      className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                    />
                  </div>
                  <div>
                    <label className="block text-xs font-medium text-slate-700">Member Code</label>
                    <input
                      type="text"
                      value={borrowMemberCode}
                      onChange={(e) => setBorrowMemberCode(e.target.value)}
                      className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                    />
                  </div>
                  <div className="grid grid-cols-2 gap-3">
                    <div>
                      <label className="block text-xs font-medium text-slate-700">Loan Days</label>
                      <input
                        type="text"
                        value={borrowDays}
                        onChange={(e) => setBorrowDays(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                      />
                    </div>
                    <div>
                      <label className="block text-xs font-medium text-slate-700">Borrow Date</label>
                      <input
                        type="text"
                        value={borrowDate}
                        onChange={(e) => setBorrowDate(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
                      />
                    </div>
                  </div>
                  <button
                    type="submit"
                    className="flex w-full items-center justify-center gap-2 rounded-lg bg-slate-900 px-4 py-2.5 text-xs font-medium text-white hover:bg-slate-800"
                  >
                    <Play className="h-3.5 w-3.5" />
                    Execute Borrow Transaction
                  </button>
                </form>

                {loanFeedback && (
                  <div
                    className={`mt-4 flex items-start gap-2 rounded-lg border p-3 text-xs ${
                      loanFeedback.kind === 'success'
                        ? 'border-emerald-200 bg-emerald-50 text-emerald-900'
                        : loanFeedback.kind === 'warn'
                          ? 'border-amber-200 bg-amber-50 text-amber-900'
                          : 'border-red-200 bg-red-50 text-red-900'
                    }`}
                  >
                    {loanFeedback.kind === 'success' ? (
                      <Check className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                    ) : (
                      <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                    )}
                    <span>{loanFeedback.text}</span>
                  </div>
                )}
              </div>

              {/* Register Member Form */}
              <div className="rounded-xl border border-slate-200 bg-white p-6">
                <h3 className="text-sm font-semibold text-slate-900">Register MemberEntity</h3>
                <form onSubmit={handleRegisterMember} className="mt-3 space-y-3">
                  <div className="grid grid-cols-2 gap-3">
                    <div>
                      <label className="block text-xs font-medium text-slate-700">Code</label>
                      <input
                        type="text"
                        value={memberCodeInput}
                        onChange={(e) => setMemberCodeInput(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900"
                      />
                    </div>
                    <div>
                      <label className="block text-xs font-medium text-slate-700">Max Loans</label>
                      <input
                        type="text"
                        value={memberMaxLoansInput}
                        onChange={(e) => setMemberMaxLoansInput(e.target.value)}
                        className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-xs text-slate-900"
                      />
                    </div>
                  </div>
                  <div>
                    <label className="block text-xs font-medium text-slate-700">Full Name</label>
                    <input
                      type="text"
                      value={memberNameInput}
                      onChange={(e) => setMemberNameInput(e.target.value)}
                      className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-xs text-slate-900"
                    />
                  </div>
                  <div>
                    <label className="block text-xs font-medium text-slate-700">Email</label>
                    <input
                      type="text"
                      value={memberEmailInput}
                      onChange={(e) => setMemberEmailInput(e.target.value)}
                      className="mt-1 w-full rounded-lg border border-slate-300 px-3 py-2 text-xs text-slate-900"
                    />
                  </div>
                  <button
                    type="submit"
                    className="w-full rounded-lg border border-slate-300 bg-white px-4 py-2 text-xs font-medium text-slate-900 hover:bg-slate-50"
                  >
                    Save Member
                  </button>
                </form>
              </div>
            </section>

            {/* Right Column: Active & Overdue Loans + Members */}
            <section className="lg:col-span-8 space-y-6">
              <div className="rounded-xl border border-slate-200 bg-white p-6">
                <div className="flex flex-wrap items-center justify-between gap-4">
                  <div>
                    <h2 className="text-base font-semibold text-slate-900">Active & Overdue Loans</h2>
                    <p className="mt-0.5 text-xs text-slate-500">
                      Fetched with <span className="font-mono">JOIN FETCH l.book JOIN FETCH l.member</span> (
                      <span className="font-mono">FetchType.LAZY</span> safe)
                    </p>
                  </div>
                  <div className="flex items-center gap-3">
                    <label className="flex items-center gap-2 text-xs text-slate-600">
                      <span>As-Of Date</span>
                      <input
                        type="date"
                        value={referenceDate}
                        onChange={(e) => setReferenceDate(e.target.value)}
                        className="rounded-md border border-slate-300 px-2 py-1 font-mono text-xs text-slate-900"
                      />
                    </label>
                    <div className="flex items-center gap-1 rounded-lg bg-slate-100 p-1">
                      {(
                        [
                          ['active', 'Active'],
                          ['overdue', 'Overdue'],
                          ['all', 'All'],
                        ] as const
                      ).map(([mode, label]) => (
                        <button
                          key={mode}
                          type="button"
                          onClick={() => setLoanFilterView(mode)}
                          className={`rounded-md px-3 py-1 text-xs font-medium transition-colors ${
                            loanFilterView === mode
                              ? 'bg-white text-slate-900 shadow-sm'
                              : 'text-slate-600 hover:text-slate-900'
                          }`}
                        >
                          {label}
                        </button>
                      ))}
                    </div>
                  </div>
                </div>

                {displayedLoans.length === 0 ? (
                  <div className="mt-6 rounded-lg border border-slate-200 bg-slate-50 p-8 text-center text-xs text-slate-500">
                    {simulateDbFailure
                      ? 'Simulated DataAccessException active — returned Page.empty().'
                      : 'No loans match the selected status filter.'}
                  </div>
                ) : (
                  <div className="mt-5 overflow-x-auto">
                    <table className="w-full border-collapse text-left text-xs">
                      <thead>
                        <tr className="border-b border-slate-200 text-slate-500">
                          <th className="py-2.5 pr-4 font-medium">Loan</th>
                          <th className="py-2.5 pr-4 font-medium">Book & ISBN</th>
                          <th className="py-2.5 pr-4 font-medium">Member</th>
                          <th className="py-2.5 pr-4 font-medium">Due Date</th>
                          <th className="py-2.5 pr-4 text-right font-medium">Overdue / Fine</th>
                          <th className="py-2.5 text-right font-medium">Action</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100">
                        {displayedLoans.map((loan) => {
                          const overdueDays =
                            loan.status === 'ACTIVE' && loan.dueDate < referenceDate
                              ? daysBetween(loan.dueDate, referenceDate)
                              : 0;
                          return (
                            <tr key={loan.id} className="hover:bg-slate-50">
                              <td className="py-2.5 pr-4 font-mono tabular-nums text-slate-700">
                                #{loan.id} · {loan.status}
                              </td>
                              <td className="py-2.5 pr-4">
                                <div className="font-medium text-slate-900">{loan.bookTitle}</div>
                                <div className="font-mono text-[11px] text-slate-500">{loan.isbnNormalized}</div>
                              </td>
                              <td className="py-2.5 pr-4">
                                <div className="text-slate-900">{loan.memberName}</div>
                                <div className="font-mono text-[11px] text-slate-500">{loan.memberCode}</div>
                              </td>
                              <td className="py-2.5 pr-4 font-mono tabular-nums text-slate-700">
                                {loan.dueDate}
                              </td>
                              <td className="py-2.5 pr-4 text-right font-mono tabular-nums">
                                {loan.status === 'RETURNED' ? (
                                  <span className="text-slate-700">${loan.fineAccrued.toFixed(2)}</span>
                                ) : overdueDays > 0 ? (
                                  <span className="font-semibold text-red-700">{overdueDays}d overdue</span>
                                ) : (
                                  <span className="text-emerald-700">On time</span>
                                )}
                              </td>
                              <td className="py-2.5 text-right">
                                {loan.status === 'ACTIVE' ? (
                                  <button
                                    type="button"
                                    onClick={() => handleReturnLoan(loan.id)}
                                    className="rounded-md bg-slate-900 px-3 py-1 text-xs font-medium text-white hover:bg-slate-800"
                                  >
                                    Return
                                  </button>
                                ) : (
                                  <span className="font-mono text-[11px] text-slate-400">
                                    {loan.returnedDate}
                                  </span>
                                )}
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>

              {/* Members Table */}
              <div className="rounded-xl border border-slate-200 bg-white p-6">
                <h3 className="text-sm font-semibold text-slate-900">Registered Members</h3>
                <div className="mt-4 overflow-x-auto">
                  <table className="w-full border-collapse text-left text-xs">
                    <thead>
                      <tr className="border-b border-slate-200 text-slate-500">
                        <th className="py-2 pr-4 font-medium">Code</th>
                        <th className="py-2 pr-4 font-medium">Name & Email</th>
                        <th className="py-2 pr-4 font-medium">Status</th>
                        <th className="py-2 text-right font-medium">Loan Limit</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100">
                      {members.map((m) => (
                        <tr key={m.memberCode}>
                          <td className="py-2 pr-4 font-mono text-slate-900">{m.memberCode}</td>
                          <td className="py-2 pr-4">
                            <span className="font-medium text-slate-900">{m.fullName}</span>
                            <span className="mx-1.5 text-slate-300">·</span>
                            <span className="text-slate-500">{m.email}</span>
                          </td>
                          <td className="py-2 pr-4">
                            <span className={m.active ? 'text-emerald-700' : 'text-red-700'}>
                              {m.active ? 'Active' : 'Inactive'}
                            </span>
                          </td>
                          <td className="py-2 text-right font-mono tabular-nums text-slate-700">
                            {m.maxConcurrentLoans ?? LOAN_POLICY.maxActiveLoansPerMember}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            </section>
          </div>
        )}

        {activeSection === 'jpql' && (
          <div className="space-y-8">
            <section className="rounded-xl border border-slate-200 bg-white p-6">
              <h2 className="text-base font-semibold text-slate-900">
                Entity Table Indexes (books · members · loans)
              </h2>
              <p className="mt-1 text-xs text-slate-500">
                All <span className="font-mono">@ManyToOne</span> and <span className="font-mono">@OneToMany</span>{' '}
                associations strictly use <span className="font-mono">FetchType.LAZY</span>.
              </p>
              <div className="mt-4 overflow-x-auto">
                <table className="w-full border-collapse text-left text-xs">
                  <thead>
                    <tr className="border-b border-slate-200 text-slate-500">
                      <th className="py-2.5 pr-4 font-medium">Table</th>
                      <th className="py-2.5 pr-4 font-medium">Index Name</th>
                      <th className="py-2.5 pr-4 font-medium">Columns</th>
                      <th className="py-2.5 pr-4 font-medium">Constraint</th>
                      <th className="py-2.5 font-medium">Query Alignment</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {TABLE_INDEXES.map((idx) => (
                      <tr key={idx.name}>
                        <td className="py-2.5 pr-4 font-mono text-slate-600">{idx.table}</td>
                        <td className="py-2.5 pr-4 font-mono text-slate-900">{idx.name}</td>
                        <td className="py-2.5 pr-4 font-mono text-slate-700">{idx.columns}</td>
                        <td className="py-2.5 pr-4 font-mono text-slate-600">{idx.uniqueness}</td>
                        <td className="py-2.5 text-slate-600">{idx.purpose}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>

            <section className="space-y-4">
              <h2 className="text-base font-semibold text-slate-900">Custom @Query JPQL Methods</h2>
              <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
                {JPQL_QUERIES.map((q) => (
                  <div key={q.method} className="rounded-xl border border-slate-200 bg-white p-5">
                    <div className="flex items-center justify-between gap-2 text-xs">
                      <span className="font-mono font-semibold text-slate-900">{q.method}</span>
                      <span className="font-mono text-slate-500">{q.returns}</span>
                    </div>
                    <pre className="mt-3 overflow-x-auto rounded-lg bg-slate-900 p-4 font-mono text-[11px] leading-relaxed text-slate-100">
                      {q.jpql}
                    </pre>
                  </div>
                ))}
              </div>
            </section>
          </div>
        )}

        {activeSection === 'config' && (
          <section className="rounded-xl border border-slate-200 bg-white p-6">
            <div className="flex flex-wrap items-center justify-between gap-4">
              <div>
                <h2 className="text-base font-semibold text-slate-900">
                  Externalized Configuration (application.yml)
                </h2>
                <p className="mt-1 text-xs text-slate-500">
                  Zero credentials, limits, or fine policies hardcoded in Java source. All values resolve via{' '}
                  <span className="font-mono">${'{ENV_VAR:default}'}</span>.
                </p>
              </div>
              <input
                type="text"
                value={configFilter}
                onChange={(e) => setConfigFilter(e.target.value)}
                placeholder="Filter key or env var..."
                className="w-64 rounded-lg border border-slate-300 px-3 py-2 text-xs text-slate-900 focus:border-slate-900 focus:outline-none"
              />
            </div>

            <div className="mt-4 overflow-x-auto">
              <table className="w-full border-collapse text-left text-xs">
                <thead>
                  <tr className="border-b border-slate-200 text-slate-500">
                    <th className="py-2.5 pr-4 font-medium">YAML Property</th>
                    <th className="py-2.5 pr-4 font-medium">Environment Variable</th>
                    <th className="py-2.5 pr-4 font-medium">Default Value</th>
                    <th className="py-2.5 font-medium">Subsystem</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {filteredConfig.map((item) => (
                    <tr key={item.key}>
                      <td className="py-2.5 pr-4 font-mono text-slate-900">{item.key}</td>
                      <td className="py-2.5 pr-4 font-mono text-slate-700">{item.env}</td>
                      <td className="py-2.5 pr-4 font-mono text-slate-600">{item.defaultVal}</td>
                      <td className="py-2.5 text-slate-600">{item.scope}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
        )}

        {activeSection === 'tests' && (
          <div className="space-y-6">
            <section className="rounded-xl border border-slate-200 bg-white p-6">
              <h2 className="text-base font-semibold text-slate-900">Maven Commands</h2>
              <div className="mt-4 grid grid-cols-1 gap-4 md:grid-cols-2">
                {[
                  { id: 'test', label: 'Run @DataJpaTest & Resilience Suites', cmd: 'mvn test' },
                  { id: 'run', label: 'Start Spring Boot Application', cmd: 'mvn spring-boot:run' },
                ].map((item) => (
                  <div key={item.id} className="rounded-lg border border-slate-200 bg-slate-50 p-4">
                    <div className="text-xs font-medium text-slate-600">{item.label}</div>
                    <div className="mt-2 flex items-center justify-between gap-2 rounded-md bg-slate-900 px-3 py-2 font-mono text-xs text-slate-100">
                      <span>{item.cmd}</span>
                      <button
                        type="button"
                        onClick={() => copyCommand(item.id, item.cmd)}
                        className="inline-flex items-center gap-1 text-[11px] text-slate-300 hover:text-white"
                      >
                        {copiedKey === item.id ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />}
                        {copiedKey === item.id ? 'Copied' : 'Copy'}
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            </section>

            <section className="space-y-4">
              {TEST_SUITES.map((suite) => (
                <div key={suite.file} className="rounded-xl border border-slate-200 bg-white p-6">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <h3 className="font-mono text-xs font-semibold text-slate-900">{suite.file}</h3>
                    <span className="text-xs text-slate-500">{suite.annotation}</span>
                  </div>
                  <ul className="mt-3 list-disc space-y-1.5 pl-5 text-xs text-slate-700">
                    {suite.cases.map((c) => (
                      <li key={c}>{c}</li>
                    ))}
                  </ul>
                </div>
              ))}
            </section>
          </div>
        )}
      </main>
    </div>
  );
}
