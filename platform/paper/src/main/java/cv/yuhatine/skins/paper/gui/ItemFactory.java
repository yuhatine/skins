package cv.yuhatine.skins.paper.gui;

import cv.yuhatine.skins.common.config.YamlConfig;
import cv.yuhatine.skins.common.text.TextRenderer;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Builds inventory items from the declarative {@code gui.yml} layout.
 *
 * <p>Every value is validated with a fallback to a safe default so a broken config
 * can never break the GUI (unknown material -> {@code PAPER}, missing texture -> plain
 * head, etc.).</p>
 */
public final class ItemFactory {

    public static final NamespacedKey MENU_SLOT_KEY = new NamespacedKey("yuhaskins", "menu_slot");
    public static final NamespacedKey ENTRY_KEY = new NamespacedKey("yuhaskins", "entry_id");

    private ItemFactory() {
    }

    /** Builds an item for {@code gui.yml} path {@code path} (e.g. {@code menus.main.items.url}). */
    public static ItemStack build(YamlConfig gui, String path, Player viewer) {
        String materialName = gui.getString(path + ".material", "PAPER");
        Material material = Material.matchMaterial(materialName);
        if (material == null || material.isAir()) {
            material = Material.PAPER;
        }
        int amount = Math.max(1, Math.min(gui.getInt(path + ".amount", 1), 64));
        ItemStack item = new ItemStack(material, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }

        String name = gui.getString(path + ".name", null);
        if (name != null && !name.isBlank()) {
            meta.displayName(TextRenderer.render(name));
        }
        List<String> loreLines = gui.getStringList(path + ".lore");
        if (!loreLines.isEmpty()) {
            List<net.kyori.adventure.text.Component> lore = new ArrayList<>(loreLines.size());
            for (String line : loreLines) {
                lore.add(TextRenderer.render(line));
            }
            meta.lore(lore);
        }
        int modelData = gui.getInt(path + ".custom-model-data", 0);
        if (modelData > 0) {
            meta.setCustomModelData(modelData);
        }

        String texturePlayer = gui.getString(path + ".texture.player", null);
        String textureValue = gui.getString(path + ".texture.value", null);
        String textureSignature = gui.getString(path + ".texture.signature", null);
        if ((textureValue != null && !textureValue.isBlank())
                || (texturePlayer != null && !texturePlayer.isBlank())) {
            applyHeadTexture(meta, texturePlayer, textureValue, textureSignature, viewer);
        }

        item.setItemMeta(meta);
        return item;
    }

    /** Builds a player head that carries a stored signed texture (offline-safe). */
    public static ItemStack headWithTexture(String name, String value, String signature) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof SkullMeta skullMeta) {
            PlayerProfile profile = Bukkit.createProfile(UUID.randomUUID(), "yuhaskins");
            profile.setProperty(new ProfileProperty("textures", value, signature));
            skullMeta.setPlayerProfile(profile);
            if (name != null && !name.isBlank()) {
                skullMeta.displayName(TextRenderer.render(name));
            }
            item.setItemMeta(skullMeta);
        }
        return item;
    }

    private static void applyHeadTexture(ItemMeta meta, String texturePlayer, String value, String signature,
                                         Player viewer) {
        if (!(meta instanceof SkullMeta skullMeta)) {
            return;
        }
        if (value != null && !value.isBlank()) {
            PlayerProfile profile = Bukkit.createProfile(UUID.randomUUID(), "yuhaskins");
            profile.setProperty(new ProfileProperty("textures", value, signature));
            skullMeta.setPlayerProfile(profile);
            return;
        }
        if (texturePlayer == null) {
            return;
        }
        if ("own-player".equalsIgnoreCase(texturePlayer) && viewer != null) {
            skullMeta.setOwningPlayer(viewer);
            return;
        }
        // A named player: use the cached profile only (no Mojang lookup from here).
        @SuppressWarnings("deprecation")
        java.util.UUID id = Bukkit.getPlayerUniqueId(texturePlayer);
        if (id != null) {
            skullMeta.setOwningPlayer(Bukkit.getOfflinePlayer(id));
            return;
        }
        @SuppressWarnings("deprecation")
        org.bukkit.OfflinePlayer offline = Bukkit.getOfflinePlayer(texturePlayer);
        skullMeta.setOwningPlayer(offline);
    }

    /** Writes the raw {@code gui.yml} slot number into the item for click routing. */
    public static void markMenuSlot(ItemStack item, int slot) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        meta.getPersistentDataContainer().set(MENU_SLOT_KEY, PersistentDataType.INTEGER, slot);
        item.setItemMeta(meta);
    }

    public static Integer menuSlot(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(MENU_SLOT_KEY, PersistentDataType.INTEGER);
    }
}
