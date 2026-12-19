package com.syauth.platform.paper.dialog;

import com.syauth.api.event.AuthMethod;
import com.syauth.core.account.AccountService;
import com.syauth.core.account.LoginResult;
import com.syauth.core.account.NameNormalizer;
import com.syauth.core.account.PasswordIssue;
import com.syauth.core.account.RegisterResult;
import com.syauth.core.audit.AuditType;
import com.syauth.core.auth.AuthState;
import com.syauth.core.auth.AuthStateRegistry;
import com.syauth.core.auth.LoginThrottle;
import com.syauth.platform.paper.auth.NetworkSessionManager;
import com.syauth.platform.paper.auth.PlayerAuthCoordinator;
import com.syauth.platform.paper.auth.PlayerAuthCoordinator.SessionStartHook;
import com.syauth.platform.paper.command.AuthCommandValidators;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.message.MessageService;
import com.syauth.platform.paper.scheduler.SchedulerAdapter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.logging.Logger;
import org.bukkit.entity.Player;

/**
 * Interactive authentication dialogs (native Paper Dialog API with chat fallback).
 *
 * <p>Dialog submissions reuse the exact same {@link AccountService} pipeline as the chat commands:
 * the same password validation, throttling, failed-attempt limits, hashing, and single
 * authentication event. Dialog input never reaches logs, other players, or persistence as plain
 * text; password strings are converted to {@code char[]} and zeroed by the account service.
 */
public final class DialogService implements DialogCallbacks, SessionStartHook {

  private final SchedulerAdapter scheduler;
  private final AccountService accountService;
  private final AuthStateRegistry authStateRegistry;
  private final PlayerAuthCoordinator coordinator;
  private final MessageService messages;
  private final Supplier<SyAuthConfig> configSupplier;
  private final NetworkSessionManager sessionManager;
  private final Logger logger;
  private final DialogOpener opener;

  private final Map<UUID, Boolean> dialogActive = new ConcurrentHashMap<>();
  private final Map<UUID, Long> inFlight = new ConcurrentHashMap<>();

  public DialogService(
      SchedulerAdapter scheduler,
      AccountService accountService,
      AuthStateRegistry authStateRegistry,
      PlayerAuthCoordinator coordinator,
      MessageService messages,
      Supplier<SyAuthConfig> configSupplier,
      NetworkSessionManager sessionManager,
      Logger logger,
      DialogOpener opener) {
    this.scheduler = Objects.requireNonNull(scheduler, "scheduler cannot be null");
    this.accountService = Objects.requireNonNull(accountService, "accountService cannot be null");
    this.authStateRegistry =
        Objects.requireNonNull(authStateRegistry, "authStateRegistry cannot be null");
    this.coordinator = Objects.requireNonNull(coordinator, "coordinator cannot be null");
    this.messages = Objects.requireNonNull(messages, "messages cannot be null");
    this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier cannot be null");
    this.sessionManager = sessionManager;
    this.logger = Objects.requireNonNull(logger, "logger cannot be null");
    this.opener = Objects.requireNonNull(opener, "opener cannot be null");
  }

  private SyAuthConfig config() {
    return configSupplier.get();
  }

  /** Returns whether native dialogs can be used on this server. */
  public boolean isSupported() {
    return opener.available();
  }

  /** Returns whether the dialog layer is configured enabled. */
  public boolean isEnabled() {
    SyAuthConfig config = config();
    return config != null && config.dialog().enabled();
  }

  /**
   * Prompt hook invoked by the coordinator when an unauthenticated session starts.
   *
   * @param player player receiving the prompt
   * @param state unauthenticated state
   * @return true when the dialog layer presented the prompt (suppress chat prompt)
   */
  public boolean onSessionStarted(Player player, AuthState state) {
    SyAuthConfig config = config();
    if (config == null
        || !config.dialog().enabled()
        || !config.dialog().autoOpen()
        || !opener.available()) {
      return false;
    }
    if (state == AuthState.UNAUTHENTICATED_NEW) {
      if (!config.dialog().register().enabled()) {
        return false;
      }
      return openRegister(player);
    }
    return openLogin(player);
  }

  /**
   * Prompt suppressor consulted before periodic chat reminders.
   *
   * @param uuid player identity
   * @return true when reminders should be suppressed (dialog is on screen and chat fallback is
   *     disabled)
   */
  public boolean suppressReminder(UUID uuid) {
    SyAuthConfig config = config();
    if (config == null || !config.dialog().enabled()) {
      return false;
    }
    boolean chatFallback =
        config.dialog().behavior().allowCommandFallback()
            || !config.dialog().behavior().preventUnauthenticatedInteraction();
    return !chatFallback && Boolean.TRUE.equals(dialogActive.get(uuid));
  }

  /**
   * Opens the login dialog for an unauthenticated player.
   *
   * @param player target player
   * @return true when shown
   */
  public boolean openLogin(Player player) {
    SyAuthConfig.DialogConfig dialog = config() != null ? config().dialog() : null;
    if (dialog == null || !dialog.login().enabled()) {
      return false;
    }
    boolean shown = opener.showLogin(player, dialog, this);
    if (shown) {
      dialogActive.put(player.getUniqueId(), true);
    }
    return shown;
  }

  /**
   * Opens the registration dialog for an unauthenticated player.
   *
   * @param player target player
   * @return true when shown
   */
  public boolean openRegister(Player player) {
    SyAuthConfig.DialogConfig dialog = config() != null ? config().dialog() : null;
    if (dialog == null || !dialog.register().enabled()) {
      return false;
    }
    boolean shown = opener.showRegister(player, dialog, this);
    if (shown) {
      dialogActive.put(player.getUniqueId(), true);
    }
    return shown;
  }

  /**
   * Opens the authentication status dialog (authenticated players see logout).
   *
   * @param player target player
   * @return true when shown
   */
  public boolean openStatus(Player player) {
    SyAuthConfig.DialogConfig dialog = config() != null ? config().dialog() : null;
    if (dialog == null || !opener.available()) {
      return false;
    }
    boolean authenticated = authStateRegistry.isAuthenticated(player.getName());
    List<String> lines = new java.util.ArrayList<>();
    lines.add("You are " + (authenticated ? "authenticated" : "not authenticated") + ".");
    if (authenticated && dialog.showSessionInformation() && sessionManager != null) {
      Long expiry = sessionManager.cachedExpiry(player.getUniqueId());
      if (expiry != null) {
        lines.add("Session expires at " + java.time.Instant.ofEpochMilli(expiry) + " (UTC).");
      }
    }
    boolean shown = opener.showStatus(player, "Authentication Status", lines, authenticated, this);
    if (shown) {
      dialogActive.put(player.getUniqueId(), true);
    }
    return shown;
  }

  private boolean accepting(UUID uuid) {
    long now = System.currentTimeMillis();
    Long pending = inFlight.get(uuid);
    if (pending != null && now - pending < 5_000L) {
      return false;
    }
    inFlight.put(uuid, now);
    return true;
  }

  private void finish(UUID uuid) {
    inFlight.remove(uuid);
  }

  // ---- DialogCallbacks ----

  @Override
  public void onLogin(Player player, String password) {
    if (player == null) {
      return;
    }
    if (!accepting(player.getUniqueId())) {
      return;
    }
    char[] passwordChars = password.toCharArray();
    password = null;
    String ip = getPlayerIp(player);
    String nameKey = NameNormalizer.toKey(player.getName());

    LoginThrottle.Decision decision = coordinator.checkThrottle(player);
    if (decision instanceof LoginThrottle.Decision.Locked locked) {
      finish(player.getUniqueId());
      coordinator.recordAudit(AuditType.LOCKOUT, nameKey, ip, locked.scope().name());
      String timeStr = com.syauth.core.util.DurationFormat.shortText(locked.remainingSeconds());
      messages.send(player, "auth.locked", Map.of("time", timeStr));
      reopenOnFailure(player, true);
      return;
    }

    accountService
        .login(player.getName(), ip, passwordChars)
        .thenAccept(
            result ->
                scheduler.runSync(
                    () -> {
                      finish(player.getUniqueId());
                      if (!player.isOnline()) {
                        return;
                      }
                      if (result instanceof LoginResult.Success) {
                        coordinator.recordThrottleSuccess(player);
                        coordinator.recordAudit(AuditType.LOGIN_SUCCESS, nameKey, ip, null);
                        coordinator.setAuthenticated(player, AuthMethod.LOGIN);
                        messages.send(player, "auth.login-success");
                        closeDialog(player);
                      } else if (result instanceof LoginResult.NotRegistered) {
                        messages.send(player, "auth.not-registered");
                        reopenOnFailure(player, false);
                      } else if (result instanceof LoginResult.WrongPassword) {
                        coordinator.recordThrottleFailure(player);
                        coordinator.recordAudit(AuditType.LOGIN_FAILURE, nameKey, ip, null);
                        messages.send(player, "auth.wrong-password");
                        coordinator.recordFailedAttempt(player);
                        reopenOnFailure(player, false);
                      } else if (result instanceof LoginResult.Busy) {
                        messages.send(player, "error.busy");
                      } else {
                        messages.send(player, "error.internal");
                      }
                    }));
  }

  @Override
  public void onRegister(Player player, String password, String confirm) {
    if (player == null) {
      return;
    }
    if (!accepting(player.getUniqueId())) {
      return;
    }
    char[] passwordChars = password.toCharArray();
    password = null;
    char[] confirmChars = confirm.toCharArray();
    confirm = null;

    SyAuthConfig config = config();
    boolean requireConfirmation = config != null && config.auth().requirePasswordConfirmation();
    AuthCommandValidators.RegisterArgResult validation =
        AuthCommandValidators.validateRegisterArgs(
            new String[] {
              new String(passwordChars), requireConfirmation ? new String(confirmChars) : null
            },
            requireConfirmation);
    if (validation != AuthCommandValidators.RegisterArgResult.VALID) {
      finish(player.getUniqueId());
      sendRegisterValidation(player, validation);
      reopenOnFailure(player, true);
      return;
    }

    int configuredLimit = config != null ? config.registration().maxAccountsPerIp() : 0;
    boolean bypass = player.hasPermission("syauth.bypass.ip-limit");
    int limitToPass =
        configuredLimit > 0 && coordinator.getPlayerIpKey(player).isPresent() && !bypass
            ? configuredLimit
            : 0;
    String ip = getPlayerIp(player);

    accountService
        .register(player.getName(), ip, passwordChars, limitToPass)
        .thenAccept(
            result ->
                scheduler.runSync(
                    () -> {
                      finish(player.getUniqueId());
                      if (!player.isOnline()) {
                        return;
                      }
                      if (result instanceof RegisterResult.Success) {
                        coordinator.setAuthenticated(player, AuthMethod.REGISTER);
                        coordinator.recordAudit(
                            AuditType.REGISTER, NameNormalizer.toKey(player.getName()), ip, null);
                        messages.send(player, "auth.register-success");
                        closeDialog(player);
                      } else if (result instanceof RegisterResult.InvalidName) {
                        messages.send(player, "error.invalid-name");
                        reopenOnFailure(player, true);
                      } else if (result instanceof RegisterResult.PasswordRejected rej) {
                        sendPasswordIssue(player, rej.issue());
                        reopenOnFailure(player, true);
                      } else if (result instanceof RegisterResult.AlreadyRegistered) {
                        messages.send(player, "auth.already-registered");
                        reopenOnFailure(player, true);
                      } else if (result instanceof RegisterResult.IpLimitReached limitReached) {
                        coordinator.recordAudit(
                            AuditType.IP_LIMIT_REACHED,
                            NameNormalizer.toKey(player.getName()),
                            ip,
                            null);
                        messages.send(
                            player,
                            "register.ip-limit",
                            Map.of("max", String.valueOf(limitReached.max())));
                      } else if (result instanceof RegisterResult.Busy) {
                        messages.send(player, "error.busy");
                      } else {
                        messages.send(player, "error.internal");
                      }
                    }));
  }

  @Override
  public void onSwitchToRegister(Player player) {
    if (player != null) {
      openRegister(player);
    }
  }

  @Override
  public void onSwitchToLogin(Player player) {
    if (player != null) {
      openLogin(player);
    }
  }

  @Override
  public void onLogout(Player player) {
    if (player == null) {
      return;
    }
    if (!authStateRegistry.isAuthenticated(player.getName())) {
      messages.send(player, "auth.not-logged-in");
      return;
    }
    coordinator.invalidateSession(player.getName());
    coordinator.recordAudit(
        AuditType.LOGOUT, NameNormalizer.toKey(player.getName()), getPlayerIp(player), null);
    coordinator.setUnauthenticatedRegistered(player);
    if (sessionManager != null) {
      sessionManager.onLogout(player);
    }
    messages.send(player, "auth.logout-success");
    closeDialog(player);
  }

  @Override
  public void onCancel(Player player) {
    if (player != null) {
      dialogActive.remove(player.getUniqueId());
      if (config() != null && config().dialog().behavior().allowCommandFallback()) {
        messages.send(player, "prompt.login");
      }
    }
  }

  private void reopenOnFailure(Player player, boolean registration) {
    if (!isEnabled() || !opener.available()) {
      return;
    }
    SyAuthConfig.DialogConfig config = config().dialog();
    if (!config.reopenOnFailure()) {
      return;
    }
    if (registration && config.register().enabled()) {
      openRegister(player);
    } else if (config.login().enabled()) {
      openLogin(player);
    }
  }

  private void closeDialog(Player player) {
    dialogActive.remove(player.getUniqueId());
    if (isEnabled() && opener.available()) {
      opener.close(player);
    }
  }

  private void sendRegisterValidation(
      Player player, AuthCommandValidators.RegisterArgResult validation) {
    switch (validation) {
      case MISSING_PASSWORD -> messages.send(player, "command.register.usage");
      case MISSING_CONFIRMATION -> messages.send(player, "command.register.confirm-required");
      case PASSWORDS_DONT_MATCH -> messages.send(player, "command.register.passwords-dont-match");
      default -> messages.send(player, "command.register.usage");
    }
  }

  private void sendPasswordIssue(Player player, PasswordIssue issue) {
    SyAuthConfig config = config();
    switch (issue) {
      case TOO_SHORT ->
          messages.send(
              player,
              "password.too-short",
              Map.of("min", String.valueOf(config.auth().password().minLength())));
      case TOO_LONG ->
          messages.send(
              player,
              "password.too-long",
              Map.of("max", String.valueOf(config.auth().password().maxLength())));
      case CONTAINS_WHITESPACE -> messages.send(player, "password.whitespace");
      case SAME_AS_NAME -> messages.send(player, "password.same-as-name");
      case CONTAINS_NAME -> messages.send(player, "password.contains-name");
      case REPEATED_CHARACTER -> messages.send(player, "password.repeated-char");
      case COMMON_PASSWORD -> messages.send(player, "password.common");
      default -> messages.send(player, "error.internal");
    }
  }

  private String getPlayerIp(Player player) {
    java.net.InetSocketAddress addr = player.getAddress();
    if (addr != null && addr.getAddress() != null) {
      return com.syauth.core.net.IpPolicy.exact(addr.getAddress());
    }
    return "127.0.0.1";
  }
}
