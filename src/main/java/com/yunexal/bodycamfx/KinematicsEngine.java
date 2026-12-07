package com.yunexal.bodycamfx;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerRotation;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.UUID;

/**
 * Pure rotation-based bodycam kinematics engine (NO fake teleport packets).
 * Uses WrapperPlayServerPlayerRotation(dYaw, true, dPitch, true) on MC 1.21.2+ / 26.3
 * with true head-pose decoupling, chest-inertia lag, spring return, Lissajous walk sway,
 * breathing sway, landing dip, and ballistic/damage flinch.
 */
public final class KinematicsEngine implements Listener {
    private static final float DEADBAND_DEG = 0.004f;
    private static final float MAX_STEP_DEG = 2.2f;

    private final BodycamPlugin plugin;

    public KinematicsEngine(BodycamPlugin plugin) {
        this.plugin = plugin;
    }

    public void tickPlayer(Player player, BodycamSession session) {
        if (player == null || session == null || !player.isOnline()) {
            return;
        }
        BodycamConfig cfg = plugin.getBodycamConfig();
        Location eyeLoc = player.getEyeLocation();
        Location loc = player.getLocation();

        boolean onGround = ((Entity) player).isOnGround();
        UUID worldId = loc.getWorld() != null ? loc.getWorld().getUID() : null;
        if (worldId != null && !worldId.equals(session.getLastWorldId())) {
            session.setLastWorldId(worldId);
            session.resetKinematicsPose();
            session.resetImpulses();
            session.setAppliedYaw(0.0f);
            session.setAppliedPitch(0.0f);
            session.setWasOnGround(onGround);
        }

        // Decouple player's real mouse aim from our previously injected rotation offset
        float trueYaw = wrapDegreesFloat(eyeLoc.getYaw() - session.getAppliedYaw());
        float truePitch = clampFloat(eyeLoc.getPitch() - session.getAppliedPitch(), -90.0f, 90.0f);

        // Track horizontal speed & teleports
        double instantHoriz = 0.0;
        double dy = 0.0;
        if (session.isHasLastPos()) {
            double dx = loc.getX() - session.getLastX();
            double dz = loc.getZ() - session.getLastZ();
            dy = loc.getY() - session.getLastY();
            instantHoriz = Math.hypot(dx, dz);
        }
        session.setLastX(loc.getX());
        session.setLastY(loc.getY());
        session.setLastZ(loc.getZ());
        session.setHasLastPos(true);

        boolean teleported = instantHoriz > 1.45 || Math.abs(dy) > 2.5;
        if (teleported) {
            session.resetKinematicsPose();
            session.resetImpulses();
        } else {
            double weighted = onGround ? instantHoriz : instantHoriz * 0.30;
            session.setSmoothHorizontalSpeed(session.getSmoothHorizontalSpeed() * 0.72 + Math.min(weighted, 0.45) * 0.28);
        }

        // Track airborne fall distance for crisp landing dip
        boolean airborneEligible = !player.isFlying() && !player.isInsideVehicle()
                && !player.isInWater() && !player.isClimbing();
        if (!onGround && airborneEligible) {
            if (dy < 0.0) {
                session.setPeakAirFall(session.getPeakAirFall() + (-dy));
            }
        } else if (onGround && !session.isWasOnGround()) {
            double fall = session.getPeakAirFall();
            session.setPeakAirFall(0.0);
            if (fall > 0.85 && cfg.isKinematicsEnabled() && session.getMode().isActive() && !isSuspended(player, cfg, session, truePitch)) {
                double scale = cfg.getLandingDipScale() * session.getMode().kinematicsScale();
                double dipPitch = Math.min(3.2, Math.sqrt(fall - 0.5) * 1.15) * scale;
                double dipYaw = (Math.random() - 0.5) * 0.65 * scale;
                session.addRecoilImpulse(dipYaw, dipPitch);
            }
        } else {
            session.setPeakAirFall(0.0);
        }
        session.setWasOnGround(onGround);

        // Compute mouse turn delta cleanly without self-feedback
        double headDeltaYaw = 0.0;
        double headDeltaPitch = 0.0;
        if (session.isHasLastPose() && !teleported) {
            headDeltaYaw = shortestAngleDelta(session.getPrevTrueHeadYaw(), trueYaw);
            headDeltaPitch = truePitch - session.getPrevTrueHeadPitch();
            if (Math.abs(headDeltaYaw) > 65.0 || Math.abs(headDeltaPitch) > 65.0) {
                headDeltaYaw = 0.0;
                headDeltaPitch = 0.0;
            }
        }
        session.setPrevTrueHeadYaw(trueYaw);
        session.setPrevTrueHeadPitch(truePitch);
        session.setHasLastPose(true);

        boolean suspended = isSuspended(player, cfg, session, truePitch);
        double modeScale = session.getMode().kinematicsScale();
        double springDecay = 1.0 - cfg.getSpringReturn();

        float targetYaw = 0.0f;
        float targetPitch = 0.0f;

        if (suspended || modeScale <= 0.0) {
            session.setLagYaw(session.getLagYaw() * 0.5);
            session.setLagPitch(session.getLagPitch() * 0.5);
            session.setRecoilYaw(session.getRecoilYaw() * 0.5);
            session.setRecoilPitch(session.getRecoilPitch() * 0.5);
        } else {
            // Chest-inertia lag behind rapid head turns + spring return
            double lagGain = cfg.getChestLagGain() * modeScale;
            session.setLagYaw(clamp(session.getLagYaw() * springDecay - headDeltaYaw * lagGain, -3.5, 3.5));
            session.setLagPitch(clamp(session.getLagPitch() * springDecay - headDeltaPitch * lagGain * 0.75, -2.5, 2.5));

            // Exponential recoil/landing-dip recovery
            session.setRecoilYaw(session.getRecoilYaw() * 0.74);
            session.setRecoilPitch(session.getRecoilPitch() * 0.74);

            // Lissajous walking sway & breathing cycle
            double speed = session.getSmoothHorizontalSpeed();
            session.setSwayPhase(session.getSwayPhase() + 0.08 + Math.min(speed, 0.42) * 0.78);
            double phase = session.getSwayPhase();

            double breathAmp = (player.getFoodLevel() <= 8 || player.getHealth() <= 8.0) ? 1.85 : 1.0;
            double breathYaw = Math.sin(phase * 0.35 + 0.4) * cfg.getBreathSway() * 0.75 * breathAmp * modeScale;
            double breathPitch = Math.sin(phase * 0.53) * cfg.getBreathSway() * breathAmp * modeScale;

            double sprintMult = player.isSprinting() ? 1.38 : 1.0;
            double walkFactor = clamp(speed / 0.20, 0.0, 1.50) * sprintMult * modeScale;
            double walkYaw = Math.sin(phase) * cfg.getStrideSway() * walkFactor;
            double walkPitch = Math.sin(phase * 2.0 + 0.35) * (cfg.getStrideSway() * 0.70) * walkFactor;

            targetYaw = (float) (session.getLagYaw() + breathYaw + walkYaw + session.getRecoilYaw());
            targetPitch = (float) (session.getLagPitch() + breathPitch + walkPitch + session.getRecoilPitch());

            // Never push client pitch past vertical poles
            float minSafe = -88.5f - truePitch;
            float maxSafe = 88.5f - truePitch;
            targetPitch = clampFloat(targetPitch, minSafe, maxSafe);
        }

        float errYaw = targetYaw - session.getAppliedYaw();
        float errPitch = targetPitch - session.getAppliedPitch();

        float dYaw;
        float dPitch;
        if (suspended) {
            // Smooth spring return back to zero offset, snapping exact zero once tiny
            dYaw = Math.abs(errYaw) < 0.02f ? errYaw : clampFloat((float) (errYaw * cfg.getSpringReturn()), -MAX_STEP_DEG, MAX_STEP_DEG);
            dPitch = Math.abs(errPitch) < 0.02f ? errPitch : clampFloat((float) (errPitch * cfg.getSpringReturn()), -MAX_STEP_DEG, MAX_STEP_DEG);
        } else {
            dYaw = clampFloat(errYaw, -MAX_STEP_DEG, MAX_STEP_DEG);
            dPitch = clampFloat(errPitch, -MAX_STEP_DEG, MAX_STEP_DEG);
        }

        if (Math.abs(dYaw) < DEADBAND_DEG && Math.abs(dPitch) < DEADBAND_DEG) {
            return;
        }

        if (sendRelativeRotation(player, dYaw, dPitch)) {
            float nextAppliedYaw = session.getAppliedYaw() + dYaw;
            float nextAppliedPitch = session.getAppliedPitch() + dPitch;
            if (suspended && Math.abs(nextAppliedYaw) < 0.005f) {
                nextAppliedYaw = 0.0f;
            }
            if (suspended && Math.abs(nextAppliedPitch) < 0.005f) {
                nextAppliedPitch = 0.0f;
            }
            session.setAppliedYaw(nextAppliedYaw);
            session.setAppliedPitch(nextAppliedPitch);
        }
    }

    public void resetAppliedOffset(Player player, BodycamSession session) {
        if (player == null || session == null || !player.isOnline()) {
            return;
        }
        float undoYaw = -session.getAppliedYaw();
        float undoPitch = -session.getAppliedPitch();
        session.setAppliedYaw(0.0f);
        session.setAppliedPitch(0.0f);
        session.resetImpulses();
        if (Math.abs(undoYaw) >= DEADBAND_DEG || Math.abs(undoPitch) >= DEADBAND_DEG) {
            sendRelativeRotation(player, undoYaw, undoPitch);
        }
    }

    private boolean isSuspended(Player player, BodycamConfig cfg, BodycamSession session, float truePitch) {
        if (!cfg.isKinematicsEnabled() || session.getMode() == BodycamMode.OFF) {
            return true;
        }
        if (player.getGameMode() == GameMode.SPECTATOR || player.isDead() || player.isInsideVehicle()) {
            return true;
        }
        if (cfg.isSuspendWhenFlying() && player.isFlying()) {
            return true;
        }
        if (cfg.isWorldIgnored(player.getWorld())) {
            return true;
        }
        if (player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) {
            return true;
        }
        return Math.abs(truePitch) > cfg.getExtremePitchCutoff();
    }

    private boolean sendRelativeRotation(Player player, float dYaw, float dPitch) {
        try {
            if (PacketEvents.getAPI() == null || !PacketEvents.getAPI().isInitialized()) {
                return false;
            }
            User user = PacketEvents.getAPI().getPlayerManager().getUser(player);
            if (user == null || !user.getClientVersion().isNewerThanOrEquals(ClientVersion.V_1_21_2)) {
                return false;
            }
            PacketEvents.getAPI().getPlayerManager().sendPacket(
                    player,
                    new WrapperPlayServerPlayerRotation(dYaw, true, dPitch, true)
            );
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        BodycamConfig cfg = plugin.getBodycamConfig();
        BodycamSession session = plugin.getSession(player);
        if (session == null || !cfg.isKinematicsEnabled() || !session.getMode().isActive()
                || cfg.isWorldIgnored(player.getWorld()) || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        double dmg = event.getFinalDamage();
        if (dmg <= 0.25) {
            return;
        }
        double scale = cfg.getDamageFlinchScale() * session.getMode().kinematicsScale();
        double mag = Math.min(4.2, Math.sqrt(dmg) * scale);
        double yawKick = (Math.random() - 0.5) * 2.0 * mag;
        double pitchKick = -mag * 0.85;
        session.addRecoilImpulse(yawKick, pitchKick);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShootBow(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        BodycamConfig cfg = plugin.getBodycamConfig();
        BodycamSession session = plugin.getSession(player);
        if (session == null || !cfg.isKinematicsEnabled() || !session.getMode().isActive()
                || cfg.isWorldIgnored(player.getWorld()) || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        double scale = cfg.getDamageFlinchScale() * session.getMode().kinematicsScale();
        double dir = Math.random() < 0.5 ? -1.0 : 1.0;
        session.addRecoilImpulse(dir * 0.85 * scale, -1.9 * scale);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        BodycamSession session = plugin.getSession(event.getPlayer());
        if (session != null) {
            session.setAppliedYaw(0.0f);
            session.setAppliedPitch(0.0f);
            session.resetImpulses();
        }
    }

    private static double shortestAngleDelta(double fromDeg, double toDeg) {
        double diff = (toDeg - fromDeg) % 360.0;
        if (diff >= 180.0) diff -= 360.0;
        if (diff < -180.0) diff += 360.0;
        return diff;
    }

    private static float wrapDegreesFloat(float deg) {
        float d = deg % 360.0f;
        if (d >= 180.0f) d -= 360.0f;
        if (d < -180.0f) d += 360.0f;
        return d;
    }

    private static double clamp(double val, double min, double max) {
        return Math.max(min, Math.min(max, val));
    }

    private static float clampFloat(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }
}
