package cv.yuhatine.skins.paper.command;

import cv.yuhatine.skins.api.SkinApiException;
import cv.yuhatine.skins.api.SkinApplyResult;
import cv.yuhatine.skins.api.SkinLibraryEntry;
import cv.yuhatine.skins.api.SkinSelection;
import cv.yuhatine.skins.common.skin.SkinService;
import cv.yuhatine.skins.paper.YuhaSkinsPlugin;
import cv.yuhatine.skins.paper.gui.Menus;
import cv.yuhatine.skins.paper.i18n.Failures;
import cv.yuhatine.skins.paper.i18n.Messages;
import cv.yuhatine.skins.paper.scheduler.PaperScheduler;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /skin} command tree (also reachable as {@code /yuhaskin} and
 * {@code /yuhaskin:skin}). All permission checks and ownership checks happen here;
 * all heavy work is delegated to the async {@link SkinService}.
 */
public final class SkinCommand implements TabExecutor {

    private static final List<String> ROOT_SUBCOMMANDS = List.of(
            "help", "set", "url", "clear", "reset", "update", "search", "library", "save", "delete", "info", "admin");
    private static final List<String> ADMIN_SUBCOMMANDS = List.of("reload", "cache", "database", "set", "reset", "library");

    private final YuhaSkinsPlugin plugin;
    private final Messages messages;
    private final SkinService service;
    private final Menus menus;
    private final PaperScheduler scheduler;

    public SkinCommand(YuhaSkinsPlugin plugin, Messages messages, SkinService service, Menus menus,
                       PaperScheduler scheduler) {
        this.plugin = plugin;
        this.messages = messages;
        this.service = service;
        this.menus = menus;
        this.scheduler = scheduler;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player player) {
                if (!player.hasPermission("yuhaskins.gui") && !player.hasPermission("yuhaskins.use")) {
                    messages.send(sender, "no-permission");
                    return true;
                }
                menus.openMain(player);
            } else {
                sendHelp(sender);
            }
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> sendHelp(sender);
            case "set" -> handleSet(sender, args);
            case "url" -> handleUrl(sender, args);
            case "clear", "reset" -> handleClear(sender);
            case "update" -> handleUpdate(sender);
            case "search" -> handleSearch(sender, args);
            case "library" -> handleLibrary(sender);
            case "save" -> handleSave(sender, args);
            case "delete" -> handleDelete(sender, args);
            case "info" -> handleInfo(sender);
            case "admin" -> handleAdmin(sender, args);
            default -> {
                messages.send(sender, "command.unknown", Messages.args("input", args[0]));
                sendHelp(sender);
            }
        }
        return true;
    }

    // ----------------------------------------------------------- user commands

    private void handleSet(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "command.player-only");
            return;
        }
        if (!player.hasPermission("yuhaskins.skin.username")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length < 2) {
            messages.send(sender, "command.usage", Messages.args("usage", "/skin set <username>"));
            return;
        }
        CompletableFuture<SkinApplyResult> future = service.applyUsername(player.getUniqueId(), args[1]);
        reportApplied(player, future, args[1]);
    }

    private void handleUrl(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "command.player-only");
            return;
        }
        if (!player.hasPermission("yuhaskins.skin.url")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length < 2) {
            messages.send(sender, "command.usage", Messages.args("usage", "/skin url <url>"));
            return;
        }
        CompletableFuture<SkinApplyResult> future = service.applyUrl(player.getUniqueId(), args[1]);
        reportApplied(player, future, args[1]);
    }

    private void handleClear(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "command.player-only");
            return;
        }
        if (!player.hasPermission("yuhaskins.skin.clear")) {
            messages.send(sender, "no-permission");
            return;
        }
        service.clear(player.getUniqueId()).whenComplete((result, error) ->
                scheduler.entity(player, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    if (error != null) {
                        Failures.send(messages, player, error);
                    } else {
                        messages.send(player, "skin-cleared");
                    }
                }));
    }

    private void handleUpdate(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "command.player-only");
            return;
        }
        if (!player.hasPermission("yuhaskins.skin.update")) {
            messages.send(sender, "no-permission");
            return;
        }
        service.selectedSkin(player.getUniqueId()).thenCompose(selection -> {
            if (selection.isEmpty()) {
                return CompletableFuture.failedFuture(new SkinApiException(
                        SkinApiException.Reason.NO_SELECTION, "No skin selected"));
            }
            SkinSelection current = selection.get();
            // Force a fresh resolution by invalidating cached textures for this source.
            service.caches().clearAll();
            return switch (current.source()) {
                case MOJANG -> service.applyUsername(player.getUniqueId(), current.sourceValue());
                case MINESKIN_URL -> service.applyUrl(player.getUniqueId(), current.sourceValue());
                case LIBRARY -> service.applyLibraryEntry(player.getUniqueId(), current.sourceValue());
                default -> CompletableFuture.completedFuture(SkinApplyResult.UNCHANGED);
            };
        }).whenComplete((result, error) -> scheduler.entity(player, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (error != null) {
                Failures.send(messages, player, error);
            } else {
                messages.send(player, "skin-updated");
            }
        }));
    }

    private void handleSearch(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "command.player-only");
            return;
        }
        if (!player.hasPermission("yuhaskins.library")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length < 2) {
            messages.send(sender, "command.usage", Messages.args("usage", "/skin search <name>"));
            return;
        }
        plugin.repository().searchLibrary(player.getUniqueId(), args[1], 20)
                .whenComplete((entries, error) -> scheduler.entity(player, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    if (error != null) {
                        Failures.send(messages, player, error);
                        return;
                    }
                    if (entries.isEmpty()) {
                        messages.send(player, "library.search-empty", Messages.args("query", args[1]));
                        return;
                    }
                    messages.send(player, "library.search-header", Messages.args(
                            "query", args[1], "count", String.valueOf(entries.size())));
                    for (SkinLibraryEntry entry : entries) {
                        player.sendMessage(Component.text(" • ").append(Component.text(entry.name())));
                    }
                }));
    }

    private void handleLibrary(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "command.player-only");
            return;
        }
        if (!player.hasPermission("yuhaskins.library")) {
            messages.send(sender, "no-permission");
            return;
        }
        menus.openLibrary(player, 0);
    }

    private void handleSave(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "command.player-only");
            return;
        }
        if (!player.hasPermission("yuhaskins.library.save")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length < 2) {
            messages.send(sender, "command.usage", Messages.args("usage", "/skin save <name>"));
            return;
        }
        String name = args[1];
        service.libraryPage(player.getUniqueId(), 0, 1).thenCompose(page -> {
            if (page.totalEntries() >= plugin.configManager().libraryMaxEntries()
                    && !player.hasPermission("yuhaskins.admin.bypass.library-limit")) {
                return CompletableFuture.failedFuture(new SkinApiException(
                        SkinApiException.Reason.LIBRARY_FULL, "Library full"));
            }
            return service.saveToLibrary(player.getUniqueId(), name);
        }).whenComplete((entry, error) -> scheduler.entity(player, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (error != null) {
                Failures.send(messages, player, error);
            } else {
                messages.send(player, "library-saved", Messages.args("name", entry.name()));
            }
        }));
    }

    private void handleDelete(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "command.player-only");
            return;
        }
        if (!player.hasPermission("yuhaskins.library.delete")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length < 2) {
            messages.send(sender, "command.usage", Messages.args("usage", "/skin delete <name>"));
            return;
        }
        service.deleteFromLibrary(player.getUniqueId(), args[1])
                .whenComplete((ignored, error) -> scheduler.entity(player, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    if (error != null) {
                        Failures.send(messages, player, error);
                    } else {
                        messages.send(player, "library-deleted", Messages.args("name", args[1]));
                    }
                }));
    }

    private void handleInfo(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "command.player-only");
            return;
        }
        if (!player.hasPermission("yuhaskins.use")) {
            messages.send(sender, "no-permission");
            return;
        }
        service.selectedSkin(player.getUniqueId()).whenComplete((selection, error) ->
                scheduler.entity(player, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    if (error != null) {
                        Failures.send(messages, player, error);
                        return;
                    }
                    if (selection.isEmpty()) {
                        messages.send(player, "info.none");
                    } else {
                        SkinSelection skin = selection.get();
                        messages.send(player, "info.current", Messages.args(
                                "source", Menus.sourceLabel(skin.source()),
                                "value", skin.sourceValue() == null ? "-" : skin.sourceValue(),
                                "model", skin.texture().model().name(),
                                "revision", String.valueOf(skin.revision())));
                    }
                }));
    }

    // ---------------------------------------------------------- admin commands

    private void handleAdmin(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yuhaskins.admin")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length < 2) {
            messages.send(sender, "command.usage",
                    Messages.args("usage", "/skin admin <reload|cache|database|set|reset|library>"));
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        switch (action) {
            case "reload" -> {
                if (!sender.hasPermission("yuhaskins.admin.reload")) {
                    messages.send(sender, "no-permission");
                    return;
                }
                plugin.reloadPlugin();
                messages.send(sender, "admin.reloaded");
            }
            case "cache" -> {
                if (!sender.hasPermission("yuhaskins.admin.cache")) {
                    messages.send(sender, "no-permission");
                    return;
                }
                if (args.length >= 3 && "clear".equalsIgnoreCase(args[2])) {
                    service.caches().clearAll();
                    messages.send(sender, "admin.cache-cleared");
                } else {
                    messages.send(sender, "command.usage", Messages.args("usage", "/skin admin cache clear"));
                }
            }
            case "database" -> {
                if (!sender.hasPermission("yuhaskins.admin.database")) {
                    messages.send(sender, "no-permission");
                    return;
                }
                if (args.length >= 3 && "status".equalsIgnoreCase(args[2])) {
                    plugin.repository().status().thenAccept(status -> scheduler.global(() ->
                            messages.send(sender, "admin.database-status", Messages.args(
                                    "backend", status.backend(),
                                    "available", String.valueOf(status.available()),
                                    "schema", String.valueOf(status.schemaVersion()),
                                    "active", String.valueOf(status.poolActive()),
                                    "idle", String.valueOf(status.poolIdle()),
                                    "latency", String.valueOf(status.latencyMs())))));
                } else {
                    messages.send(sender, "command.usage", Messages.args("usage", "/skin admin database status"));
                }
            }
            case "set" -> handleAdminSet(sender, args);
            case "reset" -> handleAdminReset(sender, args);
            case "library" -> handleAdminLibrary(sender, args);
            default -> messages.send(sender, "command.unknown", Messages.args("input", args[1]));
        }
    }

    private void handleAdminSet(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yuhaskins.admin.others")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length < 4) {
            messages.send(sender, "command.usage",
                    Messages.args("usage", "/skin admin set <target> <username> | /skin admin set <target> url <url>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            messages.send(sender, "command.target-offline", Messages.args("player", args[2]));
            return;
        }
        CompletableFuture<SkinApplyResult> future;
        if ("url".equalsIgnoreCase(args[3])) {
            if (args.length < 5) {
                messages.send(sender, "command.usage", Messages.args("usage", "/skin admin set <target> url <url>"));
                return;
            }
            future = service.applyUrl(target.getUniqueId(), args[4]);
        } else {
            future = service.applyUsername(target.getUniqueId(), args[3]);
        }
        future.whenComplete((result, error) -> scheduler.global(() -> {
            if (error != null) {
                Failures.send(messages, sender, error);
            } else {
                messages.send(sender, "admin.set-done", Messages.args("player", target.getName()));
            }
        }));
    }

    private void handleAdminReset(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yuhaskins.admin.others")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length < 3) {
            messages.send(sender, "command.usage", Messages.args("usage", "/skin admin reset <target>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            messages.send(sender, "command.target-offline", Messages.args("player", args[2]));
            return;
        }
        service.clear(target.getUniqueId()).whenComplete((ignored, error) -> scheduler.global(() -> {
            if (error != null) {
                Failures.send(messages, sender, error);
            } else {
                messages.send(sender, "admin.reset-done", Messages.args("player", target.getName()));
            }
        }));
    }

    private void handleAdminLibrary(CommandSender sender, String[] args) {
        if (!sender.hasPermission("yuhaskins.admin.others")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length < 4) {
            messages.send(sender, "command.usage",
                    Messages.args("usage", "/skin admin library view <player> | delete <player> <name>"));
            return;
        }
        if ("view".equalsIgnoreCase(args[2])) {
            org.bukkit.OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(args[3]);
            UUID targetId = offline != null ? offline.getUniqueId() : null;
            if (targetId == null) {
                messages.send(sender, "command.target-unknown", Messages.args("player", args[3]));
                return;
            }
            service.libraryPage(targetId, 0, 45).whenComplete((page, error) -> scheduler.global(() -> {
                if (error != null) {
                    Failures.send(messages, sender, error);
                    return;
                }
                messages.send(sender, "admin.library-header", Messages.args(
                        "player", args[3], "count", String.valueOf(page.totalEntries())));
                for (SkinLibraryEntry entry : page.entries()) {
                    sender.sendMessage(Component.text(" • " + entry.name()));
                }
            }));
        } else if ("delete".equalsIgnoreCase(args[2])) {
            if (args.length < 5) {
                messages.send(sender, "command.usage",
                        Messages.args("usage", "/skin admin library delete <player> <name>"));
                return;
            }
            org.bukkit.OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(args[3]);
            UUID targetId = offline != null ? offline.getUniqueId() : null;
            if (targetId == null) {
                messages.send(sender, "command.target-unknown", Messages.args("player", args[3]));
                return;
            }
            service.deleteFromLibrary(targetId, args[4]).whenComplete((ignored, error) -> scheduler.global(() -> {
                if (error != null) {
                    Failures.send(messages, sender, error);
                } else {
                    messages.send(sender, "admin.library-deleted",
                            Messages.args("player", args[3], "name", args[4]));
                }
            }));
        } else {
            messages.send(sender, "command.unknown", Messages.args("input", args[2]));
        }
    }

    private void reportApplied(Player player, CompletableFuture<SkinApplyResult> future, String source) {
        future.whenComplete((result, error) -> scheduler.entity(player, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (error != null) {
                Failures.send(messages, player, error);
                return;
            }
            if (result == SkinApplyResult.APPLIED) {
                messages.send(player, "skin-applied", Messages.args("source", source));
            } else {
                messages.send(player, "skin-unchanged");
            }
        }));
    }

    private void sendHelp(CommandSender sender) {
        messages.send(sender, "command.help-header");
        boolean admin = sender.hasPermission("yuhaskins.admin");
        String[] lines = {
                "/skin — open the skin menu",
                "/skin set <username> — apply a premium username's skin",
                "/skin url <url> — apply a skin generated from an image URL",
                "/skin clear|reset — clear your selected skin",
                "/skin update — re-fetch and re-apply your current skin",
                "/skin library — open your saved skin library",
                "/skin save <name> — save your current skin",
                "/skin delete <name> — delete a saved skin",
                "/skin search <name> — search your saved skins",
                "/skin info — show your current skin",
                admin ? "/skin admin reload|cache clear|database status|set|reset|library" : null
        };
        for (String line : lines) {
            if (line != null) {
                sender.sendMessage(Component.text(line));
            }
        }
    }

    // ------------------------------------------------------------ tab complete

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length <= 1) {
            return filter(ROOT_SUBCOMMANDS, args.length == 0 ? "" : args[0], sender);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ("admin".equals(sub)) {
            if (args.length == 2) {
                return filter(ADMIN_SUBCOMMANDS, args[1], sender);
            }
            if (args.length == 3) {
                return switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "cache" -> filter(List.of("clear"), args[2], sender);
                    case "database" -> filter(List.of("status"), args[2], sender);
                    case "set", "reset" -> onlinePlayerNames(args[2]);
                    case "library" -> filter(List.of("view", "delete"), args[2], sender);
                    default -> List.of();
                };
            }
            if (args.length == 4 && "set".equalsIgnoreCase(args[1])) {
                return filter(List.of("url"), args[3], sender);
            }
            return List.of();
        }
        return List.of();
    }

    private List<String> filter(List<String> options, String prefix, CommandSender sender) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String option : options) {
            if (option.startsWith(lower)) {
                result.add(option);
            }
        }
        return result;
    }

    private List<String> onlinePlayerNames(String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> names = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getName().toLowerCase(Locale.ROOT).startsWith(lower)) {
                names.add(player.getName());
            }
        }
        return names;
    }
}
