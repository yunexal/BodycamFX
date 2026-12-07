package com.yunexal.bodycamfx;

import com.yunexal.bodycamfx.BodycamSession.LightCellKey;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Light;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Tactical raytraced flashlight:
 * - Toggles via F (PlayerSwapHandItemsEvent) respecting sneak config and world/mode guards
 * - Updates at most every 2 ticks, placing <= 2 virtual Material.LIGHT blocks (midpoint + 1 block before hit)
 * - Emits block-change packets ONLY when target coordinates/levels change, with chunk-loaded restore guards
 * - Models battery drain/recharge curve and <15% dying sputter.
 */
public final class TacticalFlashlightController implements Listener {
    private final BodycamPlugin plugin;

    public TacticalFlashlightController(BodycamPlugin plugin) {
        this.plugin = plugin;
    }

    public void tickPlayer(Player player, BodycamSession session, long tick) {
        if (player == null || session == null || !player.isOnline()) {
            return;
        }
        BodycamConfig cfg = plugin.getBodycamConfig();

        boolean eligible = cfg.isFlashlightEnabled()
                && session.getMode().isActive()
                && player.getGameMode() != GameMode.SPECTATOR
                && !player.isDead()
                && !cfg.isWorldIgnored(player.getWorld());

        if (!eligible) {
            if (session.isFlashlightOn()) {
                session.setFlashlightOn(false);
            }
            clearLights(player, session);
            return;
        }

        if (session.isFlashlightOn()) {
            double nextBattery = session.getBatteryPercent() - (cfg.getBatteryDrainPerSec() / 20.0);
            if (nextBattery <= 0.0) {
                session.setBatteryPercent(0.0);
                session.setFlashlightOn(false);
                session.setSputterDarkPhase(false);
                clearLights(player, session);
                player.playSound(player.getLocation(), Sound.BLOCK_COMPARATOR_CLICK, SoundCategory.PLAYERS, 0.55f, 1.15f);
                player.sendMessage(Component.text("[BodycamFX] Батарея ліхтарика розряджена (0%).", NamedTextColor.RED));
                plugin.getHudController().forceUpdate(player, session);
                return;
            }
            session.setBatteryPercent(nextBattery);

            if ((tick & 1L) == 0L) {
                updateBeam(player, session, cfg, nextBattery);
            }
        } else {
            session.setSputterDarkPhase(false);
            if (session.getBatteryPercent() < 100.0) {
                session.setBatteryPercent(session.getBatteryPercent() + (cfg.getBatteryRechargePerSec() / 20.0));
            }
            if (!session.getActiveLightBlocks().isEmpty()) {
                clearLights(player, session);
            }
        }
    }

    public void toggleFlashlight(Player player, BodycamSession session) {
        if (player == null || session == null) {
            return;
        }
        BodycamConfig cfg = plugin.getBodycamConfig();
        if (!cfg.isFlashlightEnabled() || !session.getMode().isActive()
                || player.getGameMode() == GameMode.SPECTATOR || player.isDead()
                || cfg.isWorldIgnored(player.getWorld())) {
            return;
        }

        if (!session.isFlashlightOn() && session.getBatteryPercent() < 2.0) {
            player.playSound(player.getLocation(), Sound.BLOCK_COMPARATOR_CLICK, SoundCategory.PLAYERS, 0.55f, 0.70f);
            player.sendMessage(Component.text("[BodycamFX] Низький заряд батареї — неможливо увімкнути ліхтарик.", NamedTextColor.RED));
            return;
        }

        boolean next = !session.isFlashlightOn();
        session.setFlashlightOn(next);
        session.setSputterDarkPhase(false);
        player.playSound(player.getLocation(), Sound.BLOCK_LEVER_CLICK, SoundCategory.PLAYERS,
                0.60f, next ? 1.75f : 1.25f);
        if (!next) {
            clearLights(player, session);
        }
        plugin.getHudController().forceUpdate(player, session);
    }

    public boolean rechargeBattery(Player player, double amount) {
        if (player == null || amount <= 0.0) {
            return false;
        }
        BodycamSession session = plugin.getSession(player);
        if (session == null) {
            return false;
        }
        session.setBatteryPercent(session.getBatteryPercent() + amount);
        plugin.getHudController().forceUpdate(player, session);
        return true;
    }

    public boolean setBattery(Player player, double percent) {
        if (player == null) {
            return false;
        }
        BodycamSession session = plugin.getSession(player);
        if (session == null) {
            return false;
        }
        session.setBatteryPercent(percent);
        if (session.getBatteryPercent() <= 0.0 && session.isFlashlightOn()) {
            session.setFlashlightOn(false);
            clearLights(player, session);
        }
        plugin.getHudController().forceUpdate(player, session);
        return true;
    }

    private void updateBeam(Player player, BodycamSession session, BodycamConfig cfg, double battery) {
        // Dying sputter effect below 15% battery
        int levelPenalty = 0;
        if (battery < 15.0) {
            double severity = (15.0 - battery) / 15.0; // 0..1
            double flickerChance = 0.10 + severity * 0.35;
            if (ThreadLocalRandom.current().nextDouble() < flickerChance) {
                if (!session.isSputterDarkPhase()) {
                    session.setSputterDarkPhase(true);
                    clearLights(player, session);
                    player.playSound(player.getLocation(), Sound.BLOCK_WOODEN_BUTTON_CLICK_OFF,
                            SoundCategory.PLAYERS, 0.15f, 1.65f);
                }
                return;
            }
            session.setSputterDarkPhase(false);
            levelPenalty = (int) Math.round(severity * 4.0);
        } else {
            session.setSputterDarkPhase(false);
        }

        Location eye = player.getEyeLocation();
        World world = eye.getWorld();
        if (world == null) {
            return;
        }

        Vector dir = eye.getDirection().normalize();
        double maxDist = cfg.getMaxDistance();
        RayTraceResult hit = world.rayTraceBlocks(eye, dir, maxDist, FluidCollisionMode.NEVER, true);
        double hitDist = (hit != null) ? hit.getHitPosition().distance(eye.toVector()) : maxDist;

        Map<LightCellKey, BlockData> desired = new HashMap<>(4);

        // 1. Midpoint sample (only if beam has room so we don't crowd the face)
        if (hitDist >= 3.0) {
            Location midLoc = eye.clone().add(dir.clone().multiply(hitDist * 0.5));
            addCandidateLight(world, midLoc, Math.max(1, cfg.getMidLightLevel() - levelPenalty), desired);
        }

        // 2. Impact sample: 1 block in front of the struck surface (or near max range in air)
        Location impactLoc;
        if (hit != null && hit.getHitBlock() != null) {
            BlockFace face = hit.getHitBlockFace() != null ? hit.getHitBlockFace() : BlockFace.UP;
            Block adjacent = hit.getHitBlock().getRelative(face);
            if (isLightPlaceable(adjacent.getType())) {
                impactLoc = adjacent.getLocation();
            } else {
                impactLoc = hit.getHitPosition().subtract(dir.clone().multiply(0.65)).toLocation(world);
            }
        } else {
            impactLoc = eye.clone().add(dir.clone().multiply(Math.max(1.5, maxDist - 0.5)));
        }
        addCandidateLight(world, impactLoc, Math.max(1, cfg.getImpactLightLevel() - levelPenalty), desired);

        Map<LightCellKey, BlockData> active = session.getActiveLightBlocks();
        if (desired.equals(active)) {
            return; // Nothing changed -> zero packets sent
        }

        // Restore stale light coordinates that left the beam (guarded by isChunkLoaded)
        active.entrySet().removeIf(entry -> {
            LightCellKey key = entry.getKey();
            if (desired.containsKey(key)) {
                return false;
            }
            restoreBlockIfLoaded(player, key);
            return true;
        });

        // Push only changed cells
        for (Map.Entry<LightCellKey, BlockData> entry : desired.entrySet()) {
            LightCellKey key = entry.getKey();
            BlockData nextData = entry.getValue();
            BlockData prevData = active.get(key);
            if (!nextData.equals(prevData)) {
                Location blockLoc = new Location(world, key.x(), key.y(), key.z());
                if (world.isChunkLoaded(key.x() >> 4, key.z() >> 4) && Bukkit.isOwnedByCurrentRegion(blockLoc)) {
                    player.sendBlockChange(blockLoc, nextData);
                    active.put(key, nextData);
                }
            }
        }
    }

    private static void addCandidateLight(World world, Location loc, int level, Map<LightCellKey, BlockData> desired) {
        int x = loc.getBlockX();
        int y = loc.getBlockY();
        int z = loc.getBlockZ();
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return;
        }
        if (!world.isChunkLoaded(x >> 4, z >> 4) || !Bukkit.isOwnedByCurrentRegion(loc)) {
            return;
        }
        Material mat = world.getBlockAt(x, y, z).getType();
        if (!isLightPlaceable(mat)) {
            return;
        }
        Light light = (Light) Material.LIGHT.createBlockData();
        light.setLevel(Math.max(1, Math.min(15, level)));
        light.setWaterlogged(mat == Material.WATER);
        desired.put(new LightCellKey(world.getUID(), x, y, z), light);
    }

    private static boolean isLightPlaceable(Material mat) {
        return mat == Material.AIR || mat == Material.CAVE_AIR || mat == Material.VOID_AIR || mat == Material.WATER;
    }

    private static void restoreBlockIfLoaded(Player player, LightCellKey key) {
        World world = Bukkit.getWorld(key.worldId());
        if (world == null || !world.equals(player.getWorld())) {
            return;
        }
        if (!world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) {
            return;
        }
        Location loc = new Location(world, key.x(), key.y(), key.z());
        if (Bukkit.isOwnedByCurrentRegion(loc)) {
            player.sendBlockChange(loc, world.getBlockAt(key.x(), key.y(), key.z()).getBlockData());
        }
    }

    public void clearLights(Player player, BodycamSession session) {
        if (session == null || session.getActiveLightBlocks().isEmpty()) {
            return;
        }
        if (player == null || !player.isOnline()) {
            session.getActiveLightBlocks().clear();
            return;
        }
        session.getActiveLightBlocks().keySet().removeIf(key -> {
            restoreBlockIfLoaded(player, key);
            return true;
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        BodycamConfig cfg = plugin.getBodycamConfig();
        if (!cfg.isFlashlightEnabled() || !cfg.isToggleOnSwapHand() || cfg.isWorldIgnored(player.getWorld())) {
            return;
        }
        if (player.getGameMode() == GameMode.SPECTATOR || player.isDead()) {
            return;
        }
        if (cfg.isRequireSneakForFToggle() && !player.isSneaking()) {
            return;
        }
        BodycamSession session = plugin.getSession(player);
        if (session == null || !session.getMode().isActive()) {
            return;
        }
        event.setCancelled(true);
        toggleFlashlight(player, session);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        BodycamSession session = plugin.getSession(player);
        if (session != null) {
            clearLights(player, session);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        BodycamSession session = plugin.getSession(player);
        if (session != null) {
            session.setFlashlightOn(false);
            clearLights(player, session);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        BodycamSession session = plugin.getSession(player);
        if (session != null) {
            clearLights(player, session);
        }
    }
}
