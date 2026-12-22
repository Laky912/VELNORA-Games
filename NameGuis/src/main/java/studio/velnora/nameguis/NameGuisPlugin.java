package studio.velnora.nameguis;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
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
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.scheduler.BukkitTask;

public final class NameGuisPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Pattern VALID_NICK = Pattern.compile("^[A-Za-z0-9_]{3,16}$");

    private final Map<UUID, TextDisplay> nameplates = new ConcurrentHashMap<>();
    private final Map<UUID, Disguise> disguises = new ConcurrentHashMap<>();
    private final Map<UUID, String> realRanks = new ConcurrentHashMap<>();
    private final Map<UUID, Long> playedSeconds = new ConcurrentHashMap<>();
    private final Map<UUID, Long> sessionStart = new ConcurrentHashMap<>();
    private final Map<UUID, Map<Scoreboard, TeamState>> hiddenTeams = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> awaitingNick = ConcurrentHashMap.newKeySet();

    private NamespacedKey actionKey;
    private NamespacedKey payloadKey;
    private YamlConfiguration data;
    private BukkitTask updateTask;
    private BukkitTask saveTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        actionKey = new NamespacedKey(this, "menu_action");
        payloadKey = new NamespacedKey(this, "menu_payload");
        loadData();
        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("nick") != null) getCommand("nick").setExecutor(this);
        if (getCommand("names") != null) getCommand("names").setExecutor(this);

        for (Player player : Bukkit.getOnlinePlayers()) sessionStart.put(player.getUniqueId(), System.currentTimeMillis());
        for (Player target : Bukkit.getOnlinePlayers()) {
            ensureNameplate(target);
            for (Player viewer : Bukkit.getOnlinePlayers()) hideVanillaName(target, viewer);
            applyTabName(target);
        }

        long interval = Math.max(2L, getConfig().getLong("settings.update-interval-ticks", 10L));
        updateTask = Bukkit.getScheduler().runTaskTimer(this, this::updateNameplates, interval, interval);
        long saveInterval = Math.max(10L, getConfig().getLong("settings.playtime-save-interval-seconds", 60L));
        saveTask = Bukkit.getScheduler().runTaskTimer(this, this::saveData, saveInterval * 20L, saveInterval * 20L);
        getLogger().info("NameGuis enabled.");
    }

    @Override
    public void onDisable() {
        if (updateTask != null) updateTask.cancel();
        if (saveTask != null) saveTask.cancel();
        for (Player player : Bukkit.getOnlinePlayers()) {
            TextDisplay display = nameplates.remove(player.getUniqueId());
            if (display != null && display.isValid()) display.remove();
            disguises.remove(player.getUniqueId());
            awaitingNick.remove(player.getUniqueId());
            applyTabName(player);
            restoreVanillaName(player);
            addSessionTime(player.getUniqueId());
        }
        saveData();
    }

    private void loadData() {
        data = new YamlConfiguration();
        File file = new File(getDataFolder(), "data.yml");
        if (!file.exists()) return;
        try {
            data.load(file);
            if (data.getConfigurationSection("ranks") != null) {
                for (String key : data.getConfigurationSection("ranks").getKeys(false)) {
                    try { realRanks.put(UUID.fromString(key), data.getString("ranks." + key, "")); }
                    catch (IllegalArgumentException ignored) { }
                }
            }
            if (data.getConfigurationSection("playtime") != null) {
                for (String key : data.getConfigurationSection("playtime").getKeys(false)) {
                    try { playedSeconds.put(UUID.fromString(key), data.getLong("playtime." + key, 0L)); }
                    catch (IllegalArgumentException ignored) { }
                }
            }
        } catch (Exception exception) {
            getLogger().severe("No se pudo leer data.yml: " + exception.getMessage());
        }
    }

    private synchronized void saveData() {
        if (data == null) data = new YamlConfiguration();
        for (UUID uuid : playedSeconds.keySet()) data.set("playtime." + uuid, getPlaytime(uuid));
        for (UUID uuid : sessionStart.keySet()) data.set("playtime." + uuid, getPlaytime(uuid));
        for (Map.Entry<UUID, String> entry : realRanks.entrySet()) data.set("ranks." + entry.getKey(), entry.getValue());
        try {
            if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
                getLogger().warning("No se pudo crear la carpeta de NameGuis.");
                return;
            }
            data.save(new File(getDataFolder(), "data.yml"));
        } catch (Exception exception) {
            getLogger().severe("No se pudo guardar data.yml: " + exception.getMessage());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            Player joined = event.getPlayer();
            if (!joined.isOnline()) return;
            sessionStart.putIfAbsent(joined.getUniqueId(), System.currentTimeMillis());
            for (Player target : Bukkit.getOnlinePlayers()) {
                ensureNameplate(target);
                hideVanillaName(target, joined);
                hideVanillaName(target, target);
            }
            applyTabName(joined);
        }, 5L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        addSessionTime(player.getUniqueId());
        TextDisplay display = nameplates.remove(player.getUniqueId());
        if (display != null && display.isValid()) display.remove();
        disguises.remove(player.getUniqueId());
        awaitingNick.remove(player.getUniqueId());
        restoreVanillaName(player);
        saveData();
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
                if (!VALID_NICK.matcher(requested).matches()) {
                    send(player, "invalid-nick");
                    openNickMenu(player);
                    return;
                }
                if (collidesWithOnlinePlayer(player, requested)) {
                    send(player, "nick-collision");
                    openNickMenu(player);
                    return;
                }
                Disguise current = disguises.get(uuid);
                applyDisguise(player, requested, current == null ? "" : current.rank);
            });
            return;
        }

        event.renderer((source, sourceDisplayName, message, viewer) -> {
            Disguise disguise = disguises.get(source.getUniqueId());
            Component name = disguise == null ? sourceDisplayName : disguiseDisplayName(disguise);
            return Component.empty().append(name).append(Component.text(": ")).append(message);
        });
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof MenuHolder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;

        ItemMeta meta = clicked.getItemMeta();
        String action = meta.getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
        String payload = meta.getPersistentDataContainer().get(payloadKey, PersistentDataType.STRING);
        if (action == null) return;
        player.closeInventory();

        switch (action) {
            case "random_plain" -> {
                String nick = randomFreeName(player);
                if (nick != null) applyDisguise(player, nick, "");
                else sendRaw(player, "<red>No hay perfiles aleatorios disponibles.</red>");
            }
            case "random_ranked" -> {
                if (!player.hasPermission("nameguis.disguise.rank")) { send(player, "rank-permission"); return; }
                String nick = randomFreeName(player);
                String rank = randomRank();
                if (nick != null) applyDisguise(player, nick, rank);
            }
            case "custom_nick" -> {
                awaitingNick.add(player.getUniqueId());
                send(player, "nick-prompt");
            }
            case "choose_rank" -> {
                if (!player.hasPermission("nameguis.disguise.rank")) { send(player, "rank-permission"); return; }
                openRankMenu(player);
            }
            case "no_rank" -> {
                Disguise current = disguises.get(player.getUniqueId());
                if (current != null) applyDisguise(player, current.nick, "");
                else openNickMenu(player);
            }
            case "restore" -> restoreIdentity(player);
            case "rank_item" -> {
                if (!player.hasPermission("nameguis.disguise.rank")) { send(player, "rank-permission"); return; }
                applyDisguise(player, currentNick(player), payload == null ? "" : payload);
                send(player, "rank-selected");
            }
            default -> { }
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof MenuHolder) event.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("nick")) {
            if (!(sender instanceof Player player)) {
                sendRaw(sender, getConfig().getString("messages.not-player", "<red>Solo jugadores.</red>"));
                return true;
            }
            if (!player.hasPermission("nameguis.use") || !player.hasPermission("nameguis.disguise")) {
                send(player, "no-permission");
                return true;
            }
            openNickMenu(player);
            return true;
        }

        if (!sender.hasPermission("nameguis.admin")) {
            sendRaw(sender, getConfig().getString("messages.no-permission", "<red>No tienes permiso.</red>"));
            return true;
        }
        if (args.length == 0) {
            sendRaw(sender, getConfig().getString("messages.usage-names"));
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                reloadConfig();
                send(sender, "reload");
                for (Player player : Bukkit.getOnlinePlayers()) updateNameplate(player);
            }
            case "rank" -> {
                if (args.length < 3) { sendRaw(sender, getConfig().getString("messages.usage-names")); return true; }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) { send(sender, "player-not-found"); return true; }
                String rank = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
                realRanks.put(target.getUniqueId(), rank);
                saveData();
                updateNameplate(target);
                applyTabName(target);
                send(sender, "rank-set", Map.of("{player}", target.getName()));
            }
            case "reset" -> {
                if (args.length < 2) { sendRaw(sender, getConfig().getString("messages.usage-names")); return true; }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) { send(sender, "player-not-found"); return true; }
                realRanks.remove(target.getUniqueId());
                saveData();
                updateNameplate(target);
                applyTabName(target);
                send(sender, "rank-reset", Map.of("{player}", target.getName()));
            }
            case "reveal" -> {
                if (!sender.hasPermission("nameguis.reveal")) { send(sender, "no-permission"); return true; }
                if (args.length < 2) { sendRaw(sender, getConfig().getString("messages.usage-names")); return true; }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) { send(sender, "player-not-found"); return true; }
                Disguise disguise = disguises.get(target.getUniqueId());
                send(sender, "reveal", Map.of(
                        "{player}", target.getName(),
                        "{real}", target.getName(),
                        "{fake}", disguise == null ? "no" : disguise.nick));
            }
            default -> sendRaw(sender, getConfig().getString("messages.usage-names"));
        }
        return true;
    }

    private void openNickMenu(Player player) {
        MenuHolder holder = new MenuHolder();
        Inventory inventory = Bukkit.createInventory(holder, 27,
                MINI.deserialize(getConfig().getString("disguise.menu-title", "<aqua>IDENTIDAD ENCUBIERTA</aqua>")));
        holder.inventory = inventory;
        inventory.setItem(10, item(Material.NAME_TAG, "<gradient:#44D7FF:#6A5CFF><bold>Perfil aleatorio</bold></gradient>",
                List.of("<gray>Nick aleatorio sin rango</gray>"), "random_plain", null));
        inventory.setItem(12, item(Material.PLAYER_HEAD, "<gradient:#F6D365:#FDA085><bold>Perfil aleatorio + rango</bold></gradient>",
                List.of("<gray>Selecciona un nick y un rango falso</gray>"), "random_ranked", null));
        inventory.setItem(14, item(Material.WRITABLE_BOOK, "<gradient:#8E2DE2:#4A00E0><bold>Elegir mi nick</bold></gradient>",
                List.of("<gray>Escribe tu propio nick en el chat</gray>"), "custom_nick", null));
        inventory.setItem(16, item(Material.NAME_TAG, "<gradient:#00C9FF:#92FE9D><bold>Elegir rango</bold></gradient>",
                List.of("<gray>Escoge un rango visual</gray>"), "choose_rank", null));
        inventory.setItem(22, item(Material.PAPER, "<gray>Quitar rango falso</gray>",
                List.of("<gray>Conserva el nick y oculta el rango</gray>"), "no_rank", null));
        inventory.setItem(26, item(Material.BARRIER, "<red><bold>Restaurar identidad</bold></red>",
                List.of("<gray>Vuelve a mostrar tu nick y rango reales</gray>"), "restore", null));
        player.openInventory(inventory);
    }

    private void openRankMenu(Player player) {
        List<String> ranks = getConfig().getStringList("disguise.fake-ranks");
        MenuHolder holder = new MenuHolder();
        Inventory inventory = Bukkit.createInventory(holder, 27,
                MINI.deserialize("<gradient:#00C9FF:#92FE9D>SELECCIONAR RANGO</gradient>"));
        holder.inventory = inventory;
        inventory.setItem(22, item(Material.PAPER, "<gray>Sin rango</gray>",
                List.of("<gray>Oculta el rango del disfraz</gray>"), "no_rank", null));
        int[] slots = {10, 11, 12, 13, 14, 15, 16};
        for (int i = 0; i < Math.min(ranks.size(), slots.length); i++) {
            String rank = ranks.get(i);
            inventory.setItem(slots[i], item(Material.NAME_TAG, rank,
                    List.of("<dark_gray>Rango solo visual</dark_gray>"), "rank_item", rank));
        }
        player.openInventory(inventory);
    }

    private ItemStack item(Material material, String title, List<String> lore, String action, String payload) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(MINI.deserialize(title));
        List<Component> lines = new ArrayList<>();
        for (String line : lore) lines.add(MINI.deserialize(line));
        meta.lore(lines);
        meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
        if (payload != null) meta.getPersistentDataContainer().set(payloadKey, PersistentDataType.STRING, payload);
        stack.setItemMeta(meta);
        return stack;
    }

    private void applyDisguise(Player player, String nick, String rank) {
        if (!player.hasPermission("nameguis.disguise")) { send(player, "no-permission"); return; }
        if (!VALID_NICK.matcher(nick).matches()) { send(player, "invalid-nick"); return; }
        if (rank != null && !rank.isBlank() && !player.hasPermission("nameguis.disguise.rank")) {
            send(player, "rank-permission");
            return;
        }
        if (collidesWithOnlinePlayer(player, nick)) { send(player, "nick-collision"); return; }
        disguises.put(player.getUniqueId(), new Disguise(nick, rank == null ? "" : rank));
        applyTabName(player);
        updateNameplate(player);
        send(player, "disguise-enabled", Map.of("{name}", nick));
    }

    private String currentNick(Player player) {
        Disguise disguise = disguises.get(player.getUniqueId());
        return disguise == null ? player.getName() : disguise.nick;
    }

    private boolean collidesWithOnlinePlayer(Player self, String nick) {
        if (!getConfig().getBoolean("settings.prevent-online-nick-collision", true)) return false;
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!online.getUniqueId().equals(self.getUniqueId()) && online.getName().equalsIgnoreCase(nick)) return true;
        }
        return false;
    }

    private String randomFreeName(Player player) {
        List<String> names = getConfig().getStringList("disguise.random-names");
        if (names.isEmpty()) return null;
        List<String> shuffled = new ArrayList<>(names);
        Collections.shuffle(shuffled);
        for (String name : shuffled) {
            if (VALID_NICK.matcher(name).matches() && !collidesWithOnlinePlayer(player, name)) return name;
        }
        return null;
    }

    private String randomRank() {
        List<String> ranks = getConfig().getStringList("disguise.fake-ranks");
        if (ranks.isEmpty()) return "";
        return ranks.get(ThreadLocalRandom.current().nextInt(ranks.size()));
    }

    private void restoreIdentity(Player player) {
        disguises.remove(player.getUniqueId());
        awaitingNick.remove(player.getUniqueId());
        applyTabName(player);
        updateNameplate(player);
        send(player, "disguise-disabled");
    }

    private void applyTabName(Player player) {
        Disguise disguise = disguises.get(player.getUniqueId());
        if (disguise != null) {
            player.playerListName(disguiseDisplayName(disguise));
        } else {
            String rank = realRanks.getOrDefault(player.getUniqueId(),
                    getConfig().getString("nametag.default-rank", "<gray>Jugador</gray>"));
            player.playerListName(MINI.deserialize(rank + " <white>" + escapeMini(player.getName()) + "</white>"));
        }
    }

    private Component disguiseDisplayName(Disguise disguise) {
        String text = disguise.rank.isBlank()
                ? "<white>" + escapeMini(disguise.nick) + "</white>"
                : disguise.rank + " <white>" + escapeMini(disguise.nick) + "</white>";
        return MINI.deserialize(text);
    }

    private void ensureNameplate(Player player) {
        TextDisplay current = nameplates.get(player.getUniqueId());
        if (current == null || !current.isValid() || current.getWorld() != player.getWorld()) {
            if (current != null && current.isValid()) current.remove();
            TextDisplay display = player.getWorld().spawn(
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
    }

    private void updateNameplates() {
        for (Player player : Bukkit.getOnlinePlayers()) updateNameplate(player);
    }

    private void updateNameplate(Player player) {
        ensureNameplate(player);
        TextDisplay display = nameplates.get(player.getUniqueId());
        if (display == null || !display.isValid()) return;

        double height = getConfig().getDouble("nametag.height", 2.35);
        display.teleport(player.getLocation().add(0, height, 0));

        // Respeta los sistemas de vanish que ocultan al jugador para cada observador.
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.canSee(player)) viewer.showEntity(this, display);
            else viewer.hideEntity(this, display);
        }

        Disguise disguise = disguises.get(player.getUniqueId());
        String name = disguise == null ? player.getName() : disguise.nick;
        String rank = disguise == null
                ? realRanks.getOrDefault(player.getUniqueId(), getConfig().getString("nametag.default-rank", "<gray>Jugador</gray>"))
                : disguise.rank;
        double health = Math.max(0.0, player.getHealth());
        double maxHealth = player.getAttribute(Attribute.MAX_HEALTH) == null
                ? 20.0 : player.getAttribute(Attribute.MAX_HEALTH).getValue();

        String first = getConfig().getString("nametag.first-line", "<gray>{rank}</gray> <white>{name}</white>")
                .replace("{rank}", rank == null ? "" : rank)
                .replace("{name}", escapeMini(name));
        String second = getConfig().getString("nametag.second-line",
                "<red>❤ {health}/{max_health}</red> <dark_gray>•</dark_gray> <aqua>⌚ {playtime}</aqua>")
                .replace("{health}", formatNumber(health))
                .replace("{max_health}", formatNumber(maxHealth))
                .replace("{playtime}", formatPlaytime(getPlaytime(player.getUniqueId())));
        display.text(MINI.deserialize(first + "\n" + second));
        applyTabName(player);
    }

    private void hideVanillaName(Player target, Player viewer) {
        Scoreboard board = viewer.getScoreboard();
        String teamName = "ngh" + target.getUniqueId().toString().replace("-", "").substring(0, 8);
        Map<Scoreboard, TeamState> states = hiddenTeams.computeIfAbsent(target.getUniqueId(),
                key -> Collections.synchronizedMap(new IdentityHashMap<>()));
        if (states.containsKey(board)) return;

        Team previous = board.getEntryTeam(target.getName());
        String previousName = previous == null ? null : previous.getName();
        if (previous != null && previous.getName().equals(teamName)) {
            states.put(board, new TeamState(teamName, null));
            return;
        }
        if (previous != null) previous.removeEntry(target.getName());
        Team hidden = board.getTeam(teamName);
        if (hidden == null) hidden = board.registerNewTeam(teamName);
        hidden.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        hidden.addEntry(target.getName());
        states.put(board, new TeamState(teamName, previousName));
    }

    private void restoreVanillaName(Player target) {
        Map<Scoreboard, TeamState> states = hiddenTeams.remove(target.getUniqueId());
        if (states == null) return;
        synchronized (states) {
            for (Map.Entry<Scoreboard, TeamState> entry : states.entrySet()) {
                Scoreboard board = entry.getKey();
                TeamState state = entry.getValue();
                Team hidden = board.getTeam(state.hiddenTeam);
                if (hidden != null) {
                    hidden.removeEntry(target.getName());
                    if (hidden.getEntries().isEmpty()) hidden.unregister();
                }
                if (state.previousTeam != null) {
                    Team previous = board.getTeam(state.previousTeam);
                    if (previous != null) previous.addEntry(target.getName());
                }
            }
        }
    }

    private void addSessionTime(UUID uuid) {
        Long start = sessionStart.remove(uuid);
        if (start != null) playedSeconds.merge(uuid,
                Math.max(0L, (System.currentTimeMillis() - start) / 1000L), Long::sum);
    }

    private long getPlaytime(UUID uuid) {
        long base = playedSeconds.getOrDefault(uuid, 0L);
        Long start = sessionStart.get(uuid);
        return base + (start == null ? 0L : Math.max(0L, (System.currentTimeMillis() - start) / 1000L));
    }

    private String formatPlaytime(long seconds) {
        long days = seconds / 86400L;
        long hours = (seconds % 86400L) / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        if (days > 0) return days + "d " + hours + "h";
        if (hours > 0) return hours + "h " + minutes + "m";
        return minutes + "m";
    }

    private String formatNumber(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.US, "%.1f", value);
    }

    private String escapeMini(String input) {
        return input.replace("<", "\\<").replace(">", "\\>");
    }

    private void send(CommandSender sender, String key) { send(sender, key, Map.of()); }

    private void send(CommandSender sender, String key, Map<String, String> replacements) {
        String message = getConfig().getString("messages." + key, "");
        for (Map.Entry<String, String> replacement : replacements.entrySet()) {
            message = message.replace(replacement.getKey(), replacement.getValue());
        }
        if (!message.isBlank()) sendRaw(sender, message);
    }

    private void sendRaw(CommandSender sender, String miniMessage) {
        if (sender != null && miniMessage != null) {
            String prefix = getConfig().getString("messages.prefix", "");
            sender.sendMessage(MINI.deserialize(prefix + miniMessage));
        }
    }

    private static final class Disguise {
        private final String nick;
        private final String rank;
        private Disguise(String nick, String rank) {
            this.nick = nick;
            this.rank = rank == null ? "" : rank;
        }
    }

    private static final class TeamState {
        private final String hiddenTeam;
        private final String previousTeam;
        private TeamState(String hiddenTeam, String previousTeam) {
            this.hiddenTeam = hiddenTeam;
            this.previousTeam = previousTeam;
        }
    }

    private static final class MenuHolder implements InventoryHolder {
        private Inventory inventory;
        @Override public Inventory getInventory() { return inventory; }
    }
}