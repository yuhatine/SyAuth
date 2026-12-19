package com.syauth.platform.paper.listener;

import com.syauth.core.account.NameNormalizer;
import com.syauth.core.audit.AuditType;
import com.syauth.core.auth.AuthState;
import com.syauth.platform.paper.antibot.AntiBotService;
import com.syauth.platform.paper.auth.NetworkSessionManager;
import com.syauth.platform.paper.auth.PlayerAuthCoordinator;
import com.syauth.platform.paper.auth.PreLoginCache;
import com.syauth.platform.paper.bedrock.BedrockAuthService;
import com.syauth.platform.paper.config.SyAuthConfig;
import com.syauth.platform.paper.message.MessageService;
import com.syauth.platform.paper.scheduler.SchedulerAdapter;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Listens for player join and quit events to initialize unauthenticated sessions or clean up
 * sessions, state, and reservations.
 */
public final class JoinQuitListener implements Listener {

  private final PreLoginCache preLoginCache;
  private final PlayerAuthCoordinator authCoordinator;
  private final MessageService messageService;
  private final AntiBotService antiBotService;
  private final Supplier<SyAuthConfig> configSupplier;
  private final SchedulerAdapter schedulerAdapter;
  private final BedrockAuthService bedrockAuth;
  private final NetworkSessionManager sessionManager;

  public JoinQuitListener(
      PreLoginCache preLoginCache,
      PlayerAuthCoordinator authCoordinator,
      MessageService messageService) {
    this(preLoginCache, authCoordinator, messageService, null, null, null, null, null);
  }

  public JoinQuitListener(
      PreLoginCache preLoginCache,
      PlayerAuthCoordinator authCoordinator,
      MessageService messageService,
      AntiBotService antiBotService,
      Supplier<SyAuthConfig> configSupplier,
      SchedulerAdapter schedulerAdapter) {
    this(
        preLoginCache,
        authCoordinator,
        messageService,
        antiBotService,
        configSupplier,
        schedulerAdapter,
        null,
        null);
  }

  public JoinQuitListener(
      PreLoginCache preLoginCache,
      PlayerAuthCoordinator authCoordinator,
      MessageService messageService,
      AntiBotService antiBotService,
      Supplier<SyAuthConfig> configSupplier,
      SchedulerAdapter schedulerAdapter,
      BedrockAuthService bedrockAuth) {
    this(
        preLoginCache,
        authCoordinator,
        messageService,
        antiBotService,
        configSupplier,
        schedulerAdapter,
        bedrockAuth,
        null);
  }

  public JoinQuitListener(
      PreLoginCache preLoginCache,
      PlayerAuthCoordinator authCoordinator,
      MessageService messageService,
      AntiBotService antiBotService,
      Supplier<SyAuthConfig> configSupplier,
      SchedulerAdapter schedulerAdapter,
      BedrockAuthService bedrockAuth,
      NetworkSessionManager sessionManager) {
    this.preLoginCache = Objects.requireNonNull(preLoginCache, "preLoginCache cannot be null");
    this.authCoordinator =
        Objects.requireNonNull(authCoordinator, "authCoordinator cannot be null");
    this.messageService = Objects.requireNonNull(messageService, "messageService cannot be null");
    this.antiBotService = antiBotService;
    this.configSupplier = configSupplier;
    this.schedulerAdapter = schedulerAdapter;
    this.bedrockAuth = bedrockAuth;
    this.sessionManager = sessionManager;
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void onPlayerJoin(PlayerJoinEvent event) {
    Player player = event.getPlayer();
    Optional<PreLoginCache.PreLoginSession> sessionOpt =
        preLoginCache.consume(player.getUniqueId());

    if (sessionOpt.isEmpty()) {
      player.kick(messageService.render("error.session-lost"));
      return;
    }

    PreLoginCache.PreLoginSession session = sessionOpt.get();
    if (bedrockAuth != null && bedrockAuth.shouldHandleJoin(player, session.challengeRequired())) {
      bedrockAuth.handleJoin(player, session.registered());
      return;
    }
    if (session.networkSessionValid() && sessionManager != null) {
      messageService.send(player, "session.restored");
      sessionManager.restoreAndAuthenticate(player, session.networkSession().orElseThrow());
      return;
    }
    if (session.registered() && authCoordinator.tryRestoreSession(player)) {
      return;
    }

    AuthState state =
        session.registered() ? AuthState.UNAUTHENTICATED_REGISTERED : AuthState.UNAUTHENTICATED_NEW;

    if (session.challengeRequired() && antiBotService != null) {
      authCoordinator.startSession(player, state, true);
      String nameKey = NameNormalizer.toKey(player.getName());
      String code = antiBotService.challengeService().start(nameKey);
      int ttl =
          configSupplier != null ? configSupplier.get().antiBot().challenge().ttlSeconds() : 30;
      messageService.send(
          player, "challenge.prompt", Map.of("code", code, "seconds", String.valueOf(ttl)));
      Title title =
          Title.title(
              Component.text(code, NamedTextColor.GOLD),
              Component.text("/captcha " + code, NamedTextColor.YELLOW));
      player.showTitle(title);
      String ip = authCoordinator.getPlayerIpKey(player).orElse(null);
      authCoordinator.recordAudit(AuditType.CHALLENGE_STARTED, nameKey, ip, null);
    } else {
      authCoordinator.startSession(player, state, false);
    }

    if (sessionManager != null) {
      sessionManager.onServerArrival(player, false);
    }

    if (antiBotService != null
        && configSupplier != null
        && configSupplier.get().antiBot().enabled()
        && schedulerAdapter != null) {
      int delaySeconds = configSupplier.get().antiBot().client().brandCheckDelaySeconds();
      long delayTicks = Math.max(1L, delaySeconds * 20L);
      schedulerAdapter.runSyncLater(
          () -> {
            if (player.isOnline()
                && !authCoordinator.authStateRegistry().isAuthenticated(player.getName())) {
              antiBotService.checkPostJoin(player, authCoordinator, messageService);
            }
          },
          delayTicks);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onPlayerQuit(PlayerQuitEvent event) {
    authCoordinator.endSession(event.getPlayer());
    if (antiBotService != null) {
      antiBotService.challengeService().cancel(NameNormalizer.toKey(event.getPlayer().getName()));
    }
  }
}
