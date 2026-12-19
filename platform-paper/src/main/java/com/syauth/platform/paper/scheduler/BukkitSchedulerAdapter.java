package com.swiftlogin.platform.paper.scheduler;

import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

public final class BukkitSchedulerAdapter implements SchedulerAdapter {

  private final Plugin plugin;

  public BukkitSchedulerAdapter(Plugin plugin) {
    this.plugin = Objects.requireNonNull(plugin, "plugin cannot be null");
  }

  @Override
  public Task runSync(Runnable runnable) {
    Objects.requireNonNull(runnable, "runnable cannot be null");
    if (isMainThread()) {
      runnable.run();
      return () -> {};
    }
    BukkitTask task = Bukkit.getScheduler().runTask(plugin, runnable);
    return task::cancel;
  }

  @Override
  public Task runSyncLater(Runnable runnable, long delayTicks) {
    Objects.requireNonNull(runnable, "runnable cannot be null");
    BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, runnable, delayTicks);
    return task::cancel;
  }

  @Override
  public Task runSyncTimer(Runnable runnable, long delayTicks, long periodTicks) {
    Objects.requireNonNull(runnable, "runnable cannot be null");
    BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, runnable, delayTicks, periodTicks);
    return task::cancel;
  }

  @Override
  public Task runAsync(Runnable runnable) {
    Objects.requireNonNull(runnable, "runnable cannot be null");
    BukkitTask task = Bukkit.getScheduler().runTaskAsynchronously(plugin, runnable);
    return task::cancel;
  }

  @Override
  public Task runAsyncTimer(Runnable runnable, long delayTicks, long periodTicks) {
    Objects.requireNonNull(runnable, "runnable cannot be null");
    BukkitTask task =
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, runnable, delayTicks, periodTicks);
    return task::cancel;
  }

  @Override
  public boolean isMainThread() {
    return Bukkit.isPrimaryThread();
  }

  @Override
  public void cancelAll() {
    Bukkit.getScheduler().cancelTasks(plugin);
  }
}
