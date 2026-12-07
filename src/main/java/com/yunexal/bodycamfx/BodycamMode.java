package com.yunexal.bodycamfx;

import java.util.Locale;

/**
 * Operating modes for the BodycamFX v2.0 tactical camera pipeline.
 */
public enum BodycamMode {
    /** Full tactical suite: optics overlay, full kinematics, Axon BossBar HUD, flashlight, acoustics. */
    FULL("FULL", true, true, 1.0),
    /** Minimal suite: optics overlay, gentler kinematics, no BossBar HUD. */
    MINIMAL("MINIMAL", true, false, 0.40),
    /** Cinematic bodycam: optics overlay, full kinematics, no BossBar HUD. */
    CINEMA("CINEMA", true, false, 1.0),
    /** Dormant mode: all overlays, HUD, kinematics, flashlight, and acoustics disabled. */
    OFF("OFF", false, false, 0.0);

    private final String label;
    private final boolean active;
    private final boolean hudShown;
    private final double kinematicsScale;

    BodycamMode(String label, boolean active, boolean hudShown, double kinematicsScale) {
        this.label = label;
        this.active = active;
        this.hudShown = hudShown;
        this.kinematicsScale = kinematicsScale;
    }

    public String displayName() {
        return label;
    }

    public boolean isActive() {
        return active;
    }

    public boolean showsHud() {
        return hudShown;
    }

    public double kinematicsScale() {
        return kinematicsScale;
    }

    /**
     * Parses a user-friendly mode name or alias; returns {@code null} if unrecognized.
     */
    public static BodycamMode parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "full", "on", "active", "tactical", "axon" -> FULL;
            case "minimal", "min", "lite", "light" -> MINIMAL;
            case "cinema", "cinematic", "film", "rec" -> CINEMA;
            case "off", "disable", "disabled", "none", "false" -> OFF;
            default -> null;
        };
    }

    /**
     * Parses a mode string with a fallback default if invalid.
     */
    public static BodycamMode parseOrDefault(String raw, BodycamMode fallback) {
        BodycamMode parsed = parse(raw);
        return parsed != null ? parsed : fallback;
    }
}
