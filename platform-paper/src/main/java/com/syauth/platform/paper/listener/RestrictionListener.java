package com.swiftlogin.platform.paper.listener;

import com.swiftlogin.core.account.NameNormalizer;
import com.swiftlogin.core.auth.AuthState;
import com.swiftlogin.core.auth.AuthStateRegistry;
import com.swiftlogin.platform.paper.antibot.AntiBotService;
import com.swiftlogin.platform.paper.message.MessageService;
import com.swiftlogin.platform.paper.scheduler.SchedulerAdapter;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;

/**
 * Enforces pre-login restrictions on unauthenticated players by cancelling interaction, movement,
 * inventory, chat, command, and damage events.
 */
public final class RestrictionListener implements Listener {

  private final AuthStateRegistry authStateRegistry;
  private volatile CommandGate commandGate;
  private final MessageService messageService;
  private final SchedulerAdapter schedulerAdapter;
  private final Clock clock;
  private final ConcurrentHashMap<UUID, Long> lastReminderMillis = new ConcurrentHashMap<>();

  private final AntiBotService antiBotService;

  public void updateCommandGate(CommandGate commandGate) {
    this.commandGate = Objects.requireNonNull(commandGate, "commandGate cannot be null");
  }

  public RestrictionListener(
      AuthStateRegistry authStateRegistry,
      CommandGate commandGate,
      MessageService messageService,
      SchedulerAdapter schedulerAdapter,
      Clock clock) {
    this(authStateRegistry, commandGate, messageService, schedulerAdapter, clock, null);
  }

  public RestrictionListener(
      AuthStateRegistry authStateRegistry,
      CommandGate commandGate,
      MessageService messageService,
      SchedulerAdapter schedulerAdapter,
      Clock clock,
      AntiBotService antiBotService) {
    this.authStateRegistry =
        Objects.requireNonNull(authStateRegistry, "authStateRegistry cannot be null");
    this.commandGate = Objects.requireNonNull(commandGate, "commandGate cannot be null");
    this.messageService = Objects.requireNonNull(messageService, "messageService cannot be null");
    this.schedulerAdapter =
        Objects.requireNonNull(schedulerAdapter, "schedulerAdapter cannot be null");
    this.clock = Objects.requireNonNull(clock, "clock cannot be null");
    this.antiBotService = antiBotService;
  }

  private boolean isUnauthenticated(Player player) {
    if (player == null) {
      return true;
    }
    return !authStateRegistry.isAuthenticated(player.getName());
  }

  private void notifyRestricted(Player player) {
    if (player == null) {
      return;
    }
    if (schedulerAdapter.isMainThread()) {
      sendRestrictedNotice(player);
    } else {
      schedulerAdapter.runSync(() -> sendRestrictedNotice(player));
    }
  }

  private void sendRestrictedNotice(Player player) {
    long now = clock.millis();
    UUID uuid = player.getUniqueId();
    Long last = lastReminderMillis.get(uuid);
    if (last != null && now - last < 3000L) {
      return;
    }
    lastReminderMillis.put(uuid, now);

    String nameKey = NameNormalizer.toKey(player.getName());
    if (antiBotService != null && antiBotService.challengeService().isPending(nameKey)) {
      messageService.send(player, "challenge.required");
      return;
    }

    AuthState state = authStateRegistry.get(nameKey).orElse(AuthState.UNAUTHENTICATED_REGISTERED);
    String key =
        (state == AuthState.UNAUTHENTICATED_NEW)
            ? "restriction.must-register"
            : "restriction.must-login";
    messageService.send(player, key);
  }

  // --- Movement Restrictions ---

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerMove(PlayerMoveEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      Location from = event.getFrom();
      Location to = event.getTo();
      if (to != null
          && (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ())) {
        event.setCancelled(true);
      }
    }
  }

  // --- Chat Restrictions ---

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onAsyncChat(AsyncChatEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
      notifyRestricted(event.getPlayer());
    }
  }

  @SuppressWarnings("deprecation")
  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onAsyncPlayerChat(AsyncPlayerChatEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
      notifyRestricted(event.getPlayer());
    }
  }

  // --- Command Restrictions ---

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerCommandPreprocess(PlayerCommandPreprocessEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      if (!commandGate.isAllowed(event.getMessage())) {
        event.setCancelled(true);
        notifyRestricted(event.getPlayer());
      }
    }
  }

  // --- Block & Bucket Restrictions ---

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onBlockBreak(BlockBreakEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onBlockPlace(BlockPlaceEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerBucketEmpty(PlayerBucketEmptyEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerBucketFill(PlayerBucketFillEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  // --- Interaction Restrictions ---

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerInteract(PlayerInteractEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerArmorStandManipulate(PlayerArmorStandManipulateEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerShearEntity(PlayerShearEntityEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerFish(PlayerFishEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerBedEnter(PlayerBedEnterEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerEditBook(PlayerEditBookEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onSignChange(SignChangeEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  // --- Inventory & Item Restrictions ---

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onInventoryOpen(InventoryOpenEvent event) {
    if (event.getPlayer() instanceof Player player && isUnauthenticated(player)) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onInventoryClick(InventoryClickEvent event) {
    if (event.getWhoClicked() instanceof Player player && isUnauthenticated(player)) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onInventoryDrag(InventoryDragEvent event) {
    if (event.getWhoClicked() instanceof Player player && isUnauthenticated(player)) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerDropItem(PlayerDropItemEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onEntityPickupItem(EntityPickupItemEvent event) {
    if (event.getEntity() instanceof Player player && isUnauthenticated(player)) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerItemConsume(PlayerItemConsumeEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onPlayerSwapHandItems(PlayerSwapHandItemsEvent event) {
    if (isUnauthenticated(event.getPlayer())) {
      event.setCancelled(true);
    }
  }

  // --- Vehicle Restrictions ---

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onVehicleEnter(VehicleEnterEvent event) {
    if (event.getEntered() instanceof Player player && isUnauthenticated(player)) {
      event.setCancelled(true);
    }
  }

  // --- Damage, Target & Food Restrictions ---

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onEntityDamage(EntityDamageEvent event) {
    if (event.getEntity() instanceof Player player && isUnauthenticated(player)) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
    if (event.getDamager() instanceof Player damager && isUnauthenticated(damager)) {
      event.setCancelled(true);
      return;
    }
    if (event.getDamager() instanceof Projectile projectile
        && projectile.getShooter() instanceof Player shooter
        && isUnauthenticated(shooter)) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onEntityTarget(EntityTargetEvent event) {
    if (event.getTarget() instanceof Player player && isUnauthenticated(player)) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onFoodLevelChange(FoodLevelChangeEvent event) {
    if (event.getEntity() instanceof Player player && isUnauthenticated(player)) {
      event.setCancelled(true);
    }
  }

  // --- Cleanup on Quit ---

  @EventHandler(priority = EventPriority.MONITOR)
  public void onPlayerQuit(PlayerQuitEvent event) {
    lastReminderMillis.remove(event.getPlayer().getUniqueId());
  }
}
