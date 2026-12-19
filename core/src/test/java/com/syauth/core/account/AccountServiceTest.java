package com.syauth.core.account;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.syauth.core.crypto.Argon2idHasher;
import com.syauth.core.crypto.HashParams;
import com.syauth.core.crypto.HashService;
import com.syauth.core.crypto.PasswordHasher;
import com.syauth.core.storage.AccountRepository;
import com.syauth.core.storage.StorageException;
import com.syauth.core.storage.StorageExecutor;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AccountServiceTest {

  private final HashParams fastParams = new HashParams(64, 1, 1, 16, 32);
  private FakeAccountRepository fakeRepository;
  private StorageExecutor storageExecutor;
  private HashService hashService;
  private NameValidator nameValidator;
  private PasswordPolicy passwordPolicy;
  private TestClock clock;
  private AccountService service;

  @BeforeEach
  void setUp() {
    fakeRepository = new FakeAccountRepository();
    storageExecutor = new StorageExecutor(fakeRepository);
    hashService = new HashService(new Argon2idHasher(fastParams), 2, 8);
    nameValidator = new NameValidator("^[A-Za-z0-9_]{3,16}$");
    passwordPolicy = new PasswordPolicy(8, 64);
    clock = new TestClock(1700000000000L);
    service =
        new AccountService(
            fakeRepository,
            storageExecutor,
            hashService,
            nameValidator,
            passwordPolicy,
            clock,
            true);
  }

  @AfterEach
  void tearDown() {
    storageExecutor.close();
    hashService.close();
  }

  @Test
  void registerSuccessReturnsAccountAndZeroesPassword() throws Exception {
    char[] password = "Password123".toCharArray();
    char[] expectedZero = new char[password.length];

    RegisterResult result = service.register("Steve", "192.168.1.10", password).get();

    assertInstanceOf(RegisterResult.Success.class, result);
    Account account = ((RegisterResult.Success) result).account();
    assertEquals("steve", account.nameLower());
    assertEquals("Steve", account.realName());
    assertEquals(1700000000000L, account.registeredAt());
    assertEquals("192.168.1.10", account.registeredIp());
    assertNull(account.lastLoginAt());
    assertNull(account.lastIp());

    assertArrayEquals(expectedZero, password);
  }

  @Test
  void registerRejectsInvalidNameAndZeroesPassword() throws Exception {
    char[] password = "Password123".toCharArray();
    char[] expectedZero = new char[password.length];

    RegisterResult result = service.register("Invalid Name!", "127.0.0.1", password).get();

    assertInstanceOf(RegisterResult.InvalidName.class, result);
    assertArrayEquals(expectedZero, password);
  }

  @Test
  void registerRejectsWeakPasswordAndZeroesPassword() throws Exception {
    char[] password = "short".toCharArray();
    char[] expectedZero = new char[password.length];

    RegisterResult result = service.register("Steve", "127.0.0.1", password).get();

    assertInstanceOf(RegisterResult.PasswordRejected.class, result);
    assertEquals(PasswordIssue.TOO_SHORT, ((RegisterResult.PasswordRejected) result).issue());
    assertArrayEquals(expectedZero, password);
  }

  @Test
  void registerReturnsAlreadyRegisteredWhenAccountExists() throws Exception {
    service.register("Steve", "127.0.0.1", "Password123".toCharArray()).get();

    char[] password = "NewPassword456".toCharArray();
    char[] expectedZero = new char[password.length];

    RegisterResult result = service.register("steve", "127.0.0.1", password).get();

    assertInstanceOf(RegisterResult.AlreadyRegistered.class, result);
    assertArrayEquals(expectedZero, password);
  }

  @Test
  void registerReturnsIpLimitReachedWhenLimitHit() throws Exception {
    char[] p1 = "Password123".toCharArray();
    char[] p2 = "Password123".toCharArray();

    RegisterResult res1 = service.register("user1", "10.0.0.1", p1, 1).get();
    assertInstanceOf(RegisterResult.Success.class, res1);

    RegisterResult res2 = service.register("user2", "10.0.0.1", p2, 1).get();
    assertInstanceOf(RegisterResult.IpLimitReached.class, res2);
    assertEquals(1, ((RegisterResult.IpLimitReached) res2).max());
  }

  @Test
  void loginSuccessUpdatesLoginTimestampAndIpAndZeroesPassword() throws Exception {
    service.register("Steve", "192.168.1.10", "Password123".toCharArray()).get();

    clock.setMillis(1700000050000L);
    char[] password = "Password123".toCharArray();
    char[] expectedZero = new char[password.length];

    LoginResult result = service.login("Steve", "10.0.0.1", password).get();

    assertInstanceOf(LoginResult.Success.class, result);
    Account account = ((LoginResult.Success) result).account();
    assertEquals(1700000050000L, account.lastLoginAt());
    assertEquals("10.0.0.1", account.lastIp());

    assertArrayEquals(expectedZero, password);
  }

  @Test
  void loginReturnsNotRegisteredForUnknownAccount() throws Exception {
    char[] password = "Password123".toCharArray();
    char[] expectedZero = new char[password.length];

    LoginResult result = service.login("UnknownUser", "127.0.0.1", password).get();

    assertInstanceOf(LoginResult.NotRegistered.class, result);
    assertArrayEquals(expectedZero, password);
  }

  @Test
  void loginReturnsWrongPasswordAndZeroesPassword() throws Exception {
    service.register("Steve", "127.0.0.1", "Password123".toCharArray()).get();

    char[] wrongPassword = "WrongPassword999".toCharArray();
    char[] expectedZero = new char[wrongPassword.length];

    LoginResult result = service.login("Steve", "127.0.0.1", wrongPassword).get();

    assertInstanceOf(LoginResult.WrongPassword.class, result);
    assertArrayEquals(expectedZero, wrongPassword);
  }

  @Test
  void caseVariantNamesResolveToSameAccount() throws Exception {
    service.register("Steve", "127.0.0.1", "Password123".toCharArray()).get();

    LoginResult lowerLogin = service.login("steve", "127.0.0.1", "Password123".toCharArray()).get();
    assertInstanceOf(LoginResult.Success.class, lowerLogin);

    LoginResult upperLogin = service.login("STEVE", "127.0.0.1", "Password123".toCharArray()).get();
    assertInstanceOf(LoginResult.Success.class, upperLogin);

    Optional<AccountInfo> info = service.info("sTeVe").get();
    assertTrue(info.isPresent());
    assertEquals("Steve", info.get().realName());
  }

  @Test
  void storeIpFalseStoresNullOnRegisterAndLogin() throws Exception {
    AccountService privacyService =
        new AccountService(
            fakeRepository,
            storageExecutor,
            hashService,
            nameValidator,
            passwordPolicy,
            clock,
            false);

    RegisterResult regResult =
        privacyService.register("Alex", "192.168.1.1", "Password123".toCharArray()).get();
    assertInstanceOf(RegisterResult.Success.class, regResult);
    assertNull(((RegisterResult.Success) regResult).account().registeredIp());

    LoginResult loginResult =
        privacyService.login("Alex", "192.168.1.2", "Password123".toCharArray()).get();
    assertInstanceOf(LoginResult.Success.class, loginResult);
    assertNull(((LoginResult.Success) loginResult).account().lastIp());

    Optional<AccountInfo> info = privacyService.info("Alex").get();
    assertTrue(info.isPresent());
    assertNull(info.get().lastIp());
  }

  @Test
  void loginSucceedsEvenIfRecordLoginThrows() throws Exception {
    fakeRepository.failRecordLogin.set(true);
    service.register("Steve", "127.0.0.1", "Password123".toCharArray()).get();

    LoginResult result = service.login("Steve", "10.0.0.5", "Password123".toCharArray()).get();
    assertInstanceOf(LoginResult.Success.class, result);
  }

  @Test
  void rehashOccursAfterHasherParameterChange() throws Exception {
    // Register with initial fastParams (memory 64)
    service.register("Steve", "127.0.0.1", "Password123".toCharArray()).get();
    String initialHash = fakeRepository.findByNameLower("steve").get().passwordHash();
    assertTrue(initialHash.contains("m=64"));

    // Upgrade hash service with larger memory parameter (memory 128)
    HashService upgradedHashService =
        new HashService(new Argon2idHasher(new HashParams(128, 1, 1, 16, 32)), 2, 8);
    AccountService upgradedService =
        new AccountService(
            fakeRepository,
            storageExecutor,
            upgradedHashService,
            nameValidator,
            passwordPolicy,
            clock,
            true);

    CountDownLatch rehashLatch = new CountDownLatch(1);
    fakeRepository.updatePasswordHashLatch = rehashLatch;

    try {
      LoginResult loginResult =
          upgradedService.login("Steve", "127.0.0.1", "Password123".toCharArray()).get();
      assertInstanceOf(LoginResult.Success.class, loginResult);

      assertTrue(rehashLatch.await(5, java.util.concurrent.TimeUnit.SECONDS));

      String updatedHash = fakeRepository.findByNameLower("steve").get().passwordHash();
      assertTrue(updatedHash.contains("m=128"));
    } finally {
      upgradedHashService.close();
    }
  }

  @Test
  void inFlightRuleReturnsBusyForSimultaneousCalls() throws Exception {
    CountDownLatch slowLookupStarted = new CountDownLatch(1);
    CountDownLatch releaseSlowLookup = new CountDownLatch(1);

    fakeRepository.onLookup =
        () -> {
          slowLookupStarted.countDown();
          try {
            releaseSlowLookup.await();
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        };

    // First call blocks on slow lookup
    CompletableFuture<LoginResult> first =
        service.login("Steve", "127.0.0.1", "Password123".toCharArray());
    slowLookupStarted.await();

    // Second call for same username returns Busy immediately
    char[] secondPassword = "SecondPassword".toCharArray();
    char[] expectedZero = new char[secondPassword.length];

    CompletableFuture<LoginResult> second = service.login("steve", "127.0.0.1", secondPassword);

    LoginResult secondResult = second.get();
    assertInstanceOf(LoginResult.Busy.class, secondResult);
    assertArrayEquals(expectedZero, secondPassword);

    // Unblock first call
    fakeRepository.onLookup = null;
    releaseSlowLookup.countDown();
    first.get();
  }

  @Test
  void changePasswordSuccessWrongPasswordAndPolicyRejection() throws Exception {
    service.register("Steve", "127.0.0.1", "OldPassword1".toCharArray()).get();

    // Wrong old password
    char[] wrongOld = "WrongOldPassword".toCharArray();
    char[] newPwd1 = "NewPassword1".toCharArray();
    ChangeResult wrongRes = service.changePassword("Steve", wrongOld, newPwd1).get();
    assertInstanceOf(ChangeResult.WrongPassword.class, wrongRes);
    assertArrayEquals(new char[wrongOld.length], wrongOld);
    assertArrayEquals(new char[newPwd1.length], newPwd1);

    // Policy rejection on new password
    char[] goodOld = "OldPassword1".toCharArray();
    char[] shortNew = "short".toCharArray();
    ChangeResult rejectRes = service.changePassword("Steve", goodOld, shortNew).get();
    assertInstanceOf(ChangeResult.PasswordRejected.class, rejectRes);
    assertArrayEquals(new char[goodOld.length], goodOld);
    assertArrayEquals(new char[shortNew.length], shortNew);

    // Successful change
    char[] oldValid = "OldPassword1".toCharArray();
    char[] newValid = "BrandNewPassword1".toCharArray();
    ChangeResult successRes = service.changePassword("Steve", oldValid, newValid).get();
    assertInstanceOf(ChangeResult.Success.class, successRes);
    assertArrayEquals(new char[oldValid.length], oldValid);
    assertArrayEquals(new char[newValid.length], newValid);

    // Verify login works with new password, fails with old
    assertInstanceOf(
        LoginResult.Success.class,
        service.login("Steve", "127.0.0.1", "BrandNewPassword1".toCharArray()).get());
    assertInstanceOf(
        LoginResult.WrongPassword.class,
        service.login("Steve", "127.0.0.1", "OldPassword1".toCharArray()).get());
  }

  @Test
  void unregisterSuccessAndWrongPassword() throws Exception {
    service.register("Steve", "127.0.0.1", "Password123".toCharArray()).get();

    // Wrong password fails
    char[] wrong = "WrongPassword".toCharArray();
    UnregisterResult wrongRes = service.unregister("Steve", wrong).get();
    assertInstanceOf(UnregisterResult.WrongPassword.class, wrongRes);
    assertArrayEquals(new char[wrong.length], wrong);
    assertTrue(service.isRegistered("Steve").get());

    // Correct password unregisters
    char[] correct = "Password123".toCharArray();
    UnregisterResult successRes = service.unregister("Steve", correct).get();
    assertInstanceOf(UnregisterResult.Success.class, successRes);
    assertArrayEquals(new char[correct.length], correct);
    assertFalse(service.isRegistered("Steve").get());

    // Unregister non-existent account returns NotRegistered
    char[] pwd = "Password123".toCharArray();
    UnregisterResult notRegRes = service.unregister("Steve", pwd).get();
    assertInstanceOf(UnregisterResult.NotRegistered.class, notRegRes);
    assertArrayEquals(new char[pwd.length], pwd);
  }

  @Test
  void adminSetPasswordAndAdminDelete() throws Exception {
    service.register("Steve", "127.0.0.1", "Password123".toCharArray()).get();

    // Admin set password rejected by policy
    char[] badAdminPwd = "short".toCharArray();
    AdminSetPasswordResult policyFail = service.adminSetPassword("Steve", badAdminPwd).get();
    assertInstanceOf(AdminSetPasswordResult.PasswordRejected.class, policyFail);
    assertArrayEquals(new char[badAdminPwd.length], badAdminPwd);

    // Admin set password success
    char[] newAdminPwd = "AdminAssignedPassword123".toCharArray();
    AdminSetPasswordResult setSuccess = service.adminSetPassword("Steve", newAdminPwd).get();
    assertInstanceOf(AdminSetPasswordResult.Success.class, setSuccess);
    assertArrayEquals(new char[newAdminPwd.length], newAdminPwd);

    // Login with new admin password
    assertInstanceOf(
        LoginResult.Success.class,
        service.login("Steve", "127.0.0.1", "AdminAssignedPassword123".toCharArray()).get());

    // Admin set password on unknown account returns NotRegistered
    char[] unknownUserPwd = "AdminAssignedPassword123".toCharArray();
    assertInstanceOf(
        AdminSetPasswordResult.NotRegistered.class,
        service.adminSetPassword("UnknownPerson", unknownUserPwd).get());
    assertArrayEquals(new char[unknownUserPwd.length], unknownUserPwd);

    // Admin delete success
    AdminDeleteResult delSuccess = service.adminDelete("Steve").get();
    assertInstanceOf(AdminDeleteResult.Success.class, delSuccess);
    assertFalse(service.isRegistered("Steve").get());

    // Admin delete on unknown account returns NotRegistered
    AdminDeleteResult delNotReg = service.adminDelete("Steve").get();
    assertInstanceOf(AdminDeleteResult.NotRegistered.class, delNotReg);
  }

  @Test
  void storageExceptionInMethodsReturnsFailureAndNeverCompletesExceptionally() throws Exception {
    // Register find failure
    fakeRepository.failFind.set(true);
    char[] pwd1 = "Password123".toCharArray();
    CompletableFuture<RegisterResult> regFuture1 = service.register("User1", "127.0.0.1", pwd1);
    assertFalse(regFuture1.isCompletedExceptionally());
    assertInstanceOf(RegisterResult.Failure.class, regFuture1.get());
    assertArrayEquals(new char[pwd1.length], pwd1);

    // Register insert failure
    fakeRepository.failFind.set(false);
    fakeRepository.failInsert.set(true);
    char[] pwd2 = "Password123".toCharArray();
    CompletableFuture<RegisterResult> regFuture2 = service.register("User2", "127.0.0.1", pwd2);
    assertFalse(regFuture2.isCompletedExceptionally());
    assertInstanceOf(RegisterResult.Failure.class, regFuture2.get());
    assertArrayEquals(new char[pwd2.length], pwd2);

    // Login find failure
    fakeRepository.failInsert.set(false);
    fakeRepository.failFind.set(true);
    char[] pwd3 = "Password123".toCharArray();
    CompletableFuture<LoginResult> loginFuture = service.login("User2", "127.0.0.1", pwd3);
    assertFalse(loginFuture.isCompletedExceptionally());
    assertInstanceOf(LoginResult.Failure.class, loginFuture.get());
    assertArrayEquals(new char[pwd3.length], pwd3);

    // ChangePassword find failure
    char[] oldPwd1 = "OldPassword1".toCharArray();
    char[] newPwd1 = "NewPassword1".toCharArray();
    CompletableFuture<ChangeResult> changeFuture1 =
        service.changePassword("User2", oldPwd1, newPwd1);
    assertFalse(changeFuture1.isCompletedExceptionally());
    assertInstanceOf(ChangeResult.Failure.class, changeFuture1.get());
    assertArrayEquals(new char[oldPwd1.length], oldPwd1);
    assertArrayEquals(new char[newPwd1.length], newPwd1);

    // Register a valid user for update and delete tests
    fakeRepository.failFind.set(false);
    service.register("Steve", "127.0.0.1", "ValidPassword1".toCharArray()).get();

    // ChangePassword update failure
    fakeRepository.failUpdatePassword.set(true);
    char[] oldPwd2 = "ValidPassword1".toCharArray();
    char[] newPwd2 = "NewPassword2".toCharArray();
    CompletableFuture<ChangeResult> changeFuture2 =
        service.changePassword("Steve", oldPwd2, newPwd2);
    assertFalse(changeFuture2.isCompletedExceptionally());
    assertInstanceOf(ChangeResult.Failure.class, changeFuture2.get());
    assertArrayEquals(new char[oldPwd2.length], oldPwd2);
    assertArrayEquals(new char[newPwd2.length], newPwd2);

    // Unregister delete failure
    fakeRepository.failUpdatePassword.set(false);
    fakeRepository.failDelete.set(true);
    char[] unregPwd = "ValidPassword1".toCharArray();
    CompletableFuture<UnregisterResult> unregFuture = service.unregister("Steve", unregPwd);
    assertFalse(unregFuture.isCompletedExceptionally());
    assertInstanceOf(UnregisterResult.Failure.class, unregFuture.get());
    assertArrayEquals(new char[unregPwd.length], unregPwd);

    // AdminSetPassword find failure
    fakeRepository.failDelete.set(false);
    fakeRepository.failFind.set(true);
    char[] adminPwd = "NewAdminPassword1".toCharArray();
    CompletableFuture<AdminSetPasswordResult> adminSetFuture =
        service.adminSetPassword("Steve", adminPwd);
    assertFalse(adminSetFuture.isCompletedExceptionally());
    assertInstanceOf(AdminSetPasswordResult.Failure.class, adminSetFuture.get());
    assertArrayEquals(new char[adminPwd.length], adminPwd);
  }

  @Test
  void insertReturningFalseAfterEmptyLookupReturnsAlreadyRegistered() throws Exception {
    fakeRepository.conflictInsert.set(true);
    char[] pwd = "Password123".toCharArray();
    CompletableFuture<RegisterResult> future = service.register("Alex", "127.0.0.1", pwd);
    assertFalse(future.isCompletedExceptionally());
    assertInstanceOf(RegisterResult.AlreadyRegistered.class, future.get());
    assertArrayEquals(new char[pwd.length], pwd);
  }

  @Test
  void changePasswordAndUnregisterOnUnknownNameReturnNotRegisteredAndZeroPasswords()
      throws Exception {
    char[] oldPwd = "OldPassword1".toCharArray();
    char[] newPwd = "NewPassword1".toCharArray();
    CompletableFuture<ChangeResult> changeFuture =
        service.changePassword("UnknownUser", oldPwd, newPwd);
    assertFalse(changeFuture.isCompletedExceptionally());
    assertInstanceOf(ChangeResult.NotRegistered.class, changeFuture.get());
    assertArrayEquals(new char[oldPwd.length], oldPwd);
    assertArrayEquals(new char[newPwd.length], newPwd);

    char[] unregPwd = "Password123".toCharArray();
    CompletableFuture<UnregisterResult> unregFuture = service.unregister("UnknownUser", unregPwd);
    assertFalse(unregFuture.isCompletedExceptionally());
    assertInstanceOf(UnregisterResult.NotRegistered.class, unregFuture.get());
    assertArrayEquals(new char[unregPwd.length], unregPwd);
  }

  @Test
  void fullHashQueueReturnsBusyForRegisterAndLoginAndZeroesPassword() throws Exception {
    CountDownLatch blockHasher = new CountDownLatch(1);
    PasswordHasher blockingHasher =
        new PasswordHasher() {
          @Override
          public String hash(char[] password) {
            try {
              blockHasher.await();
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            return "$argon2id$v=19$m=64,t=1,p=1$fake$fake";
          }

          @Override
          public boolean verify(char[] password, String phc) {
            try {
              blockHasher.await();
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            return true;
          }

          @Override
          public boolean needsRehash(String phc) {
            return false;
          }
        };

    HashService saturatedHash = new HashService(blockingHasher, 1, 1);
    AccountService saturatedService =
        new AccountService(
            fakeRepository,
            storageExecutor,
            saturatedHash,
            nameValidator,
            passwordPolicy,
            clock,
            true);

    try {
      // Register an account first using normal service so login has something to find
      service.register("Steve", "127.0.0.1", "Password123".toCharArray()).get();

      // Submit 1 job to occupy worker thread (blocks on latch)
      saturatedHash.hash("dummy1".toCharArray());
      // Submit 1 job to fill queue slot (size 1)
      saturatedHash.hash("dummy2".toCharArray());

      // Next hash call should immediately be rejected with Busy
      char[] regPwd = "Password123".toCharArray();
      CompletableFuture<RegisterResult> regFuture =
          saturatedService.register("NewUser", "127.0.0.1", regPwd);
      assertFalse(regFuture.isCompletedExceptionally());
      assertInstanceOf(RegisterResult.Busy.class, regFuture.get());
      assertArrayEquals(new char[regPwd.length], regPwd);

      // Next verify call should immediately be rejected with Busy
      char[] loginPwd = "Password123".toCharArray();
      CompletableFuture<LoginResult> loginFuture =
          saturatedService.login("Steve", "127.0.0.1", loginPwd);
      assertFalse(loginFuture.isCompletedExceptionally());
      assertInstanceOf(LoginResult.Busy.class, loginFuture.get());
      assertArrayEquals(new char[loginPwd.length], loginPwd);
    } finally {
      blockHasher.countDown();
      saturatedHash.close();
    }
  }

  @Test
  void allPasswordArraysAreZeroedOnBusyAndFailurePaths() throws Exception {
    // In-flight simulation for changePassword
    CountDownLatch slowLookupStarted = new CountDownLatch(1);
    CountDownLatch releaseLookup = new CountDownLatch(1);
    fakeRepository.onLookup =
        () -> {
          slowLookupStarted.countDown();
          try {
            releaseLookup.await();
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        };

    CompletableFuture<LoginResult> activeOp =
        service.login("Steve", "127.0.0.1", "Password123".toCharArray());
    slowLookupStarted.await();

    char[] oldPwd = "OldPassword1".toCharArray();
    char[] newPwd = "NewPassword1".toCharArray();
    CompletableFuture<ChangeResult> changeBusy = service.changePassword("steve", oldPwd, newPwd);
    assertInstanceOf(ChangeResult.Busy.class, changeBusy.get());
    assertArrayEquals(new char[oldPwd.length], oldPwd);
    assertArrayEquals(new char[newPwd.length], newPwd);

    char[] unregPwd = "Password123".toCharArray();
    CompletableFuture<UnregisterResult> unregBusy = service.unregister("steve", unregPwd);
    assertInstanceOf(UnregisterResult.Busy.class, unregBusy.get());
    assertArrayEquals(new char[unregPwd.length], unregPwd);

    char[] adminPwd = "AdminPassword1".toCharArray();
    CompletableFuture<AdminSetPasswordResult> adminBusy =
        service.adminSetPassword("steve", adminPwd);
    assertInstanceOf(AdminSetPasswordResult.Busy.class, adminBusy.get());
    assertArrayEquals(new char[adminPwd.length], adminPwd);

    fakeRepository.onLookup = null;
    releaseLookup.countDown();
    activeOp.get();
  }

  @Test
  void isRegisteredReturnsExpectedResultsAndPropagatesStorageException() throws Exception {
    assertFalse(service.isRegistered(null).get());
    assertFalse(service.isRegistered("   ").get());
    assertFalse(service.isRegistered("UnknownPlayer").get());

    char[] pwd = "Password123".toCharArray();
    service.register("Steve", "127.0.0.1", pwd).get();
    assertTrue(service.isRegistered("Steve").get());
    assertTrue(service.isRegistered("steve").get());

    fakeRepository.failFind.set(true);
    CompletableFuture<Boolean> failingFuture = service.isRegistered("Steve");
    assertThrows(Exception.class, failingFuture::get);
    assertTrue(failingFuture.isCompletedExceptionally());
    fakeRepository.failFind.set(false);
  }

  private static final class FakeAccountRepository implements AccountRepository {
    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final AtomicLong idSeq = new AtomicLong(1);
    private final AtomicBoolean failRecordLogin = new AtomicBoolean(false);
    final AtomicBoolean failFind = new AtomicBoolean(false);
    final AtomicBoolean failInsert = new AtomicBoolean(false);
    final AtomicBoolean failUpdatePassword = new AtomicBoolean(false);
    final AtomicBoolean failDelete = new AtomicBoolean(false);
    final AtomicBoolean conflictInsert = new AtomicBoolean(false);
    private volatile Runnable onLookup;
    volatile CountDownLatch updatePasswordHashLatch;

    @Override
    public Optional<Account> findByNameLower(String nameLower) {
      if (failFind.get()) {
        throw new StorageException("Simulated find failure");
      }
      if (onLookup != null) {
        onLookup.run();
      }
      return Optional.ofNullable(accounts.get(nameLower));
    }

    @Override
    public Optional<Account> findByUuid(String uuid) {
      if (failFind.get()) {
        throw new StorageException("Simulated find failure");
      }
      if (uuid == null) {
        return Optional.empty();
      }
      return accounts.values().stream().filter(a -> uuid.equals(a.uuid())).findFirst();
    }

    @Override
    public boolean insert(NewAccount account) {
      if (failInsert.get()) {
        throw new StorageException("Simulated insert failure");
      }
      if (conflictInsert.get()) {
        return false;
      }
      Account created =
          new Account(
              idSeq.getAndIncrement(),
              account.nameLower(),
              account.realName(),
              account.passwordHash(),
              account.registeredAt(),
              account.registeredIp(),
              null,
              null,
              account.uuid(),
              account.platform());
      return accounts.putIfAbsent(account.nameLower(), created) == null;
    }

    @Override
    public InsertOutcome insertLimited(NewAccount account, int maxPerIp) {
      if (failInsert.get()) {
        throw new StorageException("Simulated insert failure");
      }
      if (maxPerIp <= 0 || account.registeredIp() == null) {
        return insert(account) ? InsertOutcome.INSERTED : InsertOutcome.NAME_EXISTS;
      }
      if (accounts.containsKey(account.nameLower())) {
        return InsertOutcome.NAME_EXISTS;
      }
      long ipCount =
          accounts.values().stream()
              .filter(a -> account.registeredIp().equals(a.registeredIp()))
              .count();
      if (ipCount >= maxPerIp) {
        return InsertOutcome.IP_LIMIT;
      }
      return insert(account) ? InsertOutcome.INSERTED : InsertOutcome.NAME_EXISTS;
    }

    @Override
    public boolean updatePasswordHash(String nameLower, String phcHash) {
      if (failUpdatePassword.get()) {
        throw new StorageException("Simulated update password failure");
      }
      Account existing = accounts.get(nameLower);
      if (existing == null) {
        return false;
      }
      Account updated =
          new Account(
              existing.id(),
              existing.nameLower(),
              existing.realName(),
              phcHash,
              existing.registeredAt(),
              existing.registeredIp(),
              existing.lastLoginAt(),
              existing.lastIp());
      accounts.put(nameLower, updated);
      CountDownLatch latch = updatePasswordHashLatch;
      if (latch != null) {
        latch.countDown();
      }
      return true;
    }

    @Override
    public void recordLogin(String nameLower, long atMillis, String ip) {
      if (failRecordLogin.get()) {
        throw new StorageException("Simulated recordLogin database failure");
      }
      Account existing = accounts.get(nameLower);
      if (existing != null) {
        Account updated =
            new Account(
                existing.id(),
                existing.nameLower(),
                existing.realName(),
                existing.passwordHash(),
                existing.registeredAt(),
                existing.registeredIp(),
                atMillis,
                ip);
        accounts.put(nameLower, updated);
      }
    }

    @Override
    public boolean delete(String nameLower) {
      if (failDelete.get()) {
        throw new StorageException("Simulated delete failure");
      }
      return accounts.remove(nameLower) != null;
    }

    @Override
    public void close() {}
  }

  private static final class TestClock extends Clock {
    private volatile long currentMillis;

    public TestClock(long initialMillis) {
      this.currentMillis = initialMillis;
    }

    public void setMillis(long millis) {
      this.currentMillis = millis;
    }

    @Override
    public ZoneId getZone() {
      return ZoneId.of("UTC");
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return Instant.ofEpochMilli(currentMillis);
    }

    @Override
    public long millis() {
      return currentMillis;
    }
  }
}
