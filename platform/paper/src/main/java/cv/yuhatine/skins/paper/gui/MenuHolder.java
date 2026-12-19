package cv.yuhatine.skins.paper.gui;

import cv.yuhatine.skins.api.SkinLibraryEntry;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Authoritative state of an open YuhaSkins menu. Every click is validated against
 * the holder instance, never against the item the client claims to have clicked.
 */
public final class MenuHolder implements InventoryHolder {

    public enum Type { MAIN, LIBRARY, CONFIRM, ANVIL }

    private final Type type;
    private final UUID owner;
    private final int page;
    private final List<SkinLibraryEntry> entries;
    private Map<Integer, String> slotActions = Map.of();
    private final String confirmAction;
    private Inventory inventory;

    public MenuHolder(Type type, UUID owner, int page, List<SkinLibraryEntry> entries,
                      Map<Integer, String> slotActions, String confirmAction) {
        this.type = type;
        this.owner = owner;
        this.page = page;
        this.entries = entries == null ? List.of() : List.copyOf(entries);
        if (slotActions != null) {
            this.slotActions = new java.util.LinkedHashMap<>(slotActions);
        }
        this.confirmAction = confirmAction;
    }

    public Type type() {
        return type;
    }

    public UUID owner() {
        return owner;
    }

    public int page() {
        return page;
    }

    public List<SkinLibraryEntry> entries() {
        return entries;
    }

    public Map<Integer, String> slotActions() {
        return java.util.Collections.unmodifiableMap(slotActions);
    }

    /** Fills the slot->action map after construction (used while rendering). */
    public void slotActionsPut(Map<Integer, String> actions) {
        this.slotActions = new java.util.LinkedHashMap<>(actions);
    }

    public String confirmAction() {
        return confirmAction;
    }

    public void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
