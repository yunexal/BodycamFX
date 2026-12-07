package com.yunexal.bodycamfx;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Renders the Axon telemetry HUD strictly via Adventure BossBar (Overlay.NOTCHED_10)
 * exclusively in BodycamMode.FULL — leaving the ActionBar 100% free for gameplay prompts.
 */
public final class AxonHudController {
    private static final DateTimeFormatter ISO_STAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssX", Locale.US);

    private final BodycamPlugin plugin;

    public AxonHudController(BodycamPlugin plugin) {
        this.plugin = plugin;
    }

    public void tickPlayer(Player player, BodycamSession session, long tick) {
        BodycamConfig cfg = plugin.getBodycamConfig();
        if (!shouldDisplayHud(player, session, cfg)) {
            removeBossBar(player, session);
            return;
        }
        if (session.getHudBossBar() == null || tick % cfg.getHudUpdateTicks() == 0) {
            updateBossBar(player, session, cfg, tick);
        }
    }

    public void forceUpdate(Player player, BodycamSession session) {
        if (player == null || session == null || !player.isOnline()) {
            return;
        }
        BodycamConfig cfg = plugin.getBodycamConfig();
        if (!shouldDisplayHud(player, session, cfg)) {
            removeBossBar(player, session);
            return;
        }
        updateBossBar(player, session, cfg, session.getTickCounter());
    }

    public void removeBossBar(Player player, BodycamSession session) {
        if (session == null) {
            return;
        }
        BossBar bar = session.getHudBossBar();
        if (bar != null) {
            if (player != null && player.isOnline()) {
                player.hideBossBar(bar);
            }
            session.setHudBossBar(null);
        }
    }

    public void removeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            BodycamSession session = plugin.getSession(player);
            if (session != null) {
                removeBossBar(player, session);
            }
        }
    }

    private static boolean shouldDisplayHud(Player player, BodycamSession session, BodycamConfig cfg) {
        return cfg.isHudEnabled()
                && session != null
                && session.getMode().showsHud()
                && session.isHudVisible()
                && player.getGameMode() != GameMode.SPECTATOR
                && !player.isDead()
                && !cfg.isWorldIgnored(player.getWorld());
    }

    private void updateBossBar(Player player, BodycamSession session, BodycamConfig cfg, long tick) {
        Component title = buildTitle(session, cfg, tick);
        float progress = (float) Math.max(0.0, Math.min(1.0, session.getBatteryPercent() / 100.0));
        BossBar.Color color = session.getBatteryPercent() < 15.0
                ? BossBar.Color.RED
                : (session.isFlashlightOn() ? BossBar.Color.YELLOW : BossBar.Color.WHITE);

        BossBar bar = session.getHudBossBar();
        if (bar == null) {
            bar = BossBar.bossBar(title, progress, color, BossBar.Overlay.NOTCHED_10);
            session.setHudBossBar(bar);
            player.showBossBar(bar);
        } else {
            bar.name(title);
            bar.progress(progress);
            if (bar.color() != color) {
                bar.color(color);
            }
        }
    }

    private Component buildTitle(BodycamSession session, BodycamConfig cfg, long tick) {
        boolean recPulse = ((tick / 10L) & 1L) == 0L;
        String stamp = ZonedDateTime.now(cfg.getTimezone()).format(ISO_STAMP_FORMAT);
        int batPct = (int) Math.round(session.getBatteryPercent());
        NamedTextColor batColor = batPct >= 50
                ? NamedTextColor.GREEN
                : (batPct >= 20 ? NamedTextColor.YELLOW : NamedTextColor.RED);

        boolean lightOn = session.isFlashlightOn();
        String lightLabel = lightOn ? "  [LIGHT ON]" : "  [LIGHT OFF]";

        return Component.text("● REC", recPulse ? NamedTextColor.RED : NamedTextColor.DARK_RED, TextDecoration.BOLD)
                .append(Component.text("  " + cfg.getModelTag() + "  //  ", NamedTextColor.WHITE))
                .append(Component.text(session.getUnitSerial(), NamedTextColor.AQUA))
                .append(Component.text("  |  " + stamp + "  |  ", NamedTextColor.GRAY))
                .append(Component.text("BAT " + batPct + "%", batColor))
                .append(Component.text(lightLabel, lightOn ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY));
    }
}
