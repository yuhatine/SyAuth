package com.syauth.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.core.storage.DatabaseType;
import com.syauth.core.storage.JdbcSessionRepository;
import com.syauth.core.storage.StorageExecutor;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SessionServiceTest {

  private static final UUID PLAYER_A = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
  private static final UUID PLAYER_B = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

  private MutableClock clock;
  private Path dbFile;
  private JdbcSessionRepository repository;
  private StorageExecutor executor;
  private SessionService service;

  @BeforeEach
  void setUp(@TempDir Path tempDir) {
    clock = new MutableClock(Instant.ofEpochMilli(1_700_000_000_000L));
    dbFile = tempDir.resolve("sessions.db");
    var source =
        (com.syauth.core.storage.ConnectionSource)
            () -> DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
    repository = new JdbcSessionRepository(source, DatabaseType.SQLITE);
    executor = new StorageExecutor(repository);
    service = new SessionService(repository, executor, clock, Logger.getAnonymousLogger());
  }

  @AfterEach
  void tearDown() {
    if (executor != null) {
      executor.close();
    }
  }

  @Test
  void createThenValidateReturnsActiveSession() throws Exception {
    SessionService.Issued issued =
        service.create(42L, PLAYER_A, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);
    assertNotNull(issued);
    assertNotNull(issued.token());
    assertEquals(42L, issued.session().accountId());
    assertEquals(PLAYER_A, issued.session().playerUuid());
    long expectedExpiry = clock.millis() + Duration.ofMinutes(30).toMillis();
    assertEquals(expectedExpiry, issued.session().expiresAt());

    Optional<SessionRecord> found = service.findValid(PLAYER_A).get(5, TimeUnit.SECONDS);
    assertTrue(found.isPresent());
    assertEquals(42L, found.get().accountId());
    assertEquals(expectedExpiry, found.get().expiresAt());
    assertTrue(found.get().isValidAt(clock.millis()));
  }

  @Test
  void tokenIsStoredOnlyAsSha256Hash() throws Exception {
    SessionService.Issued issued =
        service.create(7L, PLAYER_A, Duration.ofMinutes(10)).get(5, TimeUnit.SECONDS);
    String stored = readStoredHash(PLAYER_A);
    assertEquals(SessionService.hashToken(issued.token()), stored);
    assertNotEquals(issued.token(), stored);
    assertEquals(64, stored.length());
    assertFalse(stored.contains(issued.token()));
  }

  @Test
  void secondLoginReplacesSessionAndInvalidatesOldTokenHash() throws Exception {
    SessionService.Issued first =
        service.create(7L, PLAYER_A, Duration.ofMinutes(10)).get(5, TimeUnit.SECONDS);
    String firstHash = readStoredHash(PLAYER_A);
    SessionService.Issued second =
        service.create(7L, PLAYER_A, Duration.ofMinutes(20)).get(5, TimeUnit.SECONDS);
    String secondHash = readStoredHash(PLAYER_A);
    assertNotEquals(first.token(), second.token());
    assertNotEquals(firstHash, secondHash);
    assertEquals(SessionService.hashToken(second.token()), secondHash);
    assertEquals(1, countSessionRows(), "one row per player identity");
  }

  @Test
  void expiredSessionIsRejectedWithoutSilentExtension() throws Exception {
    service.create(7L, PLAYER_A, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);
    clock.advance(Duration.ofMinutes(30).plusMillis(1));
    Optional<SessionRecord> found = service.findValid(PLAYER_A).get(5, TimeUnit.SECONDS);
    assertTrue(found.isEmpty());
  }

  @Test
  void revokeInvalidatesSessionAndReplayIsImpossible() throws Exception {
    service.create(7L, PLAYER_A, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);
    assertTrue(service.revoke(PLAYER_A).get(5, TimeUnit.SECONDS));
    assertTrue(service.findValid(PLAYER_A).get(5, TimeUnit.SECONDS).isEmpty());
    // Revoking again is a no-op.
    assertFalse(service.revoke(PLAYER_A).get(5, TimeUnit.SECONDS));
  }

  @Test
  void revokeAllForAccountRevokesEverySessionOfThatAccount() throws Exception {
    service.create(99L, PLAYER_A, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);
    service.create(99L, PLAYER_B, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);
    service.create(100L, UUID.randomUUID(), Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);

    int revoked = service.revokeAllForAccount(99L).get(5, TimeUnit.SECONDS);
    assertEquals(2, revoked);
    assertTrue(service.findValid(PLAYER_A).get(5, TimeUnit.SECONDS).isEmpty());
    assertTrue(service.findValid(PLAYER_B).get(5, TimeUnit.SECONDS).isEmpty());
  }

  @Test
  void touchUpdatesActivityAndSlidesExpiryOnlyWhenRequested() throws Exception {
    service.create(7L, PLAYER_A, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);
    long initialExpiry = readExpiry(PLAYER_A);
    clock.advance(Duration.ofMinutes(10));

    assertTrue(service.touch(PLAYER_A, false, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS));
    assertEquals(initialExpiry, readExpiry(PLAYER_A), "no silent extension without refresh");
    assertEquals(clock.millis(), readLastActivity(PLAYER_A));

    clock.advance(Duration.ofMinutes(10));
    assertTrue(service.touch(PLAYER_A, true, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS));
    assertEquals(clock.millis() + Duration.ofMinutes(30).toMillis(), readExpiry(PLAYER_A));
  }

  @Test
  void refreshDoesNotReviveAnAlreadyExpiredSession() throws Exception {
    service.create(7L, PLAYER_A, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS);
    clock.advance(Duration.ofMinutes(31));
    assertFalse(service.touch(PLAYER_A, true, Duration.ofMinutes(30)).get(5, TimeUnit.SECONDS));
    assertTrue(service.findValid(PLAYER_A).get(5, TimeUnit.SECONDS).isEmpty());
  }

  @Test
  void purgeExpiredDeletesOnlyOldExpiredRows() throws Exception {
    service.create(7L, PLAYER_A, Duration.ofMinutes(10)).get(5, TimeUnit.SECONDS);
    clock.advance(Duration.ofMinutes(11));
    service.create(8L, PLAYER_B, Duration.ofMinutes(60)).get(5, TimeUnit.SECONDS);

    int deleted = service.purgeExpired(Duration.ZERO).get(5, TimeUnit.SECONDS);
    assertEquals(1, deleted);
    assertEquals(1, countSessionRows());
    assertTrue(service.findValid(PLAYER_B).get(5, TimeUnit.SECONDS).isPresent());
  }

  @Test
  void concurrentSessionCreationLeavesSingleRow() throws Exception {
    List<CompletableFuture<SessionService.Issued>> futures = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      futures.add(service.create(7L, PLAYER_A, Duration.ofMinutes(30)));
    }
    CompletableFuture.allOf(futures.toArray(new CompletableFuture<?>[0])).get(10, TimeUnit.SECONDS);
    assertEquals(1, countSessionRows());
    assertTrue(service.findValid(PLAYER_A).get(5, TimeUnit.SECONDS).isPresent());
  }

  @Test
  void rejectsNonPositiveTtl() {
    assertThrows(IllegalArgumentException.class, () -> service.create(1L, PLAYER_A, Duration.ZERO));
  }

  @Test
  void generatedTokensAreUniqueAndLongEnough() {
    String a = SessionService.generateToken();
    String b = SessionService.generateToken();
    assertNotEquals(a, b);
    assertTrue(a.length() >= 40);
    assertFalse(a.contains("="));
  }

  private String readStoredHash(UUID uuid) throws Exception {
    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
        PreparedStatement stmt =
            conn.prepareStatement(
                "SELECT session_token_hash FROM syauth_sessions WHERE player_uuid = ?")) {
      stmt.setString(1, uuid.toString());
      try (ResultSet rs = stmt.executeQuery()) {
        assertTrue(rs.next());
        return rs.getString(1);
      }
    }
  }

  private long readExpiry(UUID uuid) throws Exception {
    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
        PreparedStatement stmt =
            conn.prepareStatement("SELECT expires_at FROM syauth_sessions WHERE player_uuid = ?")) {
      stmt.setString(1, uuid.toString());
      try (ResultSet rs = stmt.executeQuery()) {
        assertTrue(rs.next());
        return rs.getLong(1);
      }
    }
  }

  private long readLastActivity(UUID uuid) throws Exception {
    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
        PreparedStatement stmt =
            conn.prepareStatement(
                "SELECT last_activity FROM syauth_sessions WHERE player_uuid = ?")) {
      stmt.setString(1, uuid.toString());
      try (ResultSet rs = stmt.executeQuery()) {
        assertTrue(rs.next());
        return rs.getLong(1);
      }
    }
  }

  private int countSessionRows() throws Exception {
    try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
        PreparedStatement stmt = conn.prepareStatement("SELECT COUNT(*) FROM syauth_sessions");
        ResultSet rs = stmt.executeQuery()) {
      return rs.next() ? rs.getInt(1) : -1;
    }
  }

  private static final class MutableClock extends Clock {
    private Instant now;

    MutableClock(Instant start) {
      this.now = start;
    }

    void advance(Duration duration) {
      this.now = now.plus(duration);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public long millis() {
      return now.toEpochMilli();
    }
  }
}
