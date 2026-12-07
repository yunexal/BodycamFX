package com.yunexal.bodycamfx;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Ukrainian CLI & tab-completion handler for /bodycam (aliases: /bc, /bcam, /axon).
 */
public final class CommandHandler implements CommandExecutor, TabCompleter {
    private static final List<String> PLAYER_SUBS = List.of("toggle", "mode", "light", "hud", "lens", "status");
    private static final List<String> ADMIN_SUBS = List.of("toggle", "mode", "light", "hud", "lens", "battery", "status", "reload");
    private static final List<String> MODES = List.of("full", "minimal", "cinema", "off");
    private static final List<String> BATTERY_PRESETS = List.of("100", "75", "50", "25", "0");

    private final BodycamPlugin plugin;

    public CommandHandler(BodycamPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                if (!sender.hasPermission("bodycamfx.admin")) {
                    sender.sendMessage(Component.text("[BodycamFX] Недостатньо прав (потрібно bodycamfx.admin).", NamedTextColor.RED));
                    return true;
                }
                plugin.reloadPluginConfig();
                sender.sendMessage(Component.text("[BodycamFX] Конфігурацію перезавантажено та синхронізовано.", NamedTextColor.GREEN));
                return true;
            }
            case "battery", "bat" -> {
                if (!sender.hasPermission("bodycamfx.admin")) {
                    sender.sendMessage(Component.text("[BodycamFX] Недостатньо прав (потрібно bodycamfx.admin).", NamedTextColor.RED));
                    return true;
                }
                return handleBatteryCommand(sender, args);
            }
            default -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("[BodycamFX] Цю підкоманду може виконувати лише гравець.", NamedTextColor.RED));
                    return true;
                }
                BodycamSession session = plugin.getSession(player);
                if (session == null) {
                    sender.sendMessage(Component.text("[BodycamFX] Сесію ще не ініціалізовано.", NamedTextColor.RED));
                    return true;
                }
                switch (sub) {
                    case "toggle" -> {
                        BodycamMode next = session.getMode().isActive()
                                ? BodycamMode.OFF
                                : session.getLastActiveMode();
                        applyMode(player, session, next);
                        player.sendMessage(Component.text("[BodycamFX] Камера: ", NamedTextColor.GRAY)
                                .append(Component.text(next.isActive() ? "УВІМКНЕНО (" + next.displayName() + ")" : "ВИМКНЕНО (OFF)",
                                        next.isActive() ? NamedTextColor.GREEN : NamedTextColor.RED)));
                    }
                    case "mode" -> {
                        if (args.length < 2) {
                            player.sendMessage(Component.text("[BodycamFX] Використання: /" + label + " mode <full|minimal|cinema|off>", NamedTextColor.YELLOW));
                            return true;
                        }
                        BodycamMode parsed = BodycamMode.parse(args[1]);
                        if (parsed == null) {
                            player.sendMessage(Component.text("[BodycamFX] Невідомий режим '" + args[1] + "'. Доступні: full, minimal, cinema, off.", NamedTextColor.RED));
                            return true;
                        }
                        applyMode(player, session, parsed);
                        player.sendMessage(Component.text("[BodycamFX] Режим встановлено: ", NamedTextColor.GRAY)
                                .append(Component.text(parsed.displayName(), parsed.isActive() ? NamedTextColor.AQUA : NamedTextColor.RED)));
                    }
                    case "light", "flashlight", "fl" -> {
                        if (!session.getMode().isActive()) {
                            player.sendMessage(Component.text("[BodycamFX] Спочатку увімкніть камеру (/bodycam mode full).", NamedTextColor.YELLOW));
                            return true;
                        }
                        plugin.getFlashlightController().toggleFlashlight(player, session);
                        player.sendMessage(Component.text("[BodycamFX] Ліхтарик: ", NamedTextColor.GRAY)
                                .append(Component.text(session.isFlashlightOn() ? "УВІМКНЕНО" : "ВИМКНЕНО",
                                        session.isFlashlightOn() ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY)));
                    }
                    case "hud" -> {
                        boolean nextHud = !session.isHudVisible();
                        session.setHudVisible(nextHud);
                        plugin.getHudController().forceUpdate(player, session);
                        Component msg = Component.text("[BodycamFX] Axon HUD: ", NamedTextColor.GRAY)
                                .append(Component.text(nextHud ? "УВІМКНЕНО" : "ПРИХОВАНО",
                                        nextHud ? NamedTextColor.GREEN : NamedTextColor.RED));
                        if (nextHud && !session.getMode().showsHud()) {
                            msg = msg.append(Component.text(" (показується у режимі FULL)", NamedTextColor.DARK_GRAY));
                        }
                        player.sendMessage(msg);
                    }
                    case "lens", "optics", "overlay", "shader" -> {
                        boolean nextLens = !session.isOpticsEnabled();
                        session.setOpticsEnabled(nextLens);
                        plugin.getOpticsController().syncPlayer(player, session);
                        player.sendMessage(Component.text("[BodycamFX] Оптична лінза: ", NamedTextColor.GRAY)
                                .append(Component.text(nextLens ? "УВІМКНЕНО" : "ВИМКНЕНО",
                                        nextLens ? NamedTextColor.GREEN : NamedTextColor.RED)));
                    }
                    case "status" -> sendStatus(player, session);
                    default -> sendHelp(player);
                }
                return true;
            }
        }
    }

    private boolean handleBatteryCommand(CommandSender sender, String[] args) {
        Player target;
        String rawValue;

        if (args.length == 2) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("[BodycamFX] З консолі вкажіть гравця: /bodycam battery <гравець> <0..100>", NamedTextColor.RED));
                return true;
            }
            target = player;
            rawValue = args[1];
        } else if (args.length >= 3) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("[BodycamFX] Гравця '" + args[1] + "' не знайдено онлайн.", NamedTextColor.RED));
                return true;
            }
            rawValue = args[2];
        } else {
            sender.sendMessage(Component.text("[BodycamFX] Використання: /bodycam battery [гравець] <0..100>", NamedTextColor.YELLOW));
            return true;
        }

        double parsedPct;
        try {
            parsedPct = Double.parseDouble(rawValue);
        } catch (NumberFormatException ex) {
            sender.sendMessage(Component.text("[BodycamFX] Некоректне число: '" + rawValue + "'. Вкажіть від 0 до 100.", NamedTextColor.RED));
            return true;
        }
        if (Double.isNaN(parsedPct) || Double.isInfinite(parsedPct) || parsedPct < 0.0 || parsedPct > 100.0) {
            sender.sendMessage(Component.text("[BodycamFX] Значення заряду має бути в межах 0..100.", NamedTextColor.RED));
            return true;
        }

        target.getScheduler().run(plugin, task -> {
            if (plugin.getFlashlightController().setBattery(target, parsedPct)) {
                int rounded = (int) Math.round(parsedPct);
                sender.sendMessage(Component.text("[BodycamFX] Заряд батареї для " + target.getName() + " встановлено на " + rounded + "%.", NamedTextColor.GREEN));
            } else {
                sender.sendMessage(Component.text("[BodycamFX] Не вдалося знайти активну сесію для " + target.getName() + ".", NamedTextColor.RED));
            }
        }, null);
        return true;
    }

    private void applyMode(Player player, BodycamSession session, BodycamMode mode) {
        session.setMode(mode);
        if (!mode.isActive()) {
            session.setFlashlightOn(false);
            plugin.getFlashlightController().clearLights(player, session);
            plugin.getKinematicsEngine().resetAppliedOffset(player, session);
        }
        plugin.getOpticsController().syncPlayer(player, session);
        plugin.getHudController().forceUpdate(player, session);
    }

    private void sendStatus(Player player, BodycamSession session) {
        BodycamConfig cfg = plugin.getBodycamConfig();
        boolean ignored = cfg.isWorldIgnored(player.getWorld());
        int bat = (int) Math.round(session.getBatteryPercent());
        player.sendMessage(Component.text("═══ BodycamFX v" + plugin.getPluginMeta().getVersion() + " ═══", NamedTextColor.AQUA));
        player.sendMessage(Component.text("  Юніт: ", NamedTextColor.GRAY)
                .append(Component.text(session.getUnitSerial() + " (" + cfg.getModelTag() + ")", NamedTextColor.WHITE)));
        player.sendMessage(Component.text("  Режим: ", NamedTextColor.GRAY)
                .append(Component.text(session.getMode().displayName(), session.getMode().isActive() ? NamedTextColor.GREEN : NamedTextColor.RED))
                .append(ignored ? Component.text(" [СВІТ ІГНОРУЄТЬСЯ]", NamedTextColor.YELLOW) : Component.empty()));
        player.sendMessage(Component.text("  Лінза: ", NamedTextColor.GRAY)
                .append(Component.text(session.isOpticsEnabled() ? "УВІМК" : "ВИМК", session.isOpticsEnabled() ? NamedTextColor.GREEN : NamedTextColor.RED))
                .append(Component.text(" | HUD: ", NamedTextColor.GRAY))
                .append(Component.text(session.isHudVisible() ? "УВІМК" : "ПРИХОВ", session.isHudVisible() ? NamedTextColor.GREEN : NamedTextColor.RED)));
        player.sendMessage(Component.text("  Ліхтарик: ", NamedTextColor.GRAY)
                .append(Component.text(session.isFlashlightOn() ? "УВІМК" : "ВИМК", session.isFlashlightOn() ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY))
                .append(Component.text(" | Батарея: " + bat + "%", NamedTextColor.GRAY)));
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(Component.text("[BodycamFX v" + plugin.getPluginMeta().getVersion() + "] Доступні команди:", NamedTextColor.AQUA));
        sender.sendMessage(Component.text("  /bodycam toggle — увімкнути або вимкнути камеру", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("  /bodycam mode <full|minimal|cinema|off> — змінити режим", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("  /bodycam light — увімкнути/вимкнути тактичний ліхтарик", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("  /bodycam hud — показати/приховати Axon BossBar HUD", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("  /bodycam lens — показати/приховати оптичну лінзу", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("  /bodycam status — поточний статус модуля", NamedTextColor.GRAY));
        if (sender.hasPermission("bodycamfx.admin")) {
            sender.sendMessage(Component.text("  /bodycam battery [гравець] <0..100> — задати заряд батареї", NamedTextColor.DARK_GRAY));
            sender.sendMessage(Component.text("  /bodycam reload — перезавантажити config.yml", NamedTextColor.DARK_GRAY));
        }
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                @NotNull String alias, @NotNull String[] args) {
        boolean isAdmin = sender.hasPermission("bodycamfx.admin");
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> pool = isAdmin ? ADMIN_SUBS : PLAYER_SUBS;
            return pool.stream().filter(s -> s.startsWith(prefix)).toList();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            if ("mode".equals(sub)) {
                return MODES.stream().filter(m -> m.startsWith(prefix)).toList();
            }
            if (("battery".equals(sub) || "bat".equals(sub)) && isAdmin) {
                List<String> opts = new ArrayList<>();
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (online.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                        opts.add(online.getName());
                    }
                }
                for (String preset : BATTERY_PRESETS) {
                    if (preset.startsWith(prefix)) {
                        opts.add(preset);
                    }
                }
                return opts;
            }
        }
        if (args.length == 3 && ("battery".equals(sub) || "bat".equals(sub)) && isAdmin) {
            String prefix = args[2].toLowerCase(Locale.ROOT);
            return BATTERY_PRESETS.stream().filter(p -> p.startsWith(prefix)).toList();
        }
        return List.of();
    }
}
