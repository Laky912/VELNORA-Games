package studio.velnora.nameguis;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.group.Group;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.scheduler.BukkitTask;

public final class NameGuisPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Pattern VALID_NICK = Pattern.compile("^[A-Za-z0-9_]{3,16}$");

    private final Map<UUID, Disguise> disguises = new ConcurrentHashMap<>();
    private final Map<UUID, String> selectedRankGroups = new ConcurrentHashMap<>();
    private final Map<UUID, TextDisplay> nameplates = new ConcurrentHashMap<>();
    private final Map<UUID, Map<Scoreboard, ScoreboardAliasState>> scoreboardStates = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> awaitingNick = ConcurrentHashMap.newKeySet();

    private NamespacedKey actionKey;
    private LuckPerms luckPerms;
    private BukkitTask nameplateTask;
    private BukkitTask syncTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        actionKey = new NamespacedKey(this, "menu_action");

        if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            try {
                luckPerms = LuckPermsProvider.get();
                getLogger().info("LuckPerms detectado: los prefijos se obtendran de sus metadatos.");
            } catch (IllegalStateException exception) {
                getLogger().warning("No se pudo conectar con LuckPerms: " + exception.getMessage());
            }
        } else {
            getLogger().warning("LuckPerms no esta instalado. Los disfraces funcionaran sin prefijo de rango.");
        }

        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("nick") != null) getCommand("nick").setExecutor(this);

        long syncInterval = Math.max(1L, getConfig().getLong("settings.sync-interval-ticks", 2L));
        nameplateTask = Bukkit.getScheduler().runTaskTimer(this, this::refreshNameplates, 1L, 1L);
        syncTask = Bukkit.getScheduler().runTaskTimer(this, this::refreshTabAndScoreboards, 1L, syncInterval);
        getLogger().info("NameGuis 1.2.0 enabled.");
    }

    @Override
    public void onDisable() {
        if (nameplateTask != null) nameplateTask.cancel();
        if (syncTask != null) syncTask.cancel();
        for (Player player : Bukkit.getOnlinePlayers()) {
            removeNameplate(player.getUniqueId());
            restoreScoreboards(player);
            disguises.remove(player.getUniqueId());
            awaitingNick.remove(player.getUniqueId());
            player.playerListName(identityComponent(player, player.getName()));
        }
        scoreboardStates.clear();
        selectedRankGroups.clear();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            Player joined = event.getPlayer();
            if (!joined.isOnline()) return;
            joined.playerListName(identityComponent(joined, joined.getName()));

            for (Player target : Bukkit.getOnlinePlayers()) {
                Disguise disguise = disguises.get(target.getUniqueId());
                if (disguise == null) continue;
                updateNameplate(target);
                applyScoreboardAlias(target, joined.getScoreboard());
            }
        }, 5L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        restoreDisguise(player, false);
        selectedRankGroups.remove(player.getUniqueId());
        awaitingNick.remove(player.getUniqueId());
    }

    @EventHandler
    public void onChat(AsyncChatEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        if (awaitingNick.remove(uuid)) {
            event.setCancelled(true);
            String requested = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
            Bukkit.getScheduler().runTask(this, () -> {
                Player player = Bukkit.getPlayer(uuid);
                if (player == null) return;
                if (requested.equalsIgnoreCase("cancelar")) {
                    send(player, "nick-cancelled");
                    openNickMenu(player);
                    return;
                }
                if (!VALID_NICK.matcher(requested).matches()) {
                    send(player, "invalid-nick");
                    openNickMenu(player);
                    return;
                }
                applyDisguise(player, requested);
            });
            return;
        }

        event.renderer((source, sourceDisplayName, message, viewer) -> {
            Disguise disguise = disguises.get(source.getUniqueId());
            if (disguise == null) {
                return Component.empty().append(sourceDisplayName).append(Component.text(": ")).append(message);
            }
            return Component.empty().append(identityComponent(source, disguise.nick))
                    .append(Component.text(": ")).append(message);
        });
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof NickMenuHolder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;
        String action = clicked.getItemMeta().getPersistentDataContainer()
                .get(actionKey, PersistentDataType.STRING);
        if (action == null) return;

        if (action.startsWith("rank:")) {
            selectRank(player, action.substring("rank:".length()));
            return;
        }

        switch (action) {
            case "random" -> {
                String nick = randomFreeName(player);
                if (nick == null) {
                    player.closeInventory();
                    sendRaw(player, "<red>No quedan nombres libres en la lista. Añade más en config.yml.</red>");
                    return;
                }
                player.closeInventory();
                applyDisguise(player, nick);
            }
            case "custom" -> {
                awaitingNick.add(player.getUniqueId());
                player.closeInventory();
                send(player, "nick-prompt");
            }
            case "restore" -> {
                player.closeInventory();
                restoreDisguise(player, true);
            }
            case "ranks" -> openRankMenu(player, 0);
            case "ranks-next" -> openRankMenu(player, getRankMenuPage(event, 0) + 1);
            case "ranks-prev" -> openRankMenu(player, Math.max(0, getRankMenuPage(event, 0) - 1));
            case "ranks-back" -> openNickMenu(player);
            case "close" -> player.closeInventory();
            default -> { }
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof NickMenuHolder) {
            event.setCancelled(true);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sendRaw(sender, "<red>Este comando solo puede usarlo un jugador.</red>");
            return true;
        }
        if (!player.hasPermission("nameguis.use") || !player.hasPermission("nameguis.disguise")) {
            send(player, "no-permission");
            return true;
        }
        openNickMenu(player);
        return true;
    }

    private void openNickMenu(Player player) {
        NickMenuHolder holder = new NickMenuHolder();
        Inventory inventory = Bukkit.createInventory(holder, 27,
                MINI.deserialize(getConfig().getString("disguise.menu-title",
                        "<gradient:#6A5CFF:#00D9FF><bold>IDENTIDAD ENCUBIERTA</bold></gradient>")));
        holder.inventory = inventory;

        inventory.setItem(10, createItem(Material.PLAYER_HEAD,
                "<gradient:#44D7FF:#6A5CFF><bold>Perfil aleatorio</bold></gradient>",
                List.of("<gray>Elige un nombre creible al azar.</gray>",
                        "<dark_gray>Hay muchos perfiles disponibles.</dark_gray>"), "random"));
        inventory.setItem(13, createItem(Material.WRITABLE_BOOK,
                "<gradient:#F6D365:#FDA085><bold>Elegir mi nick</bold></gradient>",
                List.of("<gray>Escribe un nick personalizado.</gray>",
                        "<dark_gray>De 3 a 16 letras, numeros o _.</dark_gray>"), "custom"));
        inventory.setItem(16, createItem(Material.BARRIER,
                "<red><bold>Restaurar identidad</bold></red>",
                List.of("<gray>Vuelve a mostrar tu nick original.</gray>"), "restore"));
        String selectedRank = selectedRankGroups.get(player.getUniqueId());
        inventory.setItem(22, createItem(Material.NAME_TAG,
                "<gradient:#8E2DE2:#4A00E0><bold>Seleccionar rango</bold></gradient>",
                List.of("<gray>Elige un grupo existente de LuckPerms.</gray>",
                        "<gray>Rango actual: <white>" + (selectedRank == null ? "Tu rango real" : selectedRank) + "</white></gray>",
                        "<dark_gray>Solo cambia lo que se muestra.</dark_gray>"), "ranks"));
        inventory.setItem(26, createItem(Material.GRAY_STAINED_GLASS_PANE,
                "<gray>Cerrar</gray>", List.of(), "close"));

        player.openInventory(inventory);
    }


    private int getRankMenuPage(InventoryClickEvent event, int fallback) {
        if (event.getView().getTopInventory().getHolder() instanceof RankMenuHolder holder) {
            return holder.page;
        }
        return fallback;
    }

    private void openRankMenu(Player player, int requestedPage) {
        if (luckPerms == null) {
            sendRaw(player, "<red>LuckPerms no esta disponible. No se pueden cargar los rangos.</red>");
            return;
        }

        List<Group> groups = new ArrayList<>(luckPerms.getGroupManager().getLoadedGroups());
        groups.sort(Comparator.comparing(Group::getName, String.CASE_INSENSITIVE_ORDER));
        int maxPage = Math.max(0, (groups.size() - 1) / 45);
        int page = Math.max(0, Math.min(requestedPage, maxPage));

        RankMenuHolder holder = new RankMenuHolder(page);
        Inventory inventory = Bukkit.createInventory(holder, 54,
                MINI.deserialize("<gradient:#8E2DE2:#4A00E0><bold>RANGOS DE LUCKPERMS</bold></gradient>"));
        holder.inventory = inventory;

        int start = page * 45;
        for (int slot = 0; slot < 45; slot++) {
            int index = start + slot;
            if (index >= groups.size()) break;
            inventory.setItem(slot, createRankItem(groups.get(index)));
        }

        inventory.setItem(45, createItem(Material.ARROW, "<yellow>Pagina anterior</yellow>",
                List.of("<gray>Vuelve a la pagina anterior.</gray>"), "ranks-prev"));
        inventory.setItem(48, createItem(Material.OAK_DOOR, "<aqua>Volver</aqua>",
                List.of("<gray>Regresa al menu de identidad.</gray>"), "ranks-back"));
        inventory.setItem(49, createItem(Material.NAME_TAG, "<green>Usar mi rango real</green>",
                List.of("<gray>Se mostrara tu prefijo personal de LuckPerms.</gray>"), "rank:__default__"));
        inventory.setItem(53, createItem(Material.ARROW, "<yellow>Pagina siguiente</yellow>",
                List.of("<gray>Avanza a la siguiente pagina.</gray>"), "ranks-next"));

        if (groups.isEmpty()) {
            inventory.setItem(22, createItem(Material.BARRIER, "<red>No hay grupos cargados</red>",
                    List.of("<gray>Revisa la configuracion de LuckPerms.</gray>"), "noop"));
        }

        player.openInventory(inventory);
    }

    private ItemStack createRankItem(Group group) {
        ItemStack stack = new ItemStack(Material.NAME_TAG);
        ItemMeta meta = stack.getItemMeta();
        Component prefix = groupPrefix(group);
        Component title = PlainTextComponentSerializer.plainText().serialize(prefix).isBlank()
                ? Component.text(group.getName())
                : prefix.append(Component.space()).append(Component.text(group.getName()));
        meta.displayName(title);
        meta.lore(List.of(
                MINI.deserialize("<gray>Grupo de LuckPerms:</gray> <white>" + group.getName() + "</white>"),
                MINI.deserialize("<dark_gray>Selecciona para usar este rango visual.</dark_gray>"),
                MINI.deserialize("<red>No modifica permisos ni grupos reales.</red>")
        ));
        meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, "rank:" + group.getName());
        stack.setItemMeta(meta);
        return stack;
    }

    private void selectRank(Player player, String groupName) {
        if (luckPerms == null) {
            sendRaw(player, "<red>LuckPerms no esta disponible.</red>");
            return;
        }

        if (groupName.equals("__default__")) {
            selectedRankGroups.remove(player.getUniqueId());
        } else {
            Group group = luckPerms.getGroupManager().getGroup(groupName);
            if (group == null) {
                sendRaw(player, "<red>Ese grupo ya no existe en LuckPerms. Abre el selector de nuevo.</red>");
                openRankMenu(player, 0);
                return;
            }
            selectedRankGroups.put(player.getUniqueId(), group.getName());
        }

        Disguise current = disguises.get(player.getUniqueId());
        if (current != null) {
            disguises.put(player.getUniqueId(),
                    new Disguise(current.nick, selectedRankGroups.get(player.getUniqueId())));
            refreshPlayerPresentation(player);
        }

        String selected = selectedRankGroups.get(player.getUniqueId());
        sendRaw(player, selected == null
                ? "<green>Ahora se mostrara tu rango real de LuckPerms.</green>"
                : "<green>Rango visual seleccionado: <white>" + selected + "</white>.</green>");
        openNickMenu(player);
    }

    private ItemStack createItem(Material material, String title, List<String> lore, String action) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(MINI.deserialize(title));
        List<Component> lines = new ArrayList<>();
        for (String line : lore) lines.add(MINI.deserialize(line));
        meta.lore(lines);
        meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
        stack.setItemMeta(meta);
        return stack;
    }

    private void applyDisguise(Player player, String nick) {
        if (!player.hasPermission("nameguis.disguise")) {
            send(player, "no-permission");
            return;
        }
        if (!VALID_NICK.matcher(nick).matches()) {
            send(player, "invalid-nick");
            return;
        }
        if (isNickTaken(player, nick)) {
            send(player, "nick-collision");
            return;
        }

        // Restores a previous alias before creating the new one.
        restoreScoreboards(player);
        disguises.put(player.getUniqueId(), new Disguise(nick, selectedRankGroups.get(player.getUniqueId())));

        refreshPlayerPresentation(player);
        send(player, "disguise-enabled", Map.of("{name}", nick));
    }

    private void restoreDisguise(Player player, boolean notify) {
        disguises.remove(player.getUniqueId());
        selectedRankGroups.remove(player.getUniqueId());
        awaitingNick.remove(player.getUniqueId());
        removeNameplate(player.getUniqueId());
        restoreScoreboards(player);
        applyTabName(player);
        if (notify) send(player, "disguise-disabled");
    }

    private boolean isNickTaken(Player self, String nick) {
        if (!getConfig().getBoolean("settings.prevent-online-nick-collision", true)) return false;

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!online.getUniqueId().equals(self.getUniqueId())
                    && online.getName().equalsIgnoreCase(nick)) return true;
        }
        for (Map.Entry<UUID, Disguise> entry : disguises.entrySet()) {
            if (!entry.getKey().equals(self.getUniqueId())
                    && entry.getValue().nick.equalsIgnoreCase(nick)) return true;
        }
        for (Scoreboard board : allVisibleScoreboards()) {
            if (board.getEntries().contains(nick)
                    && !nick.equalsIgnoreCase(self.getName())) return true;
        }
        return false;
    }

    private String randomFreeName(Player player) {
        List<String> names = new ArrayList<>(getConfig().getStringList("disguise.random-names"));
        Collections.shuffle(names);
        for (String name : names) {
            String candidate = name == null ? "" : name.trim();
            if (VALID_NICK.matcher(candidate).matches() && !isNickTaken(player, candidate)) {
                return candidate;
            }
        }
        return null;
    }


    private void refreshNameplates() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (disguises.containsKey(player.getUniqueId())) {
                updateNameplate(player);
            }
        }
    }

    private void refreshTabAndScoreboards() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!disguises.containsKey(player.getUniqueId())) continue;
            applyTabName(player);
            if (getConfig().getBoolean("settings.scoreboard-sync", true)) {
                applyScoreboardAliases(player);
            }
        }
    }

    private void refreshPlayerPresentation(Player player) {
        updateNameplate(player);
        TextDisplay display = nameplates.get(player.getUniqueId());
        Disguise disguise = disguises.get(player.getUniqueId());
        if (display != null && display.isValid() && disguise != null) {
            display.text(identityComponent(player, disguise.nick));
        }
        applyTabName(player);
        if (getConfig().getBoolean("settings.scoreboard-sync", true)) {
            applyScoreboardAliases(player);
        }
    }

    private void updateNameplate(Player player) {
        Disguise disguise = disguises.get(player.getUniqueId());
        if (disguise == null) {
            removeNameplate(player.getUniqueId());
            return;
        }

        Location location = player.getLocation().clone().add(0,
                player.getHeight() + getConfig().getDouble("nametag.offset", 0.12), 0);
        TextDisplay display = nameplates.get(player.getUniqueId());
        boolean created = display == null || !display.isValid() || display.getWorld() != player.getWorld();
        if (created) {
            if (display != null && display.isValid()) display.remove();
            display = player.getWorld().spawn(location, TextDisplay.class, entity -> {
                entity.setPersistent(false);
                entity.setInvulnerable(true);
                entity.setGravity(false);
                entity.setSilent(true);
                entity.setBillboard(Display.Billboard.CENTER);
                entity.setDefaultBackground(false);
                entity.setSeeThrough(getConfig().getBoolean("nametag.see-through", true));
                entity.setShadowed(getConfig().getBoolean("nametag.shadow", true));
                entity.setLineWidth(240);
                entity.setViewRange((float) getConfig().getDouble("nametag.view-range", 1.0));
                entity.text(identityComponent(player, disguise.nick));
            });
            nameplates.put(player.getUniqueId(), display);
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                if (viewer.canSee(player)) viewer.showEntity(this, display);
                else viewer.hideEntity(this, display);
            }
        } else {
            // One-tick positioning keeps the label directly above the player's current hitbox.
            display.teleport(location);
        }
    }

        Disguise disguise = disguises.get(player.getUniqueId());
        if (disguise == null) {
            removeNameplate(player.getUniqueId());
            return;
        }

        TextDisplay display = nameplates.get(player.getUniqueId());
        if (display == null || !display.isValid() || display.getWorld() != player.getWorld()) {
            if (display != null && display.isValid()) display.remove();
            display = player.getWorld().spawn(
                    player.getLocation().add(0, getConfig().getDouble("nametag.height", 2.35), 0),
                    TextDisplay.class, entity -> {
                        entity.setPersistent(false);
                        entity.setInvulnerable(true);
                        entity.setGravity(false);
                        entity.setSilent(true);
                        entity.setBillboard(Display.Billboard.CENTER);
                        entity.setDefaultBackground(false);
                        entity.setSeeThrough(getConfig().getBoolean("nametag.see-through", true));
                        entity.setShadowed(getConfig().getBoolean("nametag.shadow", true));
                        entity.setLineWidth(240);
                        entity.setViewRange((float) getConfig().getDouble("nametag.view-range", 1.0));
                    });
            nameplates.put(player.getUniqueId(), display);
        }

        display.teleport(player.getLocation().add(0, getConfig().getDouble("nametag.height", 2.35), 0));
        display.text(identityComponent(player, disguise.nick));
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.canSee(player)) viewer.showEntity(this, display);
            else viewer.hideEntity(this, display);
        }
    }

    private void removeNameplate(UUID uuid) {
        TextDisplay display = nameplates.remove(uuid);
        if (display != null && display.isValid()) display.remove();
    }

    private void applyTabName(Player player) {
        Disguise disguise = disguises.get(player.getUniqueId());
        String visibleName = disguise == null ? player.getName() : disguise.nick;
        player.playerListName(identityComponent(player, visibleName));
    }

    private Component identityComponent(Player player, String visibleName) {
        Component prefix = disguisePrefix(player);
        if (PlainTextComponentSerializer.plainText().serialize(prefix).isBlank()) {
            return Component.text(visibleName);
        }
        return prefix.append(Component.space()).append(Component.text(visibleName));
    }

    private Component disguisePrefix(Player player) {
        Disguise disguise = disguises.get(player.getUniqueId());
        if (disguise != null && disguise.rankGroup != null && luckPerms != null) {
            Group group = luckPerms.getGroupManager().getGroup(disguise.rankGroup);
            if (group != null) return groupPrefix(group);
        }
        return luckPermsPrefix(player);
    }

    private Component groupPrefix(Group group) {
        try {
            String prefix = group.getCachedData().getMetaData().getPrefix();
            return parsePrefix(prefix);
        } catch (RuntimeException exception) {
            return Component.empty();
        }
    }

    private Component luckPermsPrefix(Player player) {
        if (luckPerms == null) return Component.empty();
        try {
            String prefix = luckPerms.getPlayerAdapter(Player.class).getMetaData(player).getPrefix();
            return parsePrefix(prefix);
        } catch (RuntimeException exception) {
            return Component.empty();
        }
    }

    private Component parsePrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) return Component.empty();
        if (prefix.contains("<") && prefix.contains(">")) return MINI.deserialize(prefix);
        return LegacyComponentSerializer.legacyAmpersand().deserialize(prefix.replace('§', '&'));
    }

    private String scoreboardPrefix(Player player) {
        Component prefix = disguisePrefix(player);
        if (PlainTextComponentSerializer.plainText().serialize(prefix).isBlank()) return "";
        String serialized = LegacyComponentSerializer.legacySection().serialize(prefix) + " ";
        if (serialized.length() <= 64) return serialized;

        String plain = PlainTextComponentSerializer.plainText().serialize(prefix);
        if (plain.length() > 48) plain = plain.substring(0, 48);
        return plain + " ";
    }

    private List<Scoreboard> allVisibleScoreboards() {
        Map<Scoreboard, Boolean> unique = new IdentityHashMap<>();
        if (Bukkit.getScoreboardManager() != null) {
            unique.put(Bukkit.getScoreboardManager().getMainScoreboard(), Boolean.TRUE);
        }
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            unique.put(viewer.getScoreboard(), Boolean.TRUE);
        }
        return new ArrayList<>(unique.keySet());
    }

    private void applyScoreboardAliases(Player player) {
        if (!getConfig().getBoolean("settings.scoreboard-sync", true)) return;
        for (Scoreboard board : allVisibleScoreboards()) {
            applyScoreboardAlias(player, board);
        }
    }

    private void applyScoreboardAlias(Player player, Scoreboard board) {
        Disguise disguise = disguises.get(player.getUniqueId());
        if (disguise == null || board == null) return;

        UUID uuid = player.getUniqueId();
        String realName = player.getName();
        Map<Scoreboard, ScoreboardAliasState> states = scoreboardStates.computeIfAbsent(
                uuid, key -> Collections.synchronizedMap(new IdentityHashMap<>()));
        ScoreboardAliasState state = states.get(board);

        if (state == null) {
            if (board.getEntries().contains(disguise.nick)
                    && !disguise.nick.equalsIgnoreCase(realName)) return;

            Team oldTeam = board.getEntryTeam(realName);
            String oldTeamName = oldTeam == null ? null : oldTeam.getName();
            String suffix = oldTeam == null ? "" : oldTeam.getSuffix();

            String token = uuid.toString().replace("-", "").substring(0, 12);
            String aliasTeamName = "ngd" + token;
            String hiddenTeamName = "ngh" + token;
            Team aliasTeam = board.getTeam(aliasTeamName);
            if (aliasTeam == null) aliasTeam = board.registerNewTeam(aliasTeamName);
            Team hiddenTeam = board.getTeam(hiddenTeamName);
            if (hiddenTeam == null) hiddenTeam = board.registerNewTeam(hiddenTeamName);

            if (oldTeam != null) oldTeam.removeEntry(realName);
            hiddenTeam.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
            hiddenTeam.addEntry(realName);
            aliasTeam.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
            aliasTeam.setPrefix(scoreboardPrefix(player));
            aliasTeam.setSuffix(suffix);
            aliasTeam.addEntry(disguise.nick);

            state = new ScoreboardAliasState(aliasTeamName, hiddenTeamName, oldTeamName, disguise.nick);
            states.put(board, state);
        } else {
            Team aliasTeam = board.getTeam(state.aliasTeamName);
            if (aliasTeam == null) aliasTeam = board.registerNewTeam(state.aliasTeamName);
            Team hiddenTeam = board.getTeam(state.hiddenTeamName);
            if (hiddenTeam == null) hiddenTeam = board.registerNewTeam(state.hiddenTeamName);

            Team currentRealTeam = board.getEntryTeam(realName);
            if (currentRealTeam != null
                    && !currentRealTeam.getName().equals(state.hiddenTeamName)) {
                currentRealTeam.removeEntry(realName);
            }
            hiddenTeam.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
            hiddenTeam.addEntry(realName);
            aliasTeam.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
            aliasTeam.setPrefix(scoreboardPrefix(player));
            aliasTeam.addEntry(disguise.nick);
        }

        moveObjectiveEntries(board, realName, disguise.nick, state);
    }

    private void moveObjectiveEntries(Scoreboard board, String realName,
                                     String disguiseName, ScoreboardAliasState state) {
        for (Objective objective : board.getObjectives()) {
            Score original = objective.getScore(realName);
            if (!original.isScoreSet()) continue;
            int value = original.getScore();
            Score alias = objective.getScore(disguiseName);
            alias.setScore(value);
            state.copiedScores.put(objective.getName(), value);
            original.resetScore();
        }
    }

    private void restoreScoreboards(Player player) {
        Map<Scoreboard, ScoreboardAliasState> states = scoreboardStates.remove(player.getUniqueId());
        if (states == null) return;

        String realName = player.getName();
        synchronized (states) {
            for (Map.Entry<Scoreboard, ScoreboardAliasState> entry : states.entrySet()) {
                Scoreboard board = entry.getKey();
                ScoreboardAliasState state = entry.getValue();

                for (Map.Entry<String, Integer> savedScore : state.copiedScores.entrySet()) {
                    Objective objective = board.getObjective(savedScore.getKey());
                    if (objective == null) continue;
                    Score alias = objective.getScore(state.disguiseName);
                    Score original = objective.getScore(realName);
                    if (alias.isScoreSet()) {
                        if (!original.isScoreSet()) original.setScore(alias.getScore());
                        alias.resetScore();
                    }
                }

                Team aliasTeam = board.getTeam(state.aliasTeamName);
                if (aliasTeam != null) {
                    aliasTeam.removeEntry(state.disguiseName);
                    if (aliasTeam.getEntries().isEmpty()) aliasTeam.unregister();
                }
                Team hiddenTeam = board.getTeam(state.hiddenTeamName);
                if (hiddenTeam != null) {
                    hiddenTeam.removeEntry(realName);
                    if (hiddenTeam.getEntries().isEmpty()) hiddenTeam.unregister();
                }
                if (state.previousTeamName != null) {
                    Team previous = board.getTeam(state.previousTeamName);
                    if (previous != null) previous.addEntry(realName);
                }
            }
        }
    }

    private void send(Player player, String key) {
        send(player, key, Map.of());
    }

    private void send(Player player, String key, Map<String, String> replacements) {
        String message = getConfig().getString("messages." + key, "");
        for (Map.Entry<String, String> replacement : replacements.entrySet()) {
            message = message.replace(replacement.getKey(), replacement.getValue());
        }
        sendRaw(player, message);
    }

    private void sendRaw(CommandSender sender, String miniMessage) {
        if (sender == null || miniMessage == null || miniMessage.isBlank()) return;
        String prefix = getConfig().getString("messages.prefix", "");
        sender.sendMessage(MINI.deserialize(prefix + miniMessage));
    }

    private static final class Disguise {
        private final String nick;
        private final String rankGroup;
        private Disguise(String nick, String rankGroup) {
            this.nick = nick;
            this.rankGroup = rankGroup;
        }
    }

    private static final class ScoreboardAliasState {
        private final String aliasTeamName;
        private final String hiddenTeamName;
        private final String previousTeamName;
        private final String disguiseName;
        private final Map<String, Integer> copiedScores = new LinkedHashMap<>();

        private ScoreboardAliasState(String aliasTeamName, String hiddenTeamName,
                                     String previousTeamName, String disguiseName) {
            this.aliasTeamName = aliasTeamName;
            this.hiddenTeamName = hiddenTeamName;
            this.previousTeamName = previousTeamName;
            this.disguiseName = disguiseName;
        }
    }

    private static final class RankMenuHolder implements InventoryHolder {
        private final int page;
        private Inventory inventory;
        private RankMenuHolder(int page) { this.page = page; }
        @Override public Inventory getInventory() { return inventory; }
    }

    private static final class NickMenuHolder implements InventoryHolder {
        private Inventory inventory;
        @Override public Inventory getInventory() { return inventory; }
    }
}