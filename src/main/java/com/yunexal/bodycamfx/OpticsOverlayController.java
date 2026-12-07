package com.yunexal.bodycamfx;

import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ListIterator;
import java.util.Set;

/**
 * Manages the optical camera_overlay helmet effect non-destructively:
 * - Equips an invisible virtual PAPER lens when the head slot is empty
 * - Injects cameraOverlay onto worn survival helmets while preserving their armor asset model
 * - Strips all virtual lenses and injected tags cleanly on disable, drop, death, or quit (LOWEST).
 */
public final class OpticsOverlayController implements Listener {
    private static final int HELMET_SLOT = 39;
    private static final int CRAFTING_HELMET_RAW_SLOT = 5;

    private static final Set<Material> HEAD_BLOCKS = Set.of(
            Material.PLAYER_HEAD,
            Material.SKELETON_SKULL,
            Material.WITHER_SKELETON_SKULL,
            Material.ZOMBIE_HEAD,
            Material.CREEPER_HEAD,
            Material.DRAGON_HEAD,
            Material.PIGLIN_HEAD
    );

    private final BodycamPlugin plugin;
    private final NamespacedKey virtualLensKey;
    private final NamespacedKey injectedOverlayKey;
    private final NamespacedKey hadCustomEquippableKey;

    public OpticsOverlayController(BodycamPlugin plugin) {
        this.plugin = plugin;
        this.virtualLensKey = new NamespacedKey(plugin, "virtual_lens");
        this.injectedOverlayKey = new NamespacedKey(plugin, "injected_overlay");
        this.hadCustomEquippableKey = new NamespacedKey(plugin, "had_custom_equippable");
    }

    public boolean shouldShowOptics(Player player, BodycamSession session) {
        BodycamConfig cfg = plugin.getBodycamConfig();
        return cfg.isOpticsEnabled()
                && session != null
                && session.getMode().isActive()
                && session.isOpticsEnabled()
                && player.getGameMode() != GameMode.SPECTATOR
                && !player.isDead()
                && !cfg.isWorldIgnored(player.getWorld());
    }

    /**
     * Synchronizes the player's helmet slot with their current optics state without spurious packets.
     */
    public void syncPlayer(Player player, BodycamSession session) {
        if (player == null || !player.isOnline()) {
            return;
        }
        BodycamConfig cfg = plugin.getBodycamConfig();
        PlayerInventory inv = player.getInventory();
        stripStrayVirtualLensesOutsideHead(inv);

        if (!shouldShowOptics(player, session)) {
            stripPlayerOptics(player);
            return;
        }

        NamespacedKey overlayKey = cfg.getOverlayKey();
        ItemStack helmet = inv.getHelmet();

        if (helmet == null || helmet.getType().isAir()) {
            inv.setHelmet(createVirtualLens(overlayKey));
            return;
        }

        if (isVirtualLens(helmet)) {
            Equippable cur = helmet.getData(DataComponentTypes.EQUIPPABLE);
            if (cur == null || cur.cameraOverlay() == null
                    || !cur.cameraOverlay().asString().equals(overlayKey.asString())) {
                inv.setHelmet(createVirtualLens(overlayKey));
            }
            return;
        }

        if (cfg.isInjectIntoWornHelmets()) {
            ItemStack updated = injectOverlayIfEligible(helmet, overlayKey);
            if (updated != null) {
                inv.setHelmet(updated);
            }
        } else if (isInjectedOverlay(helmet)) {
            inv.setHelmet(stripOverlayCopy(helmet));
        }
    }

    /**
     * Removes any virtual lens and strips injected overlay metadata from the player's inventory.
     */
    public void stripPlayerOptics(Player player) {
        if (player == null) {
            return;
        }
        PlayerInventory inv = player.getInventory();
        ItemStack helmet = inv.getHelmet();
        if (helmet != null && !helmet.getType().isAir()) {
            if (isVirtualLens(helmet)) {
                inv.setHelmet(null);
            } else if (isInjectedOverlay(helmet)) {
                inv.setHelmet(stripOverlayCopy(helmet));
            }
        }
        stripAllVirtualLenses(inv);
    }

    public boolean isVirtualLens(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return false;
        }
        return stack.getPersistentDataContainer().has(virtualLensKey, PersistentDataType.BYTE);
    }

    public boolean isInjectedOverlay(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return false;
        }
        return stack.getPersistentDataContainer().has(injectedOverlayKey, PersistentDataType.BYTE);
    }

    private ItemStack createVirtualLens(NamespacedKey overlayKey) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text("Axon Optical Lens", NamedTextColor.DARK_GRAY));
        meta.setHideTooltip(true);
        meta.setItemModel(NamespacedKey.minecraft("air"));
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);

        EquippableComponent eq = meta.getEquippable();
        eq.setSlot(EquipmentSlot.HEAD);
        eq.setCameraOverlay(overlayKey);
        eq.setSwappable(true);
        eq.setEquipOnInteract(false);
        eq.setDispensable(false);
        eq.setDamageOnHurt(false);
        meta.setEquippable(eq);

        meta.getPersistentDataContainer().set(virtualLensKey, PersistentDataType.BYTE, (byte) 1);
        stack.setItemMeta(meta);
        return stack;
    }

    private ItemStack injectOverlayIfEligible(ItemStack original, NamespacedKey overlayKey) {
        if (original == null || original.getType().isAir() || isVirtualLens(original)) {
            return null;
        }
        if (original.getType() == Material.CARVED_PUMPKIN) {
            return null;
        }

        boolean alreadyInjected = isInjectedOverlay(original);
        Equippable existing = original.getData(DataComponentTypes.EQUIPPABLE);
        if (existing != null) {
            if (existing.slot() != EquipmentSlot.HEAD) {
                return null;
            }
            if (!alreadyInjected && existing.cameraOverlay() != null) {
                return null;
            }
            if (alreadyInjected && existing.cameraOverlay() != null
                    && existing.cameraOverlay().asString().equals(overlayKey.asString())) {
                return null;
            }
        }

        ItemStack copy = original.clone();
        if (!alreadyInjected && copy.isDataOverridden(DataComponentTypes.EQUIPPABLE)) {
            copy.editPersistentDataContainer(pdc -> pdc.set(hadCustomEquippableKey, PersistentDataType.BYTE, (byte) 1));
        }

        Equippable.Builder builder = (existing != null)
                ? existing.toBuilder()
                : Equippable.equippable(EquipmentSlot.HEAD).swappable(true).equipOnInteract(false);

        if (existing == null || existing.assetId() == null) {
            NamespacedKey fallbackModel = resolveVanillaArmorModel(copy.getType());
            if (fallbackModel != null) {
                builder.assetId(fallbackModel);
            }
        }
        builder.cameraOverlay(overlayKey);

        copy.setData(DataComponentTypes.EQUIPPABLE, builder.build());
        copy.editPersistentDataContainer(pdc -> pdc.set(injectedOverlayKey, PersistentDataType.BYTE, (byte) 1));
        return copy;
    }

    public ItemStack stripOverlayCopy(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !isInjectedOverlay(stack)) {
            return stack;
        }
        ItemStack copy = stack.clone();
        boolean hadCustom = copy.getPersistentDataContainer().has(hadCustomEquippableKey, PersistentDataType.BYTE);
        if (hadCustom) {
            Equippable cur = copy.getData(DataComponentTypes.EQUIPPABLE);
            if (cur != null) {
                copy.setData(DataComponentTypes.EQUIPPABLE, cur.toBuilder().cameraOverlay(null).build());
            }
        } else {
            copy.resetData(DataComponentTypes.EQUIPPABLE);
        }
        copy.editPersistentDataContainer(pdc -> {
            pdc.remove(injectedOverlayKey);
            pdc.remove(hadCustomEquippableKey);
        });
        return copy;
    }

    private void stripAllVirtualLenses(PlayerInventory inv) {
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType().isAir()) {
                continue;
            }
            if (isVirtualLens(item)) {
                inv.setItem(i, null);
            } else if (isInjectedOverlay(item)) {
                inv.setItem(i, stripOverlayCopy(item));
            }
        }
    }

    private void stripStrayVirtualLensesOutsideHead(PlayerInventory inv) {
        for (int i = 0; i < inv.getSize(); i++) {
            if (i == HELMET_SLOT) {
                continue;
            }
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType().isAir()) {
                continue;
            }
            if (isVirtualLens(item)) {
                inv.setItem(i, null);
            } else if (isInjectedOverlay(item)) {
                inv.setItem(i, stripOverlayCopy(item));
            }
        }
    }

    private static boolean canEquipOnHead(ItemStack stack, GameMode gameMode) {
        if (stack == null || stack.getType().isAir()) {
            return false;
        }
        if (gameMode == GameMode.CREATIVE) {
            return true;
        }
        Equippable eq = stack.getData(DataComponentTypes.EQUIPPABLE);
        if (eq != null && eq.slot() == EquipmentSlot.HEAD) {
            return true;
        }
        return stack.getType() == Material.CARVED_PUMPKIN || HEAD_BLOCKS.contains(stack.getType());
    }

    private static NamespacedKey resolveVanillaArmorModel(Material material) {
        return switch (material) {
            case LEATHER_HELMET -> NamespacedKey.minecraft("leather");
            case CHAINMAIL_HELMET -> NamespacedKey.minecraft("chainmail");
            case COPPER_HELMET -> NamespacedKey.minecraft("copper");
            case IRON_HELMET -> NamespacedKey.minecraft("iron");
            case GOLDEN_HELMET -> NamespacedKey.minecraft("gold");
            case DIAMOND_HELMET -> NamespacedKey.minecraft("diamond");
            case NETHERITE_HELMET -> NamespacedKey.minecraft("netherite");
            case TURTLE_HELMET -> NamespacedKey.minecraft("turtle_scute");
            default -> null;
        };
    }

    private void scheduleSync(Player player) {
        player.getScheduler().run(plugin, task -> {
            if (player.isOnline()) {
                syncPlayer(player, plugin.getSession(player));
            }
        }, null);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        player.getScheduler().runDelayed(plugin, task -> {
            if (player.isOnline()) {
                syncPlayer(player, plugin.getSession(player));
            }
        }, null, 2L);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        // Run at LOWEST so world/inventory save plugins never persist virtual lens or injected tags
        stripPlayerOptics(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        if (plugin.getBodycamConfig().isWorldIgnored(player.getWorld())) {
            stripPlayerOptics(player);
        } else {
            scheduleSync(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        if (event.getNewGameMode() == GameMode.SPECTATOR) {
            stripPlayerOptics(player);
        } else {
            scheduleSync(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        player.getScheduler().runDelayed(plugin, task -> {
            if (player.isOnline()) {
                syncPlayer(player, plugin.getSession(player));
            }
        }, null, 2L);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        ListIterator<ItemStack> dropIt = event.getDrops().listIterator();
        while (dropIt.hasNext()) {
            ItemStack drop = dropIt.next();
            if (isVirtualLens(drop)) {
                dropIt.remove();
            } else if (isInjectedOverlay(drop)) {
                dropIt.set(stripOverlayCopy(drop));
            }
        }
        for (int i = 0; i < event.getItemsToKeep().size(); i++) {
            ItemStack kept = event.getItemsToKeep().get(i);
            if (isVirtualLens(kept)) {
                event.getItemsToKeep().remove(i--);
            } else if (isInjectedOverlay(kept)) {
                event.getItemsToKeep().set(i, stripOverlayCopy(kept));
            }
        }
        stripPlayerOptics(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArmorChange(PlayerArmorChangeEvent event) {
        if (event.getSlot() == EquipmentSlot.HEAD) {
            scheduleSync(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        PlayerInventory inv = player.getInventory();

        // Handle direct interaction with helmet slot (slot 39)
        if (event.getClickedInventory() == inv && event.getSlot() == HELMET_SLOT) {
            ItemStack current = event.getCurrentItem();
            if (isVirtualLens(current)) {
                event.setCancelled(true);
                if (event.getClick() == ClickType.NUMBER_KEY) {
                    int hotbar = event.getHotbarButton();
                    if (hotbar >= 0 && hotbar < 9) {
                        ItemStack hotbarItem = inv.getItem(hotbar);
                        if (canEquipOnHead(hotbarItem, player.getGameMode())) {
                            ItemStack toEquip = hotbarItem.clone();
                            if (hotbarItem.getAmount() > 1) {
                                toEquip.setAmount(1);
                                hotbarItem.setAmount(hotbarItem.getAmount() - 1);
                                inv.setItem(hotbar, hotbarItem);
                            } else {
                                inv.setItem(hotbar, null);
                            }
                            inv.setHelmet(toEquip);
                            scheduleSync(player);
                        }
                    }
                    return;
                }

                ItemStack cursor = event.getCursor();
                if (canEquipOnHead(cursor, player.getGameMode())) {
                    ItemStack toEquip = cursor.clone();
                    if (cursor.getAmount() > 1) {
                        toEquip.setAmount(1);
                        cursor.setAmount(cursor.getAmount() - 1);
                        event.getView().setCursor(cursor);
                    } else {
                        event.getView().setCursor(null);
                    }
                    inv.setHelmet(toEquip);
                    scheduleSync(player);
                }
                return;
            }

            if (isInjectedOverlay(current)) {
                event.setCurrentItem(stripOverlayCopy(current));
                scheduleSync(player);
                return;
            }
        }

        // Allow shift-clicking a real helmet from inventory to replace the invisible virtual lens seamlessly
        if (event.isShiftClick()
                && event.getClickedInventory() == inv
                && event.getSlot() != HELMET_SLOT
                && isVirtualLens(inv.getHelmet())
                && canEquipOnHead(event.getCurrentItem(), player.getGameMode())) {
            inv.setHelmet(null);
            scheduleSync(player);
            return;
        }

        // Safety: never allow clicking/moving a stray virtual lens elsewhere
        if (isVirtualLens(event.getCurrentItem()) || isVirtualLens(event.getCursor())) {
            event.setCancelled(true);
            if (isVirtualLens(event.getCursor())) {
                event.getView().setCursor(null);
            }
            scheduleSync(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getInventory().getType() == InventoryType.CRAFTING
                && event.getRawSlots().contains(CRAFTING_HELMET_RAW_SLOT)) {
            PlayerInventory inv = player.getInventory();
            if (isVirtualLens(inv.getHelmet())) {
                if (canEquipOnHead(event.getOldCursor(), player.getGameMode())) {
                    inv.setHelmet(null);
                    scheduleSync(player);
                } else {
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
    public void onRightClickEquip(PlayerInteractEvent event) {
        if (event.useItemInHand() == Event.Result.DENY) {
            return;
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack hand = event.getItem();
        if (hand == null || hand.getType().isAir()) {
            return;
        }
        Player player = event.getPlayer();
        PlayerInventory inv = player.getInventory();
        if (isVirtualLens(inv.getHelmet()) && canEquipOnHead(hand, player.getGameMode())) {
            // Clear virtual lens first so Equippable swap never moves virtual PAPER into the player's hand
            inv.setHelmet(null);
            scheduleSync(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        ItemStack dropped = event.getItemDrop().getItemStack();
        if (isVirtualLens(dropped)) {
            event.getItemDrop().remove();
            scheduleSync(event.getPlayer());
        } else if (isInjectedOverlay(dropped)) {
            event.getItemDrop().setItemStack(stripOverlayCopy(dropped));
        }
    }

    public void stripAllOnline() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            stripPlayerOptics(player);
        }
    }
}
