package cv.yuhatine.skins.paper.input;

import cv.yuhatine.skins.paper.gui.MenuHolder;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Anvil-GUI text input used on Paper versions without the Dialog API
 * (1.21.0–1.21.6) or when the Dialog API is disabled in the configuration.
 *
 * <p>Safety: every click/drag in the anvil inventory is cancelled (items can never
 * be taken out or duplicated), the placeholder item is our own paper item that is
 * discarded on close, and the typed text is read from the anvil's rename text on a
 * result-slot click. Closing the inventory cancels the input.</p>
 */
final class AnvilInputProvider implements Listener {

    private final InputService inputService;

    AnvilInputProvider(InputService inputService) {
        this.inputService = inputService;
    }

    void open(Player player, Component title) {
        MenuHolder holder = new MenuHolder(MenuHolder.Type.ANVIL, player.getUniqueId(), 0, null, null, null);
        AnvilInventory inventory = (AnvilInventory) Bukkit.createInventory(holder, org.bukkit.event.inventory.InventoryType.ANVIL, title);
        ItemStack placeholder = new ItemStack(Material.PAPER);
        ItemMeta meta = placeholder.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(" "));
            placeholder.setItemMeta(meta);
        }
        inventory.setItem(0, placeholder);
        holder.setInventory(inventory);
        player.openInventory(inventory);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuHolder holder)
                || holder.type() != MenuHolder.Type.ANVIL) {
            return;
        }
        String text = event.getInventory().getRenameText();
        ItemStack result = new ItemStack(Material.PAPER);
        ItemMeta meta = result.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(text == null || text.isBlank() ? " " : text));
            result.setItemMeta(meta);
        }
        event.setResult(result);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof MenuHolder holder)
                || holder.type() != MenuHolder.Type.ANVIL) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getRawSlot() != 2) {
            return; // only the result slot submits; all other clicks are swallowed
        }
        Inventory top = event.getView().getTopInventory();
        String text = top instanceof AnvilInventory anvil ? anvil.getRenameText() : null;
        Consumer<String> callback = inputService.takeAnvilCallback(player.getUniqueId());
        // Defer closing by one tick so the client finishes the click animation cleanly.
        Bukkit.getScheduler().runTask(inputService.plugin(), () -> {
            if (player.isOnline()) {
                player.closeInventory();
                if (callback != null) {
                    callback.accept(text == null ? "" : text);
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof MenuHolder holder
                && holder.type() == MenuHolder.Type.ANVIL) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof MenuHolder holder
                && holder.type() == MenuHolder.Type.ANVIL) {
            UUID playerId = holder.owner();
            inputService.discardAnvilCallback(playerId);
        }
    }
}
