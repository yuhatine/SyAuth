package com.swiftlogin.core.account;

import com.swiftlogin.core.crypto.HashService;
import com.swiftlogin.core.crypto.Outcome;
import com.swiftlogin.core.storage.AccountRepository;
import com.swiftlogin.core.storage.StorageExecutor;
import java.time.Clock;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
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
                          NewAccount newAccount = new NewAccount(nameKey, name, phc, now, regIp);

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
                            acc.realName(), acc.registeredAt(), acc.lastLoginAt(), acc.lastIp())))
        .exceptionally(ex -> Optional.empty());
  }

  public void updatePasswordPolicy(PasswordPolicy newPolicy) {
    this.passwordPolicy = Objects.requireNonNull(newPolicy, "passwordPolicy cannot be null");
  }

  public PasswordPolicy passwordPolicy() {
    return passwordPolicy;
  }
}
