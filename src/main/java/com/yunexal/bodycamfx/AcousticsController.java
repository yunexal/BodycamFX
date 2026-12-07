package com.yunexal.bodycamfx;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

/**
 * Acoustic immersion controller:
 * - High-damage ear ring (tinnitus) & heavy heartbeat pulse
 * - Optional subtle radio Push-To-Talk (PTT) click/squelch on chat without modifying chat formatting.
 */
public final class AcousticsController implements Listener {
    private final BodycamPlugin plugin;

    public AcousticsController(BodycamPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeavyDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        BodycamConfig cfg = plugin.getBodycamConfig();
        if (!cfg.isAcousticsEnabled() || cfg.isWorldIgnored(player.getWorld())) {
            return;
        }
        BodycamSession session = plugin.getSession(player);
        if (session == null || !session.getMode().isActive() || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        if (event.getFinalDamage() >= cfg.getTinnitusDamageThreshold()) {
            Location loc = player.getLocation();
            player.playSound(loc, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.MASTER, 0.45f, 1.95f);
            player.playSound(loc, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.MASTER, 0.85f, 0.55f);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        BodycamConfig cfg = plugin.getBodycamConfig();
        if (!cfg.isAcousticsEnabled() || !cfg.isChatPttClick()) {
            return;
        }
        Player sender = event.getPlayer();
        if (cfg.isWorldIgnored(sender.getWorld())) {
            return;
        }
        BodycamSession senderSession = plugin.getSession(sender);
        if (senderSession == null || !senderSession.getMode().isActive()) {
            return;
        }

        for (Player recipient : Bukkit.getOnlinePlayers()) {
            if (cfg.isWorldIgnored(recipient.getWorld())) {
                continue;
            }
            BodycamSession recipientSession = plugin.getSession(recipient);
            if (recipientSession == null || !recipientSession.getMode().isActive()) {
                continue;
            }
            recipient.getScheduler().run(plugin, task -> {
                if (!recipient.isOnline()) {
                    return;
                }
                recipient.playSound(recipient.getLocation(), Sound.BLOCK_STONE_BUTTON_CLICK_ON,
                        SoundCategory.PLAYERS, 0.25f, 1.92f);
                recipient.getScheduler().runDelayed(plugin, t2 -> {
                    if (recipient.isOnline()) {
                        recipient.playSound(recipient.getLocation(), Sound.BLOCK_COMPARATOR_CLICK,
                                SoundCategory.PLAYERS, 0.20f, 1.65f);
                    }
                }, null, 2L);
            }, null);
        }
    }
}
