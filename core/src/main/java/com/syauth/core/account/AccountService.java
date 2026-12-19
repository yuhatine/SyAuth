package com.syauth.core.account;

import com.syauth.core.bedrock.BedrockAuthOutcome;
import com.syauth.core.bedrock.BedrockPasswordGenerator;
import com.syauth.core.crypto.HashService;
import com.syauth.core.crypto.Outcome;
import com.syauth.core.storage.AccountRepository;
import com.syauth.core.storage.StorageExecutor;
import java.time.Clock;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Core authentication and account management service.
 *
 * <p>All methods returning {@link CompletableFuture} handle internal exceptions and complete
 * cleanly without throwing unhandled exceptions to callers. Methods taking {@code char[]} passwords
 * take ownership of the memory and overwrite it with zeros upon completion, failure, or rejection.
 */
public final class AccountService {

  private final AccountRepository repository;
  private final StorageExecutor storageExecutor;
  private final HashService hashService;
  private final NameValidator nameValidator;
  private volatile PasswordPolicy passwordPolicy;
  private final Clock clock;
  private final boolean storeIp;
  private final Logger logger;
  private final Set<String> inFlightNames = ConcurrentHashMap.newKeySet();
  private final BedrockPasswordGenerator bedrockPasswordGenerator = new BedrockPasswordGenerator();
  private static final int MAX_BEDROCK_NAME_LENGTH = 32;

  public AccountService(
      AccountRepository repository,
      StorageExecutor storageExecutor,
      HashService hashService,
      NameValidator nameValidator,
      PasswordPolicy passwordPolicy,
      Clock clock,
      boolean storeIp) {
    this(
        repository,
        storageExecutor,
        hashService,
        nameValidator,
        passwordPolicy,
        clock,
        storeIp,
        Logger.getLogger(AccountService.class.getName()));
  }

  public AccountService(
      AccountRepository repository,
      StorageExecutor storageExecutor,
      HashService hashService,
      NameValidator nameValidator,
      PasswordPolicy passwordPolicy,
      Clock clock,
      boolean storeIp,
      Logger logger) {
    this.repository = Objects.requireNonNull(repository, "repository cannot be null");
    this.storageExecutor =
        Objects.requireNonNull(storageExecutor, "storageExecutor cannot be null");
    this.hashService = Objects.requireNonNull(hashService, "hashService cannot be null");
    this.nameValidator = Objects.requireNonNull(nameValidator, "nameValidator cannot be null");
    this.passwordPolicy = Objects.requireNonNull(passwordPolicy, "passwordPolicy cannot be null");
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.storeIp = storeIp;
    this.logger = logger != null ? logger : Logger.getLogger(AccountService.class.getName());
  }

  /**
   * Registers a new account with unlimited per-IP allowance.
   *
   * @param name player username
   * @param ip client IP address
   * @param password raw password (zeroed after use)
   * @return future with registration result
   */
  public CompletableFuture<RegisterResult> register(String name, String ip, char[] password) {
    return register(name, ip, password, 0);
  }

  /**
   * Registers a new player account asynchronously, enforcing an optional per-IP registration limit.
   *
   * @param name raw player username
   * @param ip client IP address
   * @param password raw password (zeroed after use)
   * @param maxAccountsPerIp maximum accounts allowed from this IP (0 means unlimited)
   * @return future with registration result
   */
  public CompletableFuture<RegisterResult> register(
      String name, String ip, char[] password, int maxAccountsPerIp) {
    Objects.requireNonNull(name, "name cannot be null");
    Objects.requireNonNull(password, "password cannot be null");

    String nameKey = NameNormalizer.toKey(name);
    if (!inFlightNames.add(nameKey)) {
      Arrays.fill(password, '\0');
      return CompletableFuture.completedFuture(new RegisterResult.Busy());
    }

    if (!nameValidator.isValid(name)) {
      Arrays.fill(password, '\0');
      inFlightNames.remove(nameKey);
      return CompletableFuture.completedFuture(new RegisterResult.InvalidName());
    }

    Optional<PasswordIssue> issue = passwordPolicy.check(name, password);
    if (issue.isPresent()) {
      Arrays.fill(password, '\0');
      inFlightNames.remove(nameKey);
      return CompletableFuture.completedFuture(new RegisterResult.PasswordRejected(issue.get()));
    }

    return storageExecutor
        .submit(() -> repository.findByNameLower(nameKey))
        .thenCompose(
            existing -> {
              if (existing.isPresent()) {
                Arrays.fill(password, '\0');
                return CompletableFuture.completedFuture(new RegisterResult.AlreadyRegistered());
              }

              return hashService
                  .hash(password)
                  .thenCompose(
                      outcome -> {
                        if (outcome instanceof Outcome.Busy) {
                          return CompletableFuture.completedFuture(new RegisterResult.Busy());
                        }
                        if (outcome instanceof Outcome.Error<String> err) {
                          return CompletableFuture.completedFuture(
                              new RegisterResult.Failure(
                                  "Hashing error: " + err.cause().getMessage()));
                        }
                        if (outcome instanceof Outcome.Ok<String> ok) {
                          String phc = ok.value();
                          long now = clock.millis();
                          String regIp = storeIp ? ip : null;
                          NewAccount newAccount =
                              new NewAccount(
                                  nameKey, name, phc, now, regIp, null, AccountPlatform.JAVA);

                          return storageExecutor
                              .submit(() -> repository.insertLimited(newAccount, maxAccountsPerIp))
                              .thenCompose(
                                  insertOutcome -> {
                                    if (insertOutcome
                                        == AccountRepository.InsertOutcome.NAME_EXISTS) {
                                      return CompletableFuture.completedFuture(
                                          new RegisterResult.AlreadyRegistered());
                                    }
                                    if (insertOutcome == AccountRepository.InsertOutcome.IP_LIMIT) {
                                      return CompletableFuture.completedFuture(
                                          new RegisterResult.IpLimitReached(maxAccountsPerIp));
                                    }
                                    return storageExecutor
                                        .submit(() -> repository.findByNameLower(nameKey))
                                        .thenApply(
                                            accountOpt ->
                                                accountOpt
                                                    .<RegisterResult>map(
                                                        RegisterResult.Success::new)
                                                    .orElseGet(
                                                        () ->
                                                            new RegisterResult.Failure(
                                                                "Failed to load inserted account")));
                                  });
                        }
                        return CompletableFuture.completedFuture(
                            new RegisterResult.Failure("Unknown hashing outcome"));
                      });
            })
        .exceptionally(
            ex -> {
              Arrays.fill(password, '\0');
              return new RegisterResult.Failure(ex.getMessage());
            })
        .whenComplete((res, ex) -> inFlightNames.remove(nameKey));
  }

  /**
   * Authenticates an account.
   *
   * @param name player username
   * @param ip client IP address
   * @param password raw password (zeroed after use)
   * @return future with login result
   */
  public CompletableFuture<LoginResult> login(String name, String ip, char[] password) {
    Objects.requireNonNull(name, "name cannot be null");
    Objects.requireNonNull(password, "password cannot be null");

    String nameKey = NameNormalizer.toKey(name);
    if (!inFlightNames.add(nameKey)) {
      Arrays.fill(password, '\0');
      return CompletableFuture.completedFuture(new LoginResult.Busy());
    }

    return storageExecutor
        .submit(() -> repository.findByNameLower(nameKey))
        .<LoginResult>thenCompose(
            optAccount -> {
              if (optAccount.isEmpty()) {
                Arrays.fill(password, '\0');
                return CompletableFuture.completedFuture(new LoginResult.NotRegistered());
              }

              Account account = optAccount.get();
              boolean needsRehash = hashService.needsRehash(account.passwordHash());
              char[] rehashPassword = needsRehash ? Arrays.copyOf(password, password.length) : null;

              return hashService
                  .verify(password, account.passwordHash())
                  .<LoginResult>thenCompose(
                      outcome -> {
                        if (outcome instanceof Outcome.Busy) {
                          if (rehashPassword != null) {
                            Arrays.fill(rehashPassword, '\0');
                          }
                          return CompletableFuture.completedFuture(new LoginResult.Busy());
                        }
                        if (outcome instanceof Outcome.Error<Boolean> err) {
                          if (rehashPassword != null) {
                            Arrays.fill(rehashPassword, '\0');
                          }
                          return CompletableFuture.completedFuture(
                              new LoginResult.Failure(
                                  "Verification error: " + err.cause().getMessage()));
                        }
                        if (outcome instanceof Outcome.Ok<Boolean> ok) {
                          if (!ok.value()) {
                            if (rehashPassword != null) {
                              Arrays.fill(rehashPassword, '\0');
                            }
                            return CompletableFuture.completedFuture(
                                new LoginResult.WrongPassword());
                          }

                          long now = clock.millis();
                          String recordedIp = storeIp ? ip : null;

                          // Asynchronously record login without failing login
                          storageExecutor.submit(
                              () -> {
                                try {
                                  repository.recordLogin(nameKey, now, recordedIp);
                                } catch (Throwable t) {
                                  logger.log(
                                      Level.WARNING, "Failed to record login for " + nameKey, t);
                                }
                                return null;
                              });

                          // Asynchronously rehash if parameter change detected
                          if (rehashPassword != null) {
                            hashService
                                .hash(rehashPassword)
                                .thenAccept(
                                    hashOutcome -> {
                                      if (hashOutcome instanceof Outcome.Ok<String> newHash) {
                                        storageExecutor.submit(
                                            () -> {
                                              try {
                                                repository.updatePasswordHash(
                                                    nameKey, newHash.value());
                                              } catch (Throwable t) {
                                                logger.log(
                                                    Level.WARNING,
                                                    "Failed to update rehashed password for "
                                                        + nameKey,
                                                    t);
                                              }
                                              return null;
                                            });
                                      }
                                    });
                          }

                          Account updated =
                              new Account(
                                  account.id(),
                                  account.nameLower(),
                                  account.realName(),
                                  account.passwordHash(),
                                  account.registeredAt(),
                                  account.registeredIp(),
                                  now,
                                  recordedIp);

                          return CompletableFuture.completedFuture(
                              new LoginResult.Success(updated));
                        }

                        if (rehashPassword != null) {
                          Arrays.fill(rehashPassword, '\0');
                        }
                        return CompletableFuture.completedFuture(
                            new LoginResult.Failure("Unknown verification outcome"));
                      });
            })
        .exceptionally(
            ex -> {
              Arrays.fill(password, '\0');
              return new LoginResult.Failure(ex.getMessage());
            })
        .whenComplete((res, ex) -> inFlightNames.remove(nameKey));
  }

  /**
   * Changes an account's password.
   *
   * @param name player username
   * @param oldPassword current password (zeroed after use)
   * @param newPassword replacement password (zeroed after use)
   * @return future with change result
   */
  public CompletableFuture<ChangeResult> changePassword(
      String name, char[] oldPassword, char[] newPassword) {
    Objects.requireNonNull(name, "name cannot be null");
    Objects.requireNonNull(oldPassword, "oldPassword cannot be null");
    Objects.requireNonNull(newPassword, "newPassword cannot be null");

    String nameKey = NameNormalizer.toKey(name);
    if (!inFlightNames.add(nameKey)) {
      Arrays.fill(oldPassword, '\0');
      Arrays.fill(newPassword, '\0');
      return CompletableFuture.completedFuture(new ChangeResult.Busy());
    }

    Optional<PasswordIssue> issue = passwordPolicy.check(name, newPassword);
    if (issue.isPresent()) {
      Arrays.fill(oldPassword, '\0');
      Arrays.fill(newPassword, '\0');
      inFlightNames.remove(nameKey);
      return CompletableFuture.completedFuture(new ChangeResult.PasswordRejected(issue.get()));
    }

    return storageExecutor
        .submit(() -> repository.findByNameLower(nameKey))
        .<ChangeResult>thenCompose(
            optAccount -> {
              if (optAccount.isEmpty()) {
                Arrays.fill(oldPassword, '\0');
                Arrays.fill(newPassword, '\0');
                return CompletableFuture.completedFuture(new ChangeResult.NotRegistered());
              }

              Account account = optAccount.get();
              return hashService
                  .verify(oldPassword, account.passwordHash())
                  .<ChangeResult>thenCompose(
                      outcome -> {
                        if (outcome instanceof Outcome.Busy) {
                          Arrays.fill(newPassword, '\0');
                          return CompletableFuture.completedFuture(new ChangeResult.Busy());
                        }
                        if (outcome instanceof Outcome.Error<Boolean> err) {
                          Arrays.fill(newPassword, '\0');
                          return CompletableFuture.completedFuture(
                              new ChangeResult.Failure(
                                  "Verification error: " + err.cause().getMessage()));
                        }
                        if (outcome instanceof Outcome.Ok<Boolean> ok) {
                          if (!ok.value()) {
                            Arrays.fill(newPassword, '\0');
                            return CompletableFuture.completedFuture(
                                new ChangeResult.WrongPassword());
                          }

                          return hashService
                              .hash(newPassword)
                              .<ChangeResult>thenCompose(
                                  hashOutcome -> {
                                    if (hashOutcome instanceof Outcome.Busy) {
                                      return CompletableFuture.completedFuture(
                                          new ChangeResult.Busy());
                                    }
                                    if (hashOutcome instanceof Outcome.Error<String> err) {
                                      return CompletableFuture.completedFuture(
                                          new ChangeResult.Failure(
                                              "Hashing error: " + err.cause().getMessage()));
                                    }
                                    if (hashOutcome instanceof Outcome.Ok<String> okHash) {
                                      return storageExecutor
                                          .submit(
                                              () ->
                                                  repository.updatePasswordHash(
                                                      nameKey, okHash.value()))
                                          .<ChangeResult>thenApply(
                                              updated ->
                                                  updated
                                                      ? new ChangeResult.Success()
                                                      : new ChangeResult.Failure(
                                                          "Failed to update password hash in database"));
                                    }
                                    return CompletableFuture.completedFuture(
                                        new ChangeResult.Failure("Unknown hashing outcome"));
                                  });
                        }
                        Arrays.fill(newPassword, '\0');
                        return CompletableFuture.completedFuture(
                            new ChangeResult.Failure("Unknown verification outcome"));
                      });
            })
        .exceptionally(
            ex -> {
              Arrays.fill(oldPassword, '\0');
              Arrays.fill(newPassword, '\0');
              return new ChangeResult.Failure(ex.getMessage());
            })
        .whenComplete((res, ex) -> inFlightNames.remove(nameKey));
  }

  /**
   * Unregisters an account by verifying the current password and deleting it.
   *
   * @param name player username
   * @param password current password (zeroed after use)
   * @return future with unregister result
   */
  public CompletableFuture<UnregisterResult> unregister(String name, char[] password) {
    Objects.requireNonNull(name, "name cannot be null");
    Objects.requireNonNull(password, "password cannot be null");

    String nameKey = NameNormalizer.toKey(name);
    if (!inFlightNames.add(nameKey)) {
      Arrays.fill(password, '\0');
      return CompletableFuture.completedFuture(new UnregisterResult.Busy());
    }

    return storageExecutor
        .submit(() -> repository.findByNameLower(nameKey))
        .<UnregisterResult>thenCompose(
            optAccount -> {
              if (optAccount.isEmpty()) {
                Arrays.fill(password, '\0');
                return CompletableFuture.completedFuture(new UnregisterResult.NotRegistered());
              }

              Account account = optAccount.get();
              return hashService
                  .verify(password, account.passwordHash())
                  .<UnregisterResult>thenCompose(
                      outcome -> {
                        if (outcome instanceof Outcome.Busy) {
                          return CompletableFuture.completedFuture(new UnregisterResult.Busy());
                        }
                        if (outcome instanceof Outcome.Error<Boolean> err) {
                          return CompletableFuture.completedFuture(
                              new UnregisterResult.Failure(
                                  "Verification error: " + err.cause().getMessage()));
                        }
                        if (outcome instanceof Outcome.Ok<Boolean> ok) {
                          if (!ok.value()) {
                            return CompletableFuture.completedFuture(
                                new UnregisterResult.WrongPassword());
                          }

                          return storageExecutor
                              .submit(() -> repository.delete(nameKey))
                              .<UnregisterResult>thenApply(
                                  deleted ->
                                      deleted
                                          ? new UnregisterResult.Success()
                                          : new UnregisterResult.Failure(
                                              "Failed to delete account from database"));
                        }
                        return CompletableFuture.completedFuture(
                            new UnregisterResult.Failure("Unknown verification outcome"));
                      });
            })
        .exceptionally(
            ex -> {
              Arrays.fill(password, '\0');
              return new UnregisterResult.Failure(ex.getMessage());
            })
        .whenComplete((res, ex) -> inFlightNames.remove(nameKey));
  }

  /**
   * Administratively sets a new password for an existing account.
   *
   * @param name player username
   * @param newPassword new password (zeroed after use)
   * @return future with admin result
   */
  public CompletableFuture<AdminSetPasswordResult> adminSetPassword(
      String name, char[] newPassword) {
    Objects.requireNonNull(name, "name cannot be null");
    Objects.requireNonNull(newPassword, "newPassword cannot be null");

    String nameKey = NameNormalizer.toKey(name);
    if (!inFlightNames.add(nameKey)) {
      Arrays.fill(newPassword, '\0');
      return CompletableFuture.completedFuture(new AdminSetPasswordResult.Busy());
    }

    Optional<PasswordIssue> issue = passwordPolicy.check(name, newPassword);
    if (issue.isPresent()) {
      Arrays.fill(newPassword, '\0');
      inFlightNames.remove(nameKey);
      return CompletableFuture.completedFuture(
          new AdminSetPasswordResult.PasswordRejected(issue.get()));
    }

    return storageExecutor
        .submit(() -> repository.findByNameLower(nameKey))
        .<AdminSetPasswordResult>thenCompose(
            optAccount -> {
              if (optAccount.isEmpty()) {
                Arrays.fill(newPassword, '\0');
                return CompletableFuture.completedFuture(
                    new AdminSetPasswordResult.NotRegistered());
              }

              return hashService
                  .hash(newPassword)
                  .<AdminSetPasswordResult>thenCompose(
                      outcome -> {
                        if (outcome instanceof Outcome.Busy) {
                          return CompletableFuture.completedFuture(
                              new AdminSetPasswordResult.Busy());
                        }
                        if (outcome instanceof Outcome.Error<String> err) {
                          return CompletableFuture.completedFuture(
                              new AdminSetPasswordResult.Failure(
                                  "Hashing error: " + err.cause().getMessage()));
                        }
                        if (outcome instanceof Outcome.Ok<String> okHash) {
                          return storageExecutor
                              .submit(() -> repository.updatePasswordHash(nameKey, okHash.value()))
                              .<AdminSetPasswordResult>thenApply(
                                  updated ->
                                      updated
                                          ? new AdminSetPasswordResult.Success()
                                          : new AdminSetPasswordResult.Failure(
                                              "Failed to update password hash in database"));
                        }
                        return CompletableFuture.completedFuture(
                            new AdminSetPasswordResult.Failure("Unknown hashing outcome"));
                      });
            })
        .exceptionally(
            ex -> {
              Arrays.fill(newPassword, '\0');
              return new AdminSetPasswordResult.Failure(ex.getMessage());
            })
        .whenComplete((res, ex) -> inFlightNames.remove(nameKey));
  }

  /**
   * Administratively deletes an account.
   *
   * @param name player username
   * @return future with admin delete result
   */
  public CompletableFuture<AdminDeleteResult> adminDelete(String name) {
    Objects.requireNonNull(name, "name cannot be null");

    String nameKey = NameNormalizer.toKey(name);
    if (!inFlightNames.add(nameKey)) {
      return CompletableFuture.completedFuture(new AdminDeleteResult.Busy());
    }

    return storageExecutor
        .submit(() -> repository.delete(nameKey))
        .<AdminDeleteResult>thenApply(
            deleted ->
                deleted ? new AdminDeleteResult.Success() : new AdminDeleteResult.NotRegistered())
        .exceptionally(ex -> new AdminDeleteResult.Failure(ex.getMessage()))
        .whenComplete((res, ex) -> inFlightNames.remove(nameKey));
  }

  private record BedrockLookup(Optional<Account> byUuid, Optional<Account> byName) {}

  /**
   * Authenticates or auto-registers a Bedrock player whose identity was verified by Floodgate.
   *
   * <p>Identity resolution is UUID-first: an account bound to {@code identityUuid} is the only
   * account this player can ever be authenticated to. Name matches are used exclusively to detect
   * collisions with accounts owned by a different identity; they never grant access. When no
   * account exists and {@code autoRegister} is enabled, a random password is generated, hashed with
   * the standard pipeline, stored under the {@link AccountPlatform#BEDROCK} platform, and zeroed
   * without ever being logged or returned.
   *
   * @param name visible player username (may include a Floodgate prefix)
   * @param identityUuid Floodgate-verified platform UUID
   * @param ip client IP address
   * @param autoRegister whether to create a new Bedrock account when none exists
   * @param autoLogin whether to authenticate and record login for an existing Bedrock account
   * @param maxAccountsPerIp maximum accounts per IP for registration (0 means unlimited)
   * @param passwordLength generated password length (clamped to 16..64)
   * @return future with a terminal outcome; never completes exceptionally
   */
  public CompletableFuture<BedrockAuthOutcome> bedrockAuthenticate(
      String name,
      String identityUuid,
      String ip,
      boolean autoRegister,
      boolean autoLogin,
      int maxAccountsPerIp,
      int passwordLength) {
    Objects.requireNonNull(name, "name cannot be null");
    Objects.requireNonNull(identityUuid, "identityUuid cannot be null");

    if (!isValidBedrockName(name) || identityUuid.isBlank() || identityUuid.length() > 64) {
      return CompletableFuture.completedFuture(new BedrockAuthOutcome.Failure("invalid-identity"));
    }

    String nameKey = NameNormalizer.toKey(name);
    if (!inFlightNames.add(nameKey)) {
      return CompletableFuture.completedFuture(new BedrockAuthOutcome.Busy());
    }

    return storageExecutor
        .submit(
            () ->
                new BedrockLookup(
                    repository.findByUuid(identityUuid), repository.findByNameLower(nameKey)))
        .thenCompose(
            lookup -> {
              if (lookup.byUuid().isPresent()) {
                Account account = lookup.byUuid().get();
                Optional<Account> nameOwner = lookup.byName();
                if (nameOwner.isPresent()
                    && !nameOwner.get().nameLower().equals(account.nameLower())) {
                  return CompletableFuture.completedFuture(
                      new BedrockAuthOutcome.NameCollision(nameOwner.get()));
                }
                return storageExecutor
                    .submit(
                        () -> {
                          if (autoLogin) {
                            repository.recordLogin(
                                account.nameLower(), clock.millis(), storeIp ? ip : null);
                          }
                          return autoLogin
                              ? (BedrockAuthOutcome)
                                  new BedrockAuthOutcome.ExistingAuthenticated(account)
                              : new BedrockAuthOutcome.ExistingNotAutoLoggedIn(account);
                        })
                    .exceptionally(ex -> new BedrockAuthOutcome.Failure(describe(ex)));
              }

              if (lookup.byName().isPresent()) {
                return CompletableFuture.completedFuture(
                    new BedrockAuthOutcome.NameCollision(lookup.byName().get()));
              }

              if (!autoRegister) {
                return CompletableFuture.completedFuture(new BedrockAuthOutcome.NotRegistered());
              }

              return autoRegisterBedrock(
                  name, nameKey, identityUuid, ip, autoLogin, maxAccountsPerIp, passwordLength);
            })
        .exceptionally(ex -> new BedrockAuthOutcome.Failure(describe(ex)))
        .whenComplete((outcome, ex) -> inFlightNames.remove(nameKey));
  }

  private CompletableFuture<BedrockAuthOutcome> autoRegisterBedrock(
      String name,
      String nameKey,
      String identityUuid,
      String ip,
      boolean autoLogin,
      int maxAccountsPerIp,
      int passwordLength) {
    char[] password = bedrockPasswordGenerator.generate(passwordLength);
    if (passwordPolicy.check(name, password).isPresent()) {
      Arrays.fill(password, '\0');
      return CompletableFuture.completedFuture(
          new BedrockAuthOutcome.Failure("generated password rejected by policy"));
    }

    return hashService
        .hash(password)
        .thenCompose(
            outcome -> {
              if (outcome instanceof Outcome.Busy) {
                return CompletableFuture.completedFuture(new BedrockAuthOutcome.Busy());
              }
              if (outcome instanceof Outcome.Error<String> err) {
                return CompletableFuture.completedFuture(
                    new BedrockAuthOutcome.Failure("Hashing error: " + err.cause().getMessage()));
              }
              if (outcome instanceof Outcome.Ok<String> ok) {
                long now = clock.millis();
                String recordedIp = storeIp ? ip : null;
                NewAccount newAccount =
                    new NewAccount(
                        nameKey,
                        name,
                        ok.value(),
                        now,
                        recordedIp,
                        identityUuid,
                        AccountPlatform.BEDROCK);
                return storageExecutor
                    .submit(() -> repository.insertLimited(newAccount, maxAccountsPerIp))
                    .thenCompose(
                        insertOutcome -> {
                          if (insertOutcome == AccountRepository.InsertOutcome.IP_LIMIT) {
                            return CompletableFuture.completedFuture(
                                new BedrockAuthOutcome.IpLimit(maxAccountsPerIp));
                          }
                          if (insertOutcome == AccountRepository.InsertOutcome.NAME_EXISTS) {
                            return storageExecutor.submit(
                                () -> {
                                  Optional<Account> byUuid = repository.findByUuid(identityUuid);
                                  if (byUuid.isPresent()) {
                                    Account existing = byUuid.get();
                                    if (autoLogin) {
                                      repository.recordLogin(existing.nameLower(), now, recordedIp);
                                      return (BedrockAuthOutcome)
                                          new BedrockAuthOutcome.ExistingAuthenticated(existing);
                                    }
                                    return new BedrockAuthOutcome.ExistingNotAutoLoggedIn(existing);
                                  }
                                  return repository
                                      .findByNameLower(nameKey)
                                      .<BedrockAuthOutcome>map(
                                          BedrockAuthOutcome.NameCollision::new)
                                      .orElseGet(
                                          () ->
                                              new BedrockAuthOutcome.Failure(
                                                  "Registration conflict"));
                                });
                          }
                          return storageExecutor.submit(
                              () -> {
                                repository.recordLogin(nameKey, now, recordedIp);
                                Optional<Account> inserted = repository.findByNameLower(nameKey);
                                if (inserted.isEmpty()) {
                                  return new BedrockAuthOutcome.Failure(
                                      "Failed to load inserted account");
                                }
                                return (BedrockAuthOutcome)
                                    new BedrockAuthOutcome.AutoRegistered(inserted.get());
                              });
                        });
              }
              return CompletableFuture.completedFuture(
                  new BedrockAuthOutcome.Failure("Unknown hashing outcome"));
            });
  }

  private static boolean isValidBedrockName(String name) {
    if (name == null || name.isBlank() || name.length() > MAX_BEDROCK_NAME_LENGTH) {
      return false;
    }
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (Character.isWhitespace(c) || Character.isISOControl(c)) {
        return false;
      }
    }
    return true;
  }

  private static String describe(Throwable ex) {
    Throwable cause = ex;
    while (cause instanceof CompletionException && cause.getCause() != null) {
      cause = cause.getCause();
    }
    String message = cause.getMessage();
    return message != null && !message.isBlank()
        ? "Storage error: " + message
        : "Storage error: " + cause.getClass().getSimpleName();
  }

  /**
   * Checks whether an account is bound to a verified Bedrock identity.
   *
   * @param name player username
   * @return future completing with true for Bedrock accounts, false otherwise
   */
  public CompletableFuture<Boolean> isBedrockAccount(String name) {
    if (name == null || name.isBlank()) {
      return CompletableFuture.completedFuture(false);
    }
    String nameKey = NameNormalizer.toKey(name);
    return storageExecutor
        .submit(() -> repository.findByNameLower(nameKey).map(Account::bedrock).orElse(false))
        .exceptionally(ex -> false);
  }

  /**
   * Retrieves the full account record for a username.
   *
   * @param name player username
   * @return future completing with the account when it exists, empty otherwise
   */
  public CompletableFuture<Optional<Account>> lookup(String name) {
    if (name == null || name.isBlank()) {
      return CompletableFuture.completedFuture(Optional.empty());
    }
    String nameKey = NameNormalizer.toKey(name);
    return storageExecutor
        .submit(() -> repository.findByNameLower(nameKey))
        .exceptionally(ex -> Optional.empty());
  }

  /**
   * Checks whether a username is registered.
   *
   * @param name player username
   * @return future completing with true if registered, false otherwise
   */
  public CompletableFuture<Boolean> isRegistered(String name) {
    return checkRegistration(name).thenApply(RegistrationCheck::registered);
  }

  /** Result of looking up account registration status and last login IP address. */
  public record RegistrationCheck(boolean registered, Optional<String> lastIp) {}

  /**
   * Checks whether a username is registered and returns their stored last login IP.
   *
   * @param name player username
   * @return future with registration check outcome
   */
  public CompletableFuture<RegistrationCheck> checkRegistration(String name) {
    if (name == null || name.isBlank()) {
      return CompletableFuture.completedFuture(new RegistrationCheck(false, Optional.empty()));
    }
    String nameKey = NameNormalizer.toKey(name);
    return storageExecutor.submit(
        () -> {
          Optional<Account> opt = repository.findByNameLower(nameKey);
          if (opt.isPresent()) {
            return new RegistrationCheck(true, Optional.ofNullable(opt.get().lastIp()));
          } else {
            return new RegistrationCheck(false, Optional.empty());
          }
        });
  }

  /**
   * Retrieves summary information for an account.
   *
   * @param name player username
   * @return future with account info if found
   */
  public CompletableFuture<Optional<AccountInfo>> info(String name) {
    if (name == null || name.isBlank()) {
      return CompletableFuture.completedFuture(Optional.empty());
    }
    String nameKey = NameNormalizer.toKey(name);
    return storageExecutor
        .submit(() -> repository.findByNameLower(nameKey))
        .thenApply(
            opt ->
                opt.map(
                    acc ->
                        new AccountInfo(
                            acc.realName(),
                            acc.registeredAt(),
                            acc.lastLoginAt(),
                            acc.lastIp(),
                            acc.bedrock())))
        .exceptionally(ex -> Optional.empty());
  }

  public void updatePasswordPolicy(PasswordPolicy newPolicy) {
    this.passwordPolicy = Objects.requireNonNull(newPolicy, "passwordPolicy cannot be null");
  }

  public PasswordPolicy passwordPolicy() {
    return passwordPolicy;
  }
}
