package com.yunexal.bodycamfx;

import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;

/**
 * Immutable configuration snapshot loaded from config.yml.
 */
public final class BodycamConfig {
    private final BodycamMode defaultMode;
    private final Set<String> ignoredWorlds;

    private final boolean opticsEnabled;
    private final NamespacedKey overlayKey;
    private final boolean injectIntoWornHelmets;

    private final boolean kinematicsEnabled;
    private final double chestLagGain;
    private final double springReturn;
    private final double strideSway;
    private final double breathSway;
    private final double landingDipScale;
    private final double damageFlinchScale;
    private final boolean suspendWhenFlying;
    private final float extremePitchCutoff;

    private final boolean flashlightEnabled;
    private final boolean toggleOnSwapHand;
    private final boolean requireSneakForFToggle;
    private final double maxDistance;
    private final int midLightLevel;
    private final int impactLightLevel;
    private final double batteryDrainPerSec;
    private final double batteryRechargePerSec;

    private final boolean hudEnabled;
    private final int hudUpdateTicks;
    private final String modelTag;
    private final ZoneId timezone;

    private final boolean acousticsEnabled;
    private final double tinnitusDamageThreshold;
    private final boolean chatPttClick;

    public BodycamConfig(FileConfiguration cfg) {
        this.defaultMode = BodycamMode.parseOrDefault(cfg.getString("default-mode", "FULL"), BodycamMode.FULL);
        this.ignoredWorlds = Set.copyOf(new HashSet<>(cfg.getStringList("ignored-worlds")));

        this.opticsEnabled = cfg.getBoolean("optics.enabled", true);
        NamespacedKey parsedOverlay = NamespacedKey.fromString(
                cfg.getString("optics.overlay-key", "bodycamfx:misc/bodycam_lens"));
        this.overlayKey = parsedOverlay != null ? parsedOverlay : new NamespacedKey("bodycamfx", "misc/bodycam_lens");
        this.injectIntoWornHelmets = cfg.getBoolean("optics.inject-into-worn-helmets", true);

        this.kinematicsEnabled = cfg.getBoolean("kinematics.enabled", true);
        this.chestLagGain = clamp(cfg.getDouble("kinematics.chest-lag-gain", 0.16), 0.0, 0.65);
        this.springReturn = clamp(cfg.getDouble("kinematics.spring-return", 0.30), 0.05, 0.90);
        this.strideSway = clamp(cfg.getDouble("kinematics.stride-sway", 0.40), 0.0, 2.0);
        this.breathSway = clamp(cfg.getDouble("kinematics.breath-sway", 0.16), 0.0, 1.5);
        this.landingDipScale = clamp(cfg.getDouble("kinematics.landing-dip-scale", 1.35), 0.0, 4.0);
        this.damageFlinchScale = clamp(cfg.getDouble("kinematics.damage-flinch-scale", 1.50), 0.0, 5.0);
        this.suspendWhenFlying = cfg.getBoolean("kinematics.suspend-when-flying", true);
        this.extremePitchCutoff = (float) clamp(cfg.getDouble("kinematics.extreme-pitch-cutoff", 80.0), 45.0, 89.0);

        this.flashlightEnabled = cfg.getBoolean("flashlight.enabled", true);
        this.toggleOnSwapHand = cfg.getBoolean("flashlight.toggle-on-swap-hand", true);
        this.requireSneakForFToggle = cfg.getBoolean("flashlight.require-sneak-for-f-toggle", false);
        this.maxDistance = clamp(cfg.getDouble("flashlight.max-distance", 22.0), 4.0, 48.0);
        this.midLightLevel = clampInt(cfg.getInt("flashlight.mid-light-level", 11), 1, 15);
        this.impactLightLevel = clampInt(cfg.getInt("flashlight.impact-light-level", 15), 1, 15);
        this.batteryDrainPerSec = Math.max(0.0, cfg.getDouble("flashlight.battery-drain-per-sec", 0.12));
        this.batteryRechargePerSec = Math.max(0.0, cfg.getDouble("flashlight.battery-recharge-per-sec", 0.06));

        this.hudEnabled = cfg.getBoolean("hud.enabled", true);
        this.hudUpdateTicks = clampInt(cfg.getInt("hud.update-ticks", 10), 1, 100);
        String rawTag = cfg.getString("hud.model-tag", "AXON BODY 4");
        this.modelTag = (rawTag != null && !rawTag.isBlank()) ? rawTag.trim() : "AXON BODY 4";

        ZoneId resolvedZone;
        try {
            resolvedZone = ZoneId.of(cfg.getString("hud.timezone", "UTC"));
        } catch (Exception ex) {
            resolvedZone = ZoneId.of("UTC");
        }
        this.timezone = resolvedZone;

        this.acousticsEnabled = cfg.getBoolean("acoustics.enabled", true);
        this.tinnitusDamageThreshold = Math.max(0.5, cfg.getDouble("acoustics.tinnitus-damage-threshold", 4.5));
        this.chatPttClick = cfg.getBoolean("acoustics.chat-ptt-click", true);
    }

    private static double clamp(double val, double min, double max) {
        return Math.max(min, Math.min(max, val));
    }

    private static int clampInt(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }

    public BodycamMode getDefaultMode() { return defaultMode; }
    public boolean isWorldIgnored(World world) { return world != null && ignoredWorlds.contains(world.getName()); }

    public boolean isOpticsEnabled() { return opticsEnabled; }
    public NamespacedKey getOverlayKey() { return overlayKey; }
    public boolean isInjectIntoWornHelmets() { return injectIntoWornHelmets; }

    public boolean isKinematicsEnabled() { return kinematicsEnabled; }
    public double getChestLagGain() { return chestLagGain; }
    public double getSpringReturn() { return springReturn; }
    public double getStrideSway() { return strideSway; }
    public double getBreathSway() { return breathSway; }
    public double getLandingDipScale() { return landingDipScale; }
    public double getDamageFlinchScale() { return damageFlinchScale; }
    public boolean isSuspendWhenFlying() { return suspendWhenFlying; }
    public float getExtremePitchCutoff() { return extremePitchCutoff; }

    public boolean isFlashlightEnabled() { return flashlightEnabled; }
    public boolean isToggleOnSwapHand() { return toggleOnSwapHand; }
    public boolean isRequireSneakForFToggle() { return requireSneakForFToggle; }
    public double getMaxDistance() { return maxDistance; }
    public int getMidLightLevel() { return midLightLevel; }
    public int getImpactLightLevel() { return impactLightLevel; }
    public double getBatteryDrainPerSec() { return batteryDrainPerSec; }
    public double getBatteryRechargePerSec() { return batteryRechargePerSec; }

    public boolean isHudEnabled() { return hudEnabled; }
    public int getHudUpdateTicks() { return hudUpdateTicks; }
    public String getModelTag() { return modelTag; }
    public ZoneId getTimezone() { return timezone; }

    public boolean isAcousticsEnabled() { return acousticsEnabled; }
    public double getTinnitusDamageThreshold() { return tinnitusDamageThreshold; }
    public boolean isChatPttClick() { return chatPttClick; }
}
