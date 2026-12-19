package com.syauth.core.bedrock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.core.account.Account;
import com.syauth.core.account.AccountPlatform;
import com.syauth.core.account.AccountService;
import com.syauth.core.account.LoginResult;
import com.syauth.core.account.NameValidator;
import com.syauth.core.account.NewAccount;
import com.syauth.core.account.PasswordPolicy;
import com.syauth.core.account.RegisterResult;
import com.syauth.core.crypto.Argon2idHasher;
import com.syauth.core.crypto.HashParams;
import com.syauth.core.crypto.HashService;
import com.syauth.core.storage.AccountRepository;
import com.syauth.core.storage.SqliteAccountRepository;
import com.syauth.core.storage.StorageException;
import com.syauth.core.storage.StorageExecutor;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BedrockAuthTest {

  private static final String BEDROCK_UUID = "00000000-0000-0000-0000-000000000001";
  private static final String OTHER_BEDROCK_UUID = "00000000-0000-0000-0000-000000000002";

  private SqliteAccountRepository repository;
  private StorageExecutor storageExecutor;
  private HashService hashService;
  private AccountService service;
  private Path dbFile;

  @BeforeEach
  void setUp(@TempDir Path tempDir) {
    this.dbFile = tempDir.resolve("bedrock.db");
    repository = new SqliteAccountRepository(dbFile);
    storageExecutor = new StorageExecutor(repository);
    hashService = new HashService(new Argon2idHasher(new HashParams(64, 1, 1, 16, 32)), 2, 8);
    service =
        new AccountService(
            repository,
            storageExecutor,
            hashService,
            new NameValidator("^[A-Za-z0-9_]{3,16}$"),
            new PasswordPolicy(8, 64),
            Clock.fixed(Instant.ofEpochMilli(1700000000000L), ZoneOffset.UTC),
            true);
  }

  @AfterEach
  void tearDown() {
    if (hashService != null) {
      hashService.close();
    }
    if (storageExecutor != null) {
      storageExecutor.close();
    }
    if (repository != null) {
      repository.close();
    }
  }

  private BedrockAuthOutcome call(String name, String uuid) {
    return service.bedrockAuthenticate(name, uuid, "203.0.113.10", true, true, 0, 32).join();
  }

  @Test
  void autoRegistersNewBedrockAccountWithHashedRandomCredentials() {
    BedrockAuthOutcome outcome = call(".Steve", BEDROCK_UUID);
    BedrockAuthOutcome.AutoRegistered registered =
        assertInstanceOf(BedrockAuthOutcome.AutoRegistered.class, outcome);
    Account account = registered.account();

    assertEquals(".steve", account.nameLower());
    assertEquals(".Steve", account.realName());
    assertEquals(BEDROCK_UUID, account.uuid());
    assertEquals(AccountPlatform.BEDROCK, account.platform());
    assertTrue(account.bedrock());
    assertNotNull(account.lastLoginAt());
    assertTrue(
        account.passwordHash().startsWith("$argon2id$"),
        "generated password must be hashed with Argon2id");
    assertFalse(account.passwordHash().contains(".Steve"), "hash must not embed the username");
    assertTrue(service.isBedrockAccount(".Steve").join());
    assertFalse(service.isBedrockAccount("javaPlayer").join());
  }

  @Test
  void existingBedrockAccountIsAutoLoggedInOnNextJoin() {
    BedrockAuthOutcome.AutoRegistered first =
        assertInstanceOf(BedrockAuthOutcome.AutoRegistered.class, call(".Alex", BEDROCK_UUID));
    assertNotNull(first.account().lastLoginAt());

    BedrockAuthOutcome second = call(".Alex", BEDROCK_UUID);
    BedrockAuthOutcome.ExistingAuthenticated login =
        assertInstanceOf(BedrockAuthOutcome.ExistingAuthenticated.class, second);
    assertEquals(first.account().id(), login.account().id());
    assertEquals(BEDROCK_UUID, login.account().uuid());
  }

  @Test
  void autoLoginDisabledReturnsExistingNotAutoLoggedIn() {
    call(".Alex", BEDROCK_UUID);
    BedrockAuthOutcome outcome =
        service
            .bedrockAuthenticate(".Alex", BEDROCK_UUID, "203.0.113.10", true, false, 0, 32)
            .join();
    BedrockAuthOutcome.ExistingNotAutoLoggedIn existing =
        assertInstanceOf(BedrockAuthOutcome.ExistingNotAutoLoggedIn.class, outcome);
    assertEquals(BEDROCK_UUID, existing.account().uuid());
  }

  @Test
  void autoRegisterDisabledReturnsNotRegisteredAndStoresNothing() {
    BedrockAuthOutcome outcome =
        service
            .bedrockAuthenticate(".Newbie", BEDROCK_UUID, "203.0.113.10", false, true, 0, 32)
            .join();
    assertInstanceOf(BedrockAuthOutcome.NotRegistered.class, outcome);
    assertFalse(service.isRegistered(".Newbie").join());
  }

  @Test
  void existingBedrockUuidAuthenticatesEvenWhenVisibleNameDiffers() {
    call(".Alex", BEDROCK_UUID);
    BedrockAuthOutcome outcome = call(".AlexRenamed", BEDROCK_UUID);
    BedrockAuthOutcome.ExistingAuthenticated login =
        assertInstanceOf(BedrockAuthOutcome.ExistingAuthenticated.class, outcome);
    assertEquals(".alex", login.account().nameLower());
    assertFalse(service.isRegistered(".AlexRenamed").join());
  }

  @Test
  void javaOwnedUsernameIsNeverAuthenticatedToBedrockPlayer() {
    char[] javaPassword = "SuperSecret9".toCharArray();
    RegisterResult reg = service.register("Steve", "198.51.100.1", javaPassword).join();
    assertInstanceOf(RegisterResult.Success.class, reg);

    BedrockAuthOutcome outcome = call("Steve", BEDROCK_UUID);
    BedrockAuthOutcome.NameCollision collision =
        assertInstanceOf(BedrockAuthOutcome.NameCollision.class, outcome);
    assertEquals(AccountPlatform.JAVA, collision.existing().platform());
    assertNull(collision.existing().uuid());

    Optional<Account> stored = repository.findByNameLower("steve");
    assertTrue(stored.isPresent());
    assertFalse(stored.get().bedrock());
    assertNull(stored.get().uuid());

    // The Java owner can still authenticate with the original password.
    LoginResult login = service.login("Steve", "198.51.100.1", "SuperSecret9".toCharArray()).join();
    assertInstanceOf(LoginResult.Success.class, login);
  }

  @Test
  void bedrockUsernameOwnedByDifferentBedrockIdentityIsCollision() {
    call("Steve", BEDROCK_UUID);
    BedrockAuthOutcome outcome = call("Steve", OTHER_BEDROCK_UUID);
    BedrockAuthOutcome.NameCollision collision =
        assertInstanceOf(BedrockAuthOutcome.NameCollision.class, outcome);
    assertEquals(BEDROCK_UUID, collision.existing().uuid());
  }

  @Test
  void repeatedJoinsCannotCreateDuplicateAccounts() {
    call(".Alex", BEDROCK_UUID);
    call(".Alex", BEDROCK_UUID);
    call(".Alex", BEDROCK_UUID);
    assertTrue(service.isRegistered(".Alex").join());

    long count = 0;
    try (var connection =
            java.sql.DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
        var stmt = connection.createStatement();
        var rs = stmt.executeQuery("SELECT COUNT(*) FROM accounts;")) {
      assertTrue(rs.next());
      count = rs.getLong(1);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
    assertEquals(1L, count);
  }

  @Test
  void invalidBedrockNamesAndIdsFailClosed() {
    assertInstanceOf(BedrockAuthOutcome.Failure.class, call("has space", BEDROCK_UUID));
    assertInstanceOf(BedrockAuthOutcome.Failure.class, call("x".repeat(33), BEDROCK_UUID));
    assertInstanceOf(BedrockAuthOutcome.Failure.class, call(".Alex", " "));
  }

  @Test
  void ipLimitBlocksAutoRegistration() {
    BedrockAuthOutcome first =
        service
            .bedrockAuthenticate(".First", BEDROCK_UUID, "203.0.113.50", true, true, 1, 32)
            .join();
    assertInstanceOf(BedrockAuthOutcome.AutoRegistered.class, first);

    BedrockAuthOutcome second =
        service
            .bedrockAuthenticate(".Second", OTHER_BEDROCK_UUID, "203.0.113.50", true, true, 1, 32)
            .join();
    BedrockAuthOutcome.IpLimit limit = assertInstanceOf(BedrockAuthOutcome.IpLimit.class, second);
    assertEquals(1, limit.maxAccountsPerIp());
    assertFalse(service.isRegistered(".Second").join());
  }

  @Test
  void storageFailureFailsClosed() {
    this.storageExecutor.close();
    BedrockAuthOutcome outcome = call(".Alex", BEDROCK_UUID);
    BedrockAuthOutcome.Failure failure =
        assertInstanceOf(BedrockAuthOutcome.Failure.class, outcome);
    assertTrue(failure.reason().startsWith("Storage error"));
  }

  @Test
  void customPasswordLengthIsHonoured() {
    BedrockAuthOutcome outcome =
        service
            .bedrockAuthenticate(".LongPass", BEDROCK_UUID, "203.0.113.10", true, true, 0, 48)
            .join();
    assertInstanceOf(BedrockAuthOutcome.AutoRegistered.class, outcome);
  }

  @Test
  void legacyNullUuidAccountBlocksBedrockTakeover() {
    repository.insert(
        new NewAccount("legacy", "Legacy", "$argon2id$legacy-hash", 1000L, "1.2.3.4"));
    assertEquals(Optional.empty(), repository.findByUuid(BEDROCK_UUID));

    BedrockAuthOutcome outcome = call("Legacy", BEDROCK_UUID);
    BedrockAuthOutcome.NameCollision collision =
        assertInstanceOf(BedrockAuthOutcome.NameCollision.class, outcome);
    assertNull(collision.existing().uuid());
    assertFalse(collision.existing().bedrock());
  }

  private record RecordingRepository(AccountRepository delegate, List<String> calls)
      implements AccountRepository {
    @Override
    public Optional<Account> findByNameLower(String nameLower) {
      calls.add("findByNameLower");
      return delegate.findByNameLower(nameLower);
    }

    @Override
    public Optional<Account> findByUuid(String uuid) {
      calls.add("findByUuid");
      throw new StorageException("Simulated lookup failure");
    }

    @Override
    public boolean insert(NewAccount account) {
      return delegate.insert(account);
    }

    @Override
    public boolean updatePasswordHash(String nameLower, String phcHash) {
      return delegate.updatePasswordHash(nameLower, phcHash);
    }

    @Override
    public void recordLogin(String nameLower, long atMillis, String ip) {
      delegate.recordLogin(nameLower, atMillis, ip);
    }

    @Override
    public boolean delete(String nameLower) {
      return delegate.delete(nameLower);
    }

    @Override
    public void close() {
      delegate.close();
    }
  }

  @Test
  void uuidLookupFailureCompletesWithFailureOutcome() {
    List<String> calls = new CopyOnWriteArrayList<>();
    RecordingRepository recording = new RecordingRepository(repository, calls);
    StorageExecutor ownExecutor = new StorageExecutor(recording);
    AccountService failingService =
        new AccountService(
            recording,
            ownExecutor,
            hashService,
            new NameValidator("^[A-Za-z0-9_]{3,16}$"),
            new PasswordPolicy(8, 64),
            Clock.fixed(Instant.ofEpochMilli(1700000000000L), ZoneOffset.UTC),
            true);
    BedrockAuthOutcome outcome =
        failingService
            .bedrockAuthenticate(".Alex", BEDROCK_UUID, "203.0.113.10", true, true, 0, 32)
            .join();
    BedrockAuthOutcome.Failure failure =
        assertInstanceOf(BedrockAuthOutcome.Failure.class, outcome);
    assertTrue(failure.reason().contains("Simulated lookup failure"));
    assertTrue(calls.contains("findByUuid"));
    ownExecutor.close();
  }
}
