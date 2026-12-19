package com.swiftlogin.platform.paper.antibot;

import com.swiftlogin.core.account.NameNormalizer;
import com.swiftlogin.core.antibot.AntiBotAction;
import com.swiftlogin.core.antibot.AssessmentStore;
import com.swiftlogin.core.antibot.AttackMode;
import com.swiftlogin.core.antibot.ChallengeHistory;
import com.swiftlogin.core.antibot.ChallengeService;
import com.swiftlogin.core.antibot.Decision;
import com.swiftlogin.core.antibot.JoinRateTracker;
import com.swiftlogin.core.antibot.NameHeuristics;
import com.swiftlogin.core.antibot.NameSeriesTracker;
import com.swiftlogin.core.antibot.RiskAssessment;
import com.swiftlogin.core.antibot.RiskEngine;
import com.swiftlogin.core.antibot.RiskInput;
import com.swiftlogin.core.antibot.RiskPresets;
import com.swiftlogin.core.antibot.Signal;
import com.swiftlogin.core.audit.AuditEvent;
import com.swiftlogin.core.audit.AuditService;
import com.swiftlogin.core.audit.AuditType;
import com.swiftlogin.core.auth.AuthState;
import com.swiftlogin.core.net.IpListLoader;
import com.swiftlogin.core.net.IpPolicy;
import com.swiftlogin.platform.paper.auth.PlayerAuthCoordinator;
import com.swiftlogin.platform.paper.config.SwiftLoginConfig;
import com.swiftlogin.platform.paper.message.MessageService;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;

/**
 * Coordinates anti-bot heuristics, connection tracking, IP CIDR sets, risk evaluation, and audit
 * logging on the Paper platform.
 */
public final class AntiBotService {

  private final Clock clock;
  private final Supplier<SwiftLoginConfig> configSupplier;
  private final JoinRateTracker joinRateTracker;
  private final NameSeriesTracker nameSeriesTracker;
  private final ChallengeHistory challengeHistory;
  private final ChallengeService challengeService;
  private final AssessmentStore assessmentStore;
  private final IpListLoader allowlistLoader;
  private final IpListLoader greylistLoader;
  private final IpListLoader blocklistLoader;
  private final AuditService auditService;
  private final Logger logger;
  private final MessageService messageService;
  private final AttackMode attackMode;

  private final LongAdder allowedCount = new LongAdder();
  private final LongAdder challengedCount = new LongAdder();
  private final LongAdder deniedCount = new LongAdder();
  private final LongAdder challengesPassedCount = new LongAdder();
  private final LongAdder challengesFailedCount = new LongAdder();

  public AntiBotService(
      Clock clock,
      Supplier<SwiftLoginConfig> configSupplier,
      JoinRateTracker joinRateTracker,
      NameSeriesTracker nameSeriesTracker,
      ChallengeHistory challengeHistory,
      AssessmentStore assessmentStore,
      IpListLoader allowlistLoader,
      IpListLoader greylistLoader,
      IpListLoader blocklistLoader,
      AuditService auditService,
      Logger logger) {
    this(
        clock,
        configSupplier,
        joinRateTracker,
        nameSeriesTracker,
        challengeHistory,
        assessmentStore,
        null,
        allowlistLoader,
        greylistLoader,
        blocklistLoader,
        auditService,
        logger,
        null);
  }

  public AntiBotService(
      Clock clock,
      Supplier<SwiftLoginConfig> configSupplier,
      JoinRateTracker joinRateTracker,
      NameSeriesTracker nameSeriesTracker,
      ChallengeHistory challengeHistory,
      AssessmentStore assessmentStore,
      ChallengeService challengeService,
      IpListLoader allowlistLoader,
      IpListLoader greylistLoader,
      IpListLoader blocklistLoader,
      AuditService auditService,
      Logger logger) {
    this(
        clock,
        configSupplier,
        joinRateTracker,
        nameSeriesTracker,
        challengeHistory,
        assessmentStore,
        challengeService,
        allowlistLoader,
        greylistLoader,
        blocklistLoader,
        auditService,
        logger,
        null);
  }

  public AntiBotService(
      Clock clock,
      Supplier<SwiftLoginConfig> configSupplier,
      JoinRateTracker joinRateTracker,
      NameSeriesTracker nameSeriesTracker,
      ChallengeHistory challengeHistory,
      AssessmentStore assessmentStore,
      ChallengeService challengeService,
      IpListLoader allowlistLoader,
      IpListLoader greylistLoader,
      IpListLoader blocklistLoader,
      AuditService auditService,
      Logger logger,
      MessageService messageService) {
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier cannot be null");
    this.joinRateTracker =
        Objects.requireNonNull(joinRateTracker, "joinRateTracker cannot be null");
    this.nameSeriesTracker =
        Objects.requireNonNull(nameSeriesTracker, "nameSeriesTracker cannot be null");
    this.challengeHistory =
        Objects.requireNonNull(challengeHistory, "challengeHistory cannot be null");
    this.assessmentStore =
        Objects.requireNonNull(assessmentStore, "assessmentStore cannot be null");
    this.challengeService =
        challengeService != null
            ? challengeService
            : new ChallengeService(
                clock,
                new java.security.SecureRandom(),
                configSupplier.get().antiBot().challenge().codeLength(),
                configSupplier.get().antiBot().challenge().ttlSeconds(),
                configSupplier.get().antiBot().challenge().maxAttempts());
    this.allowlistLoader =
        Objects.requireNonNull(allowlistLoader, "allowlistLoader cannot be null");
    this.greylistLoader = Objects.requireNonNull(greylistLoader, "greylistLoader cannot be null");
    this.blocklistLoader =
        Objects.requireNonNull(blocklistLoader, "blocklistLoader cannot be null");
    this.auditService = auditService;
    this.logger = logger != null ? logger : Logger.getLogger(AntiBotService.class.getName());
    this.messageService = messageService;
    this.attackMode = new AttackMode(clock);
    this.attackMode.addListener(
        (transition, mode, rate) -> handleAttackModeTransition(transition, mode, rate));
  }

  private void handleAttackModeTransition(
      AttackMode.Transition transition, AttackMode mode, int joinRate) {
    String msgKey;
    Map<String, String> placeholders = Map.of("rate", String.valueOf(joinRate));

    switch (transition) {
      case ATTACK_STARTED -> {
        logger.warning(
            "Anti-bot attack mode ACTIVATED (join rate: "
                + joinRate
                + "/10s). Verification challenged for new connections.");
        if (auditService != null) {
          auditService.record(
              new AuditEvent(0, AuditType.ATTACK_MODE_ON, null, null, "join-rate=" + joinRate));
        }
        msgKey = "antibot.attack-mode.on";
      }
      case ATTACK_ENDED -> {
        logger.info("Anti-bot attack mode DEACTIVATED. Join rate has returned to normal.");
        if (auditService != null) {
          auditService.record(
              new AuditEvent(0, AuditType.ATTACK_MODE_OFF, null, null, "join-rate=" + joinRate));
        }
        msgKey = "antibot.attack-mode.off";
      }
      case LOCKDOWN_ENGAGED -> {
        logger.warning("Anti-bot manual LOCKDOWN engaged.");
        if (auditService != null) {
          auditService.record(new AuditEvent(0, AuditType.LOCKDOWN, null, null, "manual=on"));
        }
        msgKey = "antibot.lockdown.on";
      }
      case LOCKDOWN_DISENGAGED -> {
        logger.info("Anti-bot manual LOCKDOWN disengaged.");
        if (auditService != null) {
          auditService.record(new AuditEvent(0, AuditType.LOCKDOWN, null, null, "manual=off"));
        }
        msgKey = "antibot.lockdown.off";
      }
      default -> {
        return;
      }
    }

    if (messageService != null) {
      try {
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
          if (p != null && p.hasPermission("swiftlogin.admin")) {
            messageService.send(p, msgKey, placeholders);
          }
        }
      } catch (Throwable ignored) {
      }
    }
  }

  /**
   * Records a raw incoming connection attempt in the join rate tracker.
   *
   * @param address client IP address
   */
  public void recordConnection(InetAddress address) {
    SwiftLoginConfig config = configSupplier.get();
    if (!config.antiBot().enabled()) {
      return;
    }
    IpPolicy ipPolicy =
        new IpPolicy(config.ip().treatLoopbackAsUnusable(), config.ip().exemptAddresses());
    Optional<String> ipKey = address != null ? ipPolicy.key(address) : Optional.empty();
    joinRateTracker.recordAttempt(ipKey);

    if (config.antiBot().attackMode().enabled()) {
      RiskPresets.EffectiveThresholds thresholds =
          RiskPresets.resolve(
              config.antiBot().preset(),
              config.antiBot().challengeThreshold(),
              config.antiBot().denyThreshold(),
              config.antiBot().attackMode().triggerJoinsPer10s());
      attackMode.check(
          joinRateTracker,
          thresholds.attackModeTrigger(),
          config.antiBot().attackMode().cooldownSeconds());
    }
  }

  /**
   * Evaluates anti-bot risk for a player connection during async pre-login.
   *
   * @param rawName player username as presented
   * @param address client IP address
   * @param accountExists whether an account row exists in the database
   * @param lastStoredIp last recorded login IP text from database, if any
   * @return computed risk assessment
   */
  public RiskAssessment evaluatePreLogin(
      String rawName, InetAddress address, boolean accountExists, Optional<String> lastStoredIp) {
    return evaluateInternal(rawName, address, accountExists, lastStoredIp, false, false, false);
  }

  public RiskAssessment evaluateInternal(
      String rawName,
      InetAddress address,
      boolean accountExists,
      Optional<String> lastStoredIp,
      boolean brandMissing,
      boolean brandBlocked,
      boolean localeMissing) {
    SwiftLoginConfig config = configSupplier.get();
    if (!config.antiBot().enabled()) {
      return new RiskAssessment(0, Collections.emptyList(), Decision.ALLOW);
    }

    String nameKey = NameNormalizer.toKey(rawName != null ? rawName : "");
    IpPolicy ipPolicy =
        new IpPolicy(config.ip().treatLoopbackAsUnusable(), config.ip().exemptAddresses());
    Optional<String> ipKey = address != null ? ipPolicy.key(address) : Optional.empty();
    Optional<String> lastIpKey =
        lastStoredIp != null && lastStoredIp.isPresent()
            ? ipPolicy.keyFromText(lastStoredIp.get())
            : Optional.empty();

    boolean onIpAllowlist = address != null && allowlistLoader.get().contains(address);
    boolean onGreylist = address != null && greylistLoader.get().contains(address);
    boolean onBlocklist = address != null && blocklistLoader.get().contains(address);

    boolean onNameAllowlist =
        config.antiBot().allowlistNames().stream()
            .anyMatch(n -> NameNormalizer.toKey(n).equals(nameKey));

    Duration joinWindow = Duration.ofSeconds(config.antiBot().joinRate().windowSeconds());
    int attemptsFromIp = ipKey.map(k -> joinRateTracker.attemptsFrom(k, joinWindow)).orElse(0);

    boolean suspiciousPattern =
        NameHeuristics.matchesAny(rawName, config.antiBot().names().compiledSuspiciousPatterns());
    boolean digitHeavy = NameHeuristics.digitHeavy(rawName);

    int seriesCount = 0;
    if (config.antiBot().names().seriesDetection() && ipKey.isPresent()) {
      Optional<String> seriesKey = NameHeuristics.seriesKey(rawName);
      if (seriesKey.isPresent()) {
        Duration seriesWindow = Duration.ofSeconds(config.antiBot().names().seriesWindowSeconds());
        seriesCount =
            nameSeriesTracker.recordAndCount(ipKey.get(), nameKey, seriesKey.get(), seriesWindow);
      }
    }

    int challengeFailures =
        ipKey.map(k -> challengeHistory.recentFailures(k, Duration.ofMinutes(30))).orElse(0);

    RiskInput input =
        new RiskInput(
            nameKey,
            ipKey,
            accountExists,
            lastIpKey,
            attemptsFromIp,
            onGreylist,
            onBlocklist,
            onIpAllowlist,
            onNameAllowlist,
            suspiciousPattern,
            seriesCount,
            digitHeavy,
            challengeFailures,
            attackMode != null && attackMode.isActive(),
            brandMissing,
            brandBlocked,
            localeMissing);

    RiskPresets.EffectiveThresholds thresholds =
        RiskPresets.resolve(
            config.antiBot().preset(),
            config.antiBot().challengeThreshold(),
            config.antiBot().denyThreshold(),
            config.antiBot().attackMode().triggerJoinsPer10s());

    RiskAssessment assessment =
        RiskEngine.safeEvaluate(
            input,
            thresholds.challengeThreshold(),
            thresholds.denyThreshold(),
            config.antiBot().weights());

    // Record decision counters
    if (assessment.decision() == Decision.DENY) {
      deniedCount.increment();
    } else if (assessment.decision() == Decision.CHALLENGE) {
      challengedCount.increment();
    } else {
      allowedCount.increment();
    }

    // Record latest assessment for this name in ring buffer
    assessmentStore.record(nameKey, assessment);

    // Audit when decision is not ALLOW
    if (auditService != null && assessment.decision() != Decision.ALLOW) {
      String signalsStr =
          assessment.signals().stream().map(Signal::code).collect(Collectors.joining(","));
      String detail =
          String.format(
              Locale.ROOT,
              "decision=%s;score=%d;signals=%s",
              assessment.decision().name().toLowerCase(Locale.ROOT),
              assessment.score(),
              signalsStr.isEmpty() ? "none" : signalsStr);
      String ipStr = address != null ? IpPolicy.exact(address) : null;
      auditService.record(new AuditEvent(0, AuditType.ANTIBOT_ASSESSED, nameKey, ipStr, detail));
    }

    return assessment;
  }

  public void checkPostJoin(
      Player player, PlayerAuthCoordinator coordinator, MessageService messageService) {
    if (player == null || !player.isOnline()) {
      return;
    }
    SwiftLoginConfig config = configSupplier.get();
    if (!config.antiBot().enabled()) {
      return;
    }

    String brand = player.getClientBrandName();
    boolean brandMissing = (brand == null || brand.isBlank());
    boolean brandBlocked =
        (brand != null && config.antiBot().client().blockedBrands().contains(brand));

    java.util.Locale loc = player.locale();
    String localeStr = loc != null ? loc.toString() : null;
    boolean localeMissing = (localeStr == null || localeStr.isBlank());

    InetAddress address = player.getAddress() != null ? player.getAddress().getAddress() : null;
    String name = player.getName();
    String nameKey = NameNormalizer.toKey(name);

    boolean accountExists =
        coordinator
            .authStateRegistry()
            .get(nameKey)
            .map(s -> s == AuthState.UNAUTHENTICATED_REGISTERED || s == AuthState.AUTHENTICATED)
            .orElse(false);

    RiskAssessment assessment =
        evaluateInternal(
            name,
            address,
            accountExists,
            Optional.empty(),
            brandMissing,
            brandBlocked,
            localeMissing);

    AntiBotAction action =
        AntiBotAction.decide(config.antiBot().mode(), assessment.decision(), false);

    if (action == AntiBotAction.DENY) {
      if (auditService != null) {
        String ipStr = address != null ? IpPolicy.exact(address) : null;
        String signalsStr =
            assessment.signals().stream().map(Signal::code).collect(Collectors.joining(","));
        String detail =
            String.format(
                Locale.ROOT,
                "decision=deny;score=%d;signals=%s",
                assessment.score(),
                signalsStr.isEmpty() ? "none" : signalsStr);
        auditService.record(new AuditEvent(0, AuditType.ANTIBOT_DENIED, nameKey, ipStr, detail));
      }
      player.kick(messageService.render("antibot.denied"));
    } else if (action == AntiBotAction.START_CHALLENGE) {
      if (!challengeService.isPending(nameKey)) {
        String code = challengeService.start(nameKey);
        coordinator.pauseTimeout(player.getUniqueId());
        int ttl = config.antiBot().challenge().ttlSeconds();
        messageService.send(
            player, "challenge.prompt", Map.of("code", code, "seconds", String.valueOf(ttl)));
        Title title =
            Title.title(
                Component.text(code, NamedTextColor.GOLD),
                Component.text("/captcha " + code, NamedTextColor.YELLOW));
        player.showTitle(title);
        String ip = coordinator.getPlayerIpKey(player).orElse(null);
        coordinator.recordAudit(AuditType.CHALLENGE_STARTED, nameKey, ip, null);
      }
    }
  }

  public void sweepExpiredChallenges(
      PlayerAuthCoordinator coordinator, MessageService messageService) {
    for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
      if (player == null || !player.isOnline()) {
        continue;
      }
      String nameKey = NameNormalizer.toKey(player.getName());
      if (challengeService.isExpired(nameKey)) {
        recordChallengeFailed();
        String ip = coordinator.getPlayerIpKey(player).orElse(null);
        coordinator.getPlayerIpKey(player).ifPresent(challengeHistory::recordFailure);
        coordinator.recordAudit(AuditType.CHALLENGE_FAILED, nameKey, ip, "reason=timeout");
        player.kick(messageService.render("challenge.failed"));
      }
    }
  }

  public AttackMode attackMode() {
    return attackMode;
  }

  public void recordChallengePassed() {
    challengesPassedCount.increment();
  }

  public void recordChallengeFailed() {
    challengesFailedCount.increment();
  }

  public long allowedCount() {
    return allowedCount.sum();
  }

  public long challengedCount() {
    return challengedCount.sum();
  }

  public long deniedCount() {
    return deniedCount.sum();
  }

  public long challengesPassedCount() {
    return challengesPassedCount.sum();
  }

  public long challengesFailedCount() {
    return challengesFailedCount.sum();
  }

  public ChallengeService challengeService() {
    return challengeService;
  }

  public AssessmentStore assessmentStore() {
    return assessmentStore;
  }

  public JoinRateTracker joinRateTracker() {
    return joinRateTracker;
  }

  public NameSeriesTracker nameSeriesTracker() {
    return nameSeriesTracker;
  }

  public ChallengeHistory challengeHistory() {
    return challengeHistory;
  }

  public IpListLoader allowlistLoader() {
    return allowlistLoader;
  }

  public IpListLoader greylistLoader() {
    return greylistLoader;
  }

  public IpListLoader blocklistLoader() {
    return blocklistLoader;
  }

  public void reloadLists() {
    allowlistLoader.reload();
    greylistLoader.reload();
    blocklistLoader.reload();
  }

  public List<String> reloadListsWithErrors() {
    List<String> errors = new java.util.ArrayList<>();
    errors.addAll(allowlistLoader.reloadWithErrors());
    errors.addAll(greylistLoader.reloadWithErrors());
    errors.addAll(blocklistLoader.reloadWithErrors());
    return errors;
  }

  public void purgeExpired() {
    joinRateTracker.purgeExpired();
    nameSeriesTracker.purgeExpired();
    challengeHistory.purgeExpired();
    challengeService.purgeExpired();
  }

  public Clock clock() {
    return clock;
  }
}
