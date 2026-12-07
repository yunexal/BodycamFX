package com.yunexal.bodycamfx;

import com.github.retrooper.packetevents.PacketEvents;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * BodycamFX v2.0 entrypoint — Folia/Paper/Purpur 26.3 compatible tactical bodycam engine.
 */
public final class BodycamPlugin extends JavaPlugin implements Listener {
    private static BodycamPlugin instance;

    private final Map<UUID, BodycamSession> sessions = new ConcurrentHashMap<>();

    private volatile BodycamConfig bodycamConfig;
    private OpticsOverlayController opticsController;
    private KinematicsEngine kinematicsEngine;
    private AxonHudController hudController;
    private TacticalFlashlightController flashlightController;
    private AcousticsController acousticsController;
    private CommandHandler commandHandler;

    public static BodycamPlugin getInstance() {
        return instance;
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        this.bodycamConfig = new BodycamConfig(getConfig());

        this.opticsController = new OpticsOverlayController(this);
        this.kinematicsEngine = new KinematicsEngine(this);
        this.hudController = new AxonHudController(this);
        this.flashlightController = new TacticalFlashlightController(this);
        this.acousticsController = new AcousticsController(this);
        this.commandHandler = new CommandHandler(this);

        if (PacketEvents.getAPI() == null || !PacketEvents.getAPI().isInitialized()) {
            getLogger().warning("PacketEvents not initialized — rotation kinematics inactive until ready.");
        }

        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(this, this);
        pm.registerEvents(opticsController, this);
        pm.registerEvents(kinematicsEngine, this);
        pm.registerEvents(flashlightController, this);
        pm.registerEvents(acousticsController, this);

        PluginCommand cmd = getCommand("bodycam");
        if (cmd != null) {
            cmd.setExecutor(commandHandler);
            cmd.setTabCompleter(commandHandler);
        }

        for (Player player : Bukkit.getOnlinePlayers()) {
            attachSession(player);
        }

        getLogger().info("BodycamFX v" + getPluginMeta().getVersion() + " enabled (Paper/Purpur 26.3 & Folia).");
    }

    @Override
    public void onDisable() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            detachSession(player);
        }
        if (hudController != null) {
            hudController.removeAll();
        }
        if (opticsController != null) {
            opticsController.stripAllOnline();
        }
        sessions.clear();
        instance = null;
    }

    public void reloadPluginConfig() {
        reloadConfig();
        this.bodycamConfig = new BodycamConfig(getConfig());
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().run(this, task -> {
                if (!player.isOnline()) {
                    return;
                }
                BodycamSession session = getSession(player);
                if (session != null) {
                    opticsController.syncPlayer(player, session);
                    hudController.forceUpdate(player, session);
                }
            }, null);
        }
    }

    /**
     * Public API helper for external plugins (e.g., battery item consumption).
     */
    public boolean rechargeBattery(Player player, double amount) {
        return flashlightController != null && flashlightController.rechargeBattery(player, amount);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerJoin(PlayerJoinEvent event) {
        attachSession(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerQuit(PlayerQuitEvent event) {
        // Detach session after LOWEST listeners (OpticsOverlayController/Flashlight) stripped inventory/lights
        detachSession(event.getPlayer());
    }

    private void attachSession(Player player) {
        BodycamSession session = sessions.computeIfAbsent(
                player.getUniqueId(),
                uid -> new BodycamSession(uid, bodycamConfig.getDefaultMode())
        );

        ScheduledTask old = session.getTickTask();
        if (old != null) {
            old.cancel();
        }

        ScheduledTask task = player.getScheduler().runAtFixedRate(
                this,
                scheduled -> tickPlayer(player, session),
                () -> detachSession(player),
                1L,
                1L
        );
        session.setTickTask(task);
    }

    private void detachSession(Player player) {
        BodycamSession session = sessions.remove(player.getUniqueId());
        if (session == null) {
            return;
        }
        ScheduledTask task = session.getTickTask();
        if (task != null) {
            task.cancel();
            session.setTickTask(null);
        }
        if (player.isOnline()) {
            flashlightController.clearLights(player, session);
            kinematicsEngine.resetAppliedOffset(player, session);
            hudController.removeBossBar(player, session);
            opticsController.stripPlayerOptics(player);
        }
    }

    private void tickPlayer(Player player, BodycamSession session) {
        if (!player.isOnline() || !Bukkit.isOwnedByCurrentRegion(player)) {
            return;
        }
        long tick = session.incrementAndGetTick();
        kinematicsEngine.tickPlayer(player, session);
        flashlightController.tickPlayer(player, session, tick);
        hudController.tickPlayer(player, session, tick);
        if (tick % 20L == 0L) {
            opticsController.syncPlayer(player, session);
        }
    }

    public BodycamSession getSession(Player player) {
        return player != null ? sessions.get(player.getUniqueId()) : null;
    }

    public BodycamSession getSession(UUID playerId) {
        return playerId != null ? sessions.get(playerId) : null;
    }

    public BodycamConfig getBodycamConfig() {
        return bodycamConfig;
    }

    public OpticsOverlayController getOpticsController() {
        return opticsController;
    }

    public KinematicsEngine getKinematicsEngine() {
        return kinematicsEngine;
    }

    public AxonHudController getHudController() {
        return hudController;
    }

    public TacticalFlashlightController getFlashlightController() {
        return flashlightController;
    }

    public AcousticsController getAcousticsController() {
        return acousticsController;
    }
}
