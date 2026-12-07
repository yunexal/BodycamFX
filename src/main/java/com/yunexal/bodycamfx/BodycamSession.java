package com.yunexal.bodycamfx;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.block.data.BlockData;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player BodycamFX v2.0 runtime state, deterministic serial, kinematics, flashlight, and BossBar HUD handle.
 */
public final class BodycamSession {
    public record LightCellKey(UUID worldId, int x, int y, int z) {}

    private final UUID playerId;
    private final String unitSerial;
    private final Map<LightCellKey, BlockData> activeLightBlocks = new ConcurrentHashMap<>();

    private volatile ScheduledTask tickTask;
    private volatile BossBar hudBossBar;

    private volatile BodycamMode mode;
    private volatile BodycamMode lastActiveMode;
    private volatile boolean opticsEnabled = true;
    private volatile boolean hudVisible = true;
    private volatile boolean flashlightOn = false;

    private double batteryPercent = 100.0;
    private long tickCounter;
    private boolean sputterDarkPhase;

    // Kinematics pose & motion state
    private boolean hasLastPose;
    private float prevTrueHeadYaw;
    private float prevTrueHeadPitch;
    private UUID lastWorldId;

    private boolean hasLastPos;
    private double lastX;
    private double lastY;
    private double lastZ;
    private double smoothHorizontalSpeed;
    private double swayPhase;

    private double lagYaw;
    private double lagPitch;
    private double recoilYaw;
    private double recoilPitch;
    private float appliedYaw;
    private float appliedPitch;

    private boolean wasOnGround = true;
    private double peakAirFall;

    public BodycamSession(UUID playerId, BodycamMode initialMode) {
        this.playerId = playerId;
        this.unitSerial = computeDeterministicSerial(playerId);
        this.mode = initialMode != null ? initialMode : BodycamMode.FULL;
        this.lastActiveMode = this.mode.isActive() ? this.mode : BodycamMode.FULL;
    }

    private static String computeDeterministicSerial(UUID uuid) {
        long mixed = uuid.getMostSignificantBits() ^ uuid.getLeastSignificantBits();
        int fold = (int) (mixed ^ (mixed >>> 32));
        int num = Math.floorMod(fold, 9000) + 1000;
        return "X-" + num;
    }

    public void resetKinematicsPose() {
        this.hasLastPose = false;
        this.hasLastPos = false;
        this.smoothHorizontalSpeed = 0.0;
        this.lagYaw = 0.0;
        this.lagPitch = 0.0;
        this.peakAirFall = 0.0;
    }

    public void resetImpulses() {
        this.lagYaw = 0.0;
        this.lagPitch = 0.0;
        this.recoilYaw = 0.0;
        this.recoilPitch = 0.0;
    }

    public void resetSessionState(BodycamMode defaultMode) {
        this.mode = defaultMode != null ? defaultMode : BodycamMode.FULL;
        this.lastActiveMode = this.mode.isActive() ? this.mode : BodycamMode.FULL;
        this.opticsEnabled = true;
        this.hudVisible = true;
        this.flashlightOn = false;
        this.batteryPercent = 100.0;
        this.sputterDarkPhase = false;
        resetKinematicsPose();
        resetImpulses();
        this.appliedYaw = 0.0f;
        this.appliedPitch = 0.0f;
    }

    public UUID getPlayerId() { return playerId; }
    public String getUnitSerial() { return unitSerial; }
    public Map<LightCellKey, BlockData> getActiveLightBlocks() { return activeLightBlocks; }

    public ScheduledTask getTickTask() { return tickTask; }
    public void setTickTask(ScheduledTask tickTask) { this.tickTask = tickTask; }

    public BossBar getHudBossBar() { return hudBossBar; }
    public void setHudBossBar(BossBar hudBossBar) { this.hudBossBar = hudBossBar; }

    public BodycamMode getMode() { return mode; }
    public void setMode(BodycamMode mode) {
        if (mode == null) {
            return;
        }
        this.mode = mode;
        if (mode.isActive()) {
            this.lastActiveMode = mode;
        }
    }

    public BodycamMode getLastActiveMode() { return lastActiveMode; }

    public boolean isOpticsEnabled() { return opticsEnabled; }
    public void setOpticsEnabled(boolean opticsEnabled) { this.opticsEnabled = opticsEnabled; }

    public boolean isHudVisible() { return hudVisible; }
    public void setHudVisible(boolean hudVisible) { this.hudVisible = hudVisible; }

    public boolean isFlashlightOn() { return flashlightOn; }
    public void setFlashlightOn(boolean flashlightOn) { this.flashlightOn = flashlightOn; }

    public double getBatteryPercent() { return batteryPercent; }
    public void setBatteryPercent(double batteryPercent) {
        this.batteryPercent = Math.max(0.0, Math.min(100.0, batteryPercent));
    }

    public long incrementAndGetTick() { return ++tickCounter; }
    public long getTickCounter() { return tickCounter; }

    public boolean isSputterDarkPhase() { return sputterDarkPhase; }
    public void setSputterDarkPhase(boolean sputterDarkPhase) { this.sputterDarkPhase = sputterDarkPhase; }

    public boolean isHasLastPose() { return hasLastPose; }
    public void setHasLastPose(boolean hasLastPose) { this.hasLastPose = hasLastPose; }

    public float getPrevTrueHeadYaw() { return prevTrueHeadYaw; }
    public void setPrevTrueHeadYaw(float prevTrueHeadYaw) { this.prevTrueHeadYaw = prevTrueHeadYaw; }

    public float getPrevTrueHeadPitch() { return prevTrueHeadPitch; }
    public void setPrevTrueHeadPitch(float prevTrueHeadPitch) { this.prevTrueHeadPitch = prevTrueHeadPitch; }

    public UUID getLastWorldId() { return lastWorldId; }
    public void setLastWorldId(UUID lastWorldId) { this.lastWorldId = lastWorldId; }

    public boolean isHasLastPos() { return hasLastPos; }
    public void setHasLastPos(boolean hasLastPos) { this.hasLastPos = hasLastPos; }

    public double getLastX() { return lastX; }
    public void setLastX(double lastX) { this.lastX = lastX; }

    public double getLastY() { return lastY; }
    public void setLastY(double lastY) { this.lastY = lastY; }

    public double getLastZ() { return lastZ; }
    public void setLastZ(double lastZ) { this.lastZ = lastZ; }

    public double getSmoothHorizontalSpeed() { return smoothHorizontalSpeed; }
    public void setSmoothHorizontalSpeed(double smoothHorizontalSpeed) { this.smoothHorizontalSpeed = smoothHorizontalSpeed; }

    public double getSwayPhase() { return swayPhase; }
    public void setSwayPhase(double swayPhase) { this.swayPhase = swayPhase; }

    public double getLagYaw() { return lagYaw; }
    public void setLagYaw(double lagYaw) { this.lagYaw = lagYaw; }

    public double getLagPitch() { return lagPitch; }
    public void setLagPitch(double lagPitch) { this.lagPitch = lagPitch; }

    public double getRecoilYaw() { return recoilYaw; }
    public void setRecoilYaw(double recoilYaw) { this.recoilYaw = recoilYaw; }

    public double getRecoilPitch() { return recoilPitch; }
    public void setRecoilPitch(double recoilPitch) { this.recoilPitch = recoilPitch; }

    public void addRecoilImpulse(double yawDelta, double pitchDelta) {
        this.recoilYaw = Math.max(-10.0, Math.min(10.0, this.recoilYaw + yawDelta));
        this.recoilPitch = Math.max(-10.0, Math.min(10.0, this.recoilPitch + pitchDelta));
    }

    public float getAppliedYaw() { return appliedYaw; }
    public void setAppliedYaw(float appliedYaw) { this.appliedYaw = appliedYaw; }

    public float getAppliedPitch() { return appliedPitch; }
    public void setAppliedPitch(float appliedPitch) { this.appliedPitch = appliedPitch; }

    public boolean isWasOnGround() { return wasOnGround; }
    public void setWasOnGround(boolean wasOnGround) { this.wasOnGround = wasOnGround; }

    public double getPeakAirFall() { return peakAirFall; }
    public void setPeakAirFall(double peakAirFall) { this.peakAirFall = peakAirFall; }
}
