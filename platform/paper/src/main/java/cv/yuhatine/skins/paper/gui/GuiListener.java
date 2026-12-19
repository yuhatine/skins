package cv.yuhatine.skins.paper.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

/**
 * Routes inventory interactions of YuhaSkins menus. Every click in a YuhaSkins
 * inventory is cancelled first (items can never be taken, moved or duplicated) and
 * then dispatched to the menu that owns the inventory holder.
 */
public final class GuiListener implements Listener {

    private final Menus menus;

    public GuiListener(Menus menus) {
        this.menus = menus;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof MenuHolder holder)) {
            return;
        }
        if (holder.type() == MenuHolder.Type.ANVIL) {
            return; // AnvilInputProvider owns that inventory
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getClickedInventory() != event.getView().getTopInventory()) {
            return; // clicks outside the menu do nothing
        }
        menus.handleClick(player, holder, event.getRawSlot(), event.isShiftClick(), event.isRightClick());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof MenuHolder holder
                && holder.type() != MenuHolder.Type.ANVIL) {
            event.setCancelled(true);
        }
    }
}
