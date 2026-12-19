package cv.yuhatine.skins.paper.gui;

import cv.yuhatine.skins.api.SkinLibraryEntry;
import cv.yuhatine.skins.api.SkinLibraryPage;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.api.SkinSourceType;
import cv.yuhatine.skins.api.SkinTexture;
import cv.yuhatine.skins.common.config.YamlConfig;
import cv.yuhatine.skins.common.skin.SkinService;
import cv.yuhatine.skins.common.text.TextRenderer;
import cv.yuhatine.skins.paper.config.ConfigManager;
import cv.yuhatine.skins.paper.i18n.Failures;
import cv.yuhatine.skins.paper.i18n.Messages;
import cv.yuhatine.skins.paper.input.InputService;
import cv.yuhatine.skins.paper.scheduler.PaperScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Chest GUI for YuhaSkins: the main menu, the saved-skin library (with pagination)
 * and confirmation menus. Layout comes from {@code gui.yml}; all rendering happens
 * on the player's entity thread.
 */
public final class Menus {

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final Plugin plugin;
    private final ConfigManager config;
    private final Messages messages;
    private final SkinService service;
    private final PaperScheduler scheduler;
    private final InputService input;

    public Menus(Plugin plugin, ConfigManager config, Messages messages, SkinService service,
                 PaperScheduler scheduler, InputService input) {
        this.plugin = plugin;
        this.config = config;
        this.messages = messages;
        this.service = service;
        this.scheduler = scheduler;
        this.input = input;
    }

    // ----------------------------------------------------------------- main

    public void openMain(Player player) {
        YamlConfig gui = config.gui();
        int size = Math.max(9, Math.min(gui.getInt("menus.main.size", 27), 54));
        MenuHolder holder = new MenuHolder(MenuHolder.Type.MAIN, player.getUniqueId(), 0, null, null, null);
        Inventory inventory = Bukkit.createInventory(holder, size,
                messages.config(gui.getString("menus.main.title", "<gray>YuhaSkins</gray>")));

        fill(inventory, gui, "menus.main.filler");

        Map<Integer, String> actions = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : gui.getMap("menus.main.items").entrySet()) {
            String path = "menus.main.items." + entry.getKey();
            int slot = gui.getInt(path + ".slot", -1);
            if (slot < 0 || slot >= size) {
                plugin.getLogger().warning("gui.yml: invalid slot " + slot + " for menu item " + entry.getKey());
                continue;
            }
            ItemStack item = ItemFactory.build(gui, path, player);
            ItemFactory.markMenuSlot(item, slot);
            inventory.setItem(slot, item);
            String action = gui.getString(path + ".action", entry.getKey());
            actions.put(slot, action);
        }
        holder.slotActionsPut(actions);
        holder.setInventory(inventory);
        player.openInventory(inventory);
    }

    // --------------------------------------------------------------- library

    public void openLibrary(Player player, int requestedPage) {
        int pageSize = config.libraryPageSize();
        service.libraryPage(player.getUniqueId(), requestedPage, pageSize)
                .whenComplete((page, error) -> scheduler.entity(player, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    if (error != null) {
                        Failures.send(messages, player, error);
                        return;
                    }
                    renderLibrary(player, page);
                }));
    }

    private void renderLibrary(Player player, SkinLibraryPage page) {
        YamlConfig gui = config.gui();
        int size = Math.max(9, Math.min(gui.getInt("menus.library.size", 54), 54));
        MenuHolder holder = new MenuHolder(MenuHolder.Type.LIBRARY, player.getUniqueId(), page.page(),
                page.entries(), null, null);
        Inventory inventory = Bukkit.createInventory(holder, size,
                messages.config(gui.getString("menus.library.title", "<gray>Saved Skins</gray>")));

        int entrySlots = Math.max(1, Math.min(gui.getInt("menus.library.entry-slots", 28), size - 9));
        List<SkinLibraryEntry> entries = page.entries();
        if (entries.isEmpty()) {
            ItemStack empty = ItemFactory.build(gui, "menus.library.items.empty", player);
            inventory.setItem(0, empty);
        }
        for (int i = 0; i < entries.size() && i < entrySlots; i++) {
            SkinLibraryEntry entry = entries.get(i);
            ItemStack item = libraryEntryItem(gui, entry, player);
            ItemFactory.markMenuSlot(item, i);
            inventory.setItem(i, item);
        }

        Map<Integer, String> actions = new LinkedHashMap<>();
        for (String nav : List.of("prev", "next", "info", "close")) {
            String path = "menus.library.items." + nav;
            int slot = gui.getInt(path + ".slot", -1);
            if (slot < 0 || slot >= size) {
                continue;
            }
            ItemStack navItem = ItemFactory.build(gui, path, player);
            if ("info".equals(nav)) {
                List<net.kyori.adventure.text.Component> lore = new ArrayList<>();
                lore.add(TextRenderer.render("&7Page " + (page.page() + 1) + "/" + page.totalPages()));
                lore.add(TextRenderer.render("&7" + page.totalEntries() + " saved skins"));
                navItem.editMeta(meta -> meta.lore(lore));
            }
            ItemFactory.markMenuSlot(navItem, slot);
            inventory.setItem(slot, navItem);
            actions.put(slot, nav);
        }

        holder.slotActionsPut(actions);
        holder.setInventory(inventory);
        player.openInventory(inventory);
    }

    private ItemStack libraryEntryItem(YamlConfig gui, SkinLibraryEntry entry, Player viewer) {
        SkinTexture texture = entry.texture();
        net.kyori.adventure.text.Component name = TextRenderer.render(gui.getString("menus.library.item.name", "<yellow>{name}</yellow>")
                .replace("{name}", TextRenderer.escapeLiteral(entry.name())));

        List<String> loreTemplate = gui.getStringList("menus.library.item.lore");
        List<net.kyori.adventure.text.Component> lore = new ArrayList<>();
        for (String line : loreTemplate) {
            lore.add(TextRenderer.render(line
                    .replace("{name}", TextRenderer.escapeLiteral(entry.name()))
                    .replace("{source}", TextRenderer.escapeLiteral(entry.source().name()))
                    .replace("{owner}", TextRenderer.escapeLiteral(entry.sourceValue() == null ? "-" : entry.sourceValue()))
                    .replace("{date}", DATE_FORMAT.format(entry.createdAt()))));
        }

        ItemStack item = ItemFactory.headWithTexture(null, texture.value(), texture.signature());
        item.editMeta(meta -> {
            meta.displayName(name);
            meta.lore(lore);
        });
        return item;
    }

    // --------------------------------------------------------------- confirm

    public void openConfirm(Player player, String actionKey, String titleRaw) {
        YamlConfig gui = config.gui();
        int size = Math.max(9, Math.min(gui.getInt("menus.confirm.size", 27), 54));
        MenuHolder holder = new MenuHolder(MenuHolder.Type.CONFIRM, player.getUniqueId(), 0, null, null, actionKey);
        Inventory inventory = Bukkit.createInventory(holder, size,
                messages.config(titleRaw != null ? titleRaw
                        : gui.getString("menus.confirm.title", "<red>Are you sure?</red>")));
        fill(inventory, gui, "menus.confirm.filler");

        Map<Integer, String> actions = new LinkedHashMap<>();
        for (String button : List.of("confirm", "cancel")) {
            String path = "menus.confirm.items." + button;
            int slot = gui.getInt(path + ".slot", -1);
            if (slot < 0 || slot >= size) {
                continue;
            }
            ItemStack item = ItemFactory.build(gui, path, player);
            ItemFactory.markMenuSlot(item, slot);
            inventory.setItem(slot, item);
            actions.put(slot, button);
        }
        holder.slotActionsPut(actions);
        holder.setInventory(inventory);
        player.openInventory(inventory);
    }

    // --------------------------------------------------------------- clicks

    /** Handles a click inside a YuhaSkins menu (the event itself is already cancelled). */
    public void handleClick(Player player, MenuHolder holder, int slot, boolean shiftClick, boolean rightClick) {
        if (!holder.owner().equals(player.getUniqueId())) {
            player.closeInventory();
            return;
        }
        switch (holder.type()) {
            case MAIN -> handleMain(player, holder.slotActions().get(slot));
            case LIBRARY -> handleLibrary(player, holder, slot, shiftClick, rightClick);
            case CONFIRM -> handleConfirm(player, holder, holder.slotActions().get(slot));
            case ANVIL -> { /* handled by the input listener */ }
        }
    }

    private void handleMain(Player player, String action) {
        if (action == null) {
            return;
        }
        switch (action) {
            case "url" -> {
                if (!player.hasPermission("yuhaskins.skin.url")) {
                    messages.send(player, "no-permission");
                    return;
                }
                input.requestUrl(player, text -> input.submit(player, InputService.InputType.URL, text));
            }
            case "username" -> {
                if (!player.hasPermission("yuhaskins.skin.username")) {
                    messages.send(player, "no-permission");
                    return;
                }
                input.requestUsername(player, text -> input.submit(player, InputService.InputType.USERNAME, text));
            }
            case "library" -> {
                if (!player.hasPermission("yuhaskins.library")) {
                    messages.send(player, "no-permission");
                    return;
                }
                openLibrary(player, 0);
            }
            case "info" -> showInfo(player);
            default -> { }
        }
    }

    private void handleLibrary(Player player, MenuHolder holder, int slot, boolean shiftClick, boolean rightClick) {
        String action = holder.slotActions().get(slot);
        if (action != null) {
            switch (action) {
                case "prev" -> openLibrary(player, Math.max(0, holder.page() - 1));
                case "next" -> openLibrary(player, holder.page() + 1);
                case "close" -> player.closeInventory();
                default -> { }
            }
            return;
        }
        if (slot < 0 || slot >= holder.entries().size()) {
            return;
        }
        SkinLibraryEntry entry = holder.entries().get(slot);
        if (shiftClick && rightClick) {
            if (!player.hasPermission("yuhaskins.library.delete")) {
                messages.send(player, "no-permission");
                return;
            }
            openConfirm(player, "delete:" + entry.name(),
                    messages.raw("confirm.delete-title", Messages.args("name", entry.name())));
            return;
        }
        if (!player.hasPermission("yuhaskins.library")) {
            messages.send(player, "no-permission");
            return;
        }
        applyLibraryEntry(player, entry);
    }

    private void applyLibraryEntry(Player player, SkinLibraryEntry entry) {
        service.applyLibraryEntry(player.getUniqueId(), entry.name())
                .whenComplete((result, error) -> scheduler.entity(player, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    if (error != null) {
                        Failures.send(messages, player, error);
                        return;
                    }
                    messages.send(player, "skin-applied", Messages.args("source", entry.name()));
                    player.closeInventory();
                }));
    }

    private void handleConfirm(Player player, MenuHolder holder, String button) {
        if (button == null) {
            return;
        }
        if ("cancel".equals(button)) {
            player.closeInventory();
            return;
        }
        String action = holder.confirmAction();
        if (action == null) {
            player.closeInventory();
            return;
        }
        if ("reset".equals(action)) {
            service.clear(player.getUniqueId())
                    .whenComplete((result, error) -> scheduler.entity(player, () -> {
                        if (!player.isOnline()) {
                            return;
                        }
                        if (error != null) {
                            Failures.send(messages, player, error);
                            return;
                        }
                        messages.send(player, "skin-cleared");
                        player.closeInventory();
                    }));
            return;
        }
        if (action.startsWith("delete:")) {
            String name = action.substring("delete:".length());
            service.deleteFromLibrary(player.getUniqueId(), name)
                    .whenComplete((result, error) -> scheduler.entity(player, () -> {
                        if (!player.isOnline()) {
                            return;
                        }
                        if (error != null) {
                            Failures.send(messages, player, error);
                            return;
                        }
                        messages.send(player, "library-deleted", Messages.args("name", name));
                        openLibrary(player, holder.page());
                    }));
        }
    }

    private void showInfo(Player player) {
        service.selectedSkin(player.getUniqueId())
                .whenComplete((selection, error) -> scheduler.entity(player, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    if (error != null) {
                        Failures.send(messages, player, error);
                        return;
                    }
                    if (selection.isEmpty()) {
                        messages.send(player, "info.none");
                        return;
                    }
                    SkinSelection skin = selection.get();
                    messages.send(player, "info.current", Messages.args(
                            "source", sourceLabel(skin.source()),
                            "value", skin.sourceValue() == null ? "-" : skin.sourceValue(),
                            "model", skin.texture().model().name(),
                            "revision", String.valueOf(skin.revision())));
                }));
    }

    public static String sourceLabel(SkinSourceType source) {
        return switch (source) {
            case MOJANG -> "Mojang username";
            case MINESKIN_URL -> "MineSkin URL";
            case LIBRARY -> "Saved library";
            case BEDROCK -> "Bedrock";
            case ADMIN -> "Administrator";
        };
    }

    private void fill(Inventory inventory, YamlConfig gui, String path) {
        if (!gui.getBoolean(path + ".enabled", true)) {
            return;
        }
        ItemStack filler = ItemFactory.build(gui, path, null);
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (inventory.getItem(slot) == null) {
                inventory.setItem(slot, filler.clone());
            }
        }
    }

    /** Drops any pending input callbacks for a player who left the server. */
    public void forgetPlayer(UUID player) {
        input.forgetPlayer(player);
    }
}
