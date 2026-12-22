package studio.velnora.sponsors;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** RGB automatic announcements and a staff GUI to sponsor configured/custom messages. */
public final class SponsorsPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private static final Pattern GRADIENT = Pattern.compile("(?is)<gradient:(#[0-9a-f]{6}):(#[0-9a-f]{6})>(.*?)</gradient>");
    private static final Pattern HEX_TAG = Pattern.compile("(?i)<#([0-9a-f]{6})>");
    private static final Pattern FORMAT_TAG = Pattern.compile("(?i)<(/?)([a-z_]+)>");
    private static final Map<String, String> COLORS = Map.ofEntries(
            Map.entry("black", "§0"), Map.entry("dark_blue", "§1"),
            Map.entry("dark_green", "§2"), Map.entry("dark_aqua", "§3"),
            Map.entry("dark_red", "§4"), Map.entry("dark_purple", "§5"),
            Map.entry("gold", "§6"), Map.entry("gray", "§7"),
            Map.entry("dark_gray", "§8"), Map.entry("blue", "§9"),
            Map.entry("green", "§a"), Map.entry("aqua", "§b"),
            Map.entry("red", "§c"), Map.entry("light_purple", "§d"),
            Map.entry("yellow", "§e"), Map.entry("white", "§f"),
            Map.entry("bold", "§l"), Map.entry("italic", "§o"),
            Map.entry("underlined", "§n"), Map.entry("strikethrough", "§m"),
            Map.entry("obfuscated", "§k"), Map.entry("reset", "§r")
    );

    private final Random random = new Random();
    private final java.util.Set<UUID> awaitingCustomMessage = ConcurrentHashMap.newKeySet();
    private NamespacedKey actionKey;
    private NamespacedKey indexKey;
    private BukkitTask broadcastTask;
    private int lastMessageIndex = -1;
    private int sequentialIndex = 0;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        actionKey = new NamespacedKey(this, "sponsor_action");
        indexKey = new NamespacedKey(this, "sponsor_index");
        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("sponsor") != null) getCommand("sponsor").setExecutor(this);
        scheduleBroadcasts();
        getLogger().info("Sponsors menu enabled.");
    }

    @Override
    public void onDisable() {
        cancelBroadcastTask();
        awaitingCustomMessage.clear();
    }

    private void scheduleBroadcasts() {
        cancelBroadcastTask();
        if (!getConfig().getBoolean("settings.enabled", true)) return;
        long seconds = Math.max(5L, getConfig().getLong("settings.interval-seconds", 60L));
        long ticks = seconds * 20L;
        broadcastTask = Bukkit.getScheduler().runTaskTimer(this, this::broadcastNext, ticks, ticks);
    }

    private void cancelBroadcastTask() {
        if (broadcastTask != null) {
            broadcastTask.cancel();
            broadcastTask = null;
        }
    }

    private void broadcastNext() {
        String message = getNextFormattedMessage();
        if (message != null && !message.isBlank()) Bukkit.broadcastMessage(message);
    }

    private String getNextFormattedMessage() {
        List<String> messages = getConfig().getStringList("messages");
        if (messages.isEmpty()) return null;
        int index;
        String mode = getConfig().getString("settings.mode", "RANDOM");
        if ("SEQUENTIAL".equalsIgnoreCase(mode)) {
            index = Math.floorMod(sequentialIndex++, messages.size());
        } else if (messages.size() == 1) {
            index = 0;
        } else {
            do { index = random.nextInt(messages.size()); } while (index == lastMessageIndex);
        }
        lastMessageIndex = index;
        return formatAnnouncement(messages.get(index));
    }

    private String formatAnnouncement(String message) {
        return colorize(message);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("sponsors.admin")) {
            sender.sendMessage(colorize("<red>No tienes permiso para usar este comando.</red>"));
            return true;
        }

        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(colorize("<red>Este comando solo puede abrirse dentro del juego.</red>"));
                return true;
            }
            openSponsorMenu(player);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "reload" -> {
                reloadConfig();
                lastMessageIndex = -1;
                sequentialIndex = 0;
                scheduleBroadcasts();
                sender.sendMessage(colorize("<gradient:#5EE7DF:#B490CA>Configuración de anuncios recargada correctamente.</gradient>"));
            }
            case "toggle" -> {
                boolean enabled = !getConfig().getBoolean("settings.enabled", true);
                getConfig().set("settings.enabled", enabled);
                saveConfig();
                scheduleBroadcasts();
                sender.sendMessage(colorize(enabled
                        ? "<gradient:#56CCF2:#2F80ED>Los anuncios automáticos están activados.</gradient>"
                        : "<gradient:#F7971E:#FFD200>Los anuncios automáticos están desactivados.</gradient>"));
            }
            default -> sender.sendMessage(colorize("<gray>Uso: /sponsor [reload|toggle]</gray>"));
        }
        return true;
    }

    private void openSponsorMenu(Player player) {
        List<String> messages = getConfig().getStringList("messages");
        SponsorMenuHolder holder = new SponsorMenuHolder();
        Inventory inventory = Bukkit.createInventory(holder, 54,
                colorize("<gradient:#7F00FF:#00C6FF><bold>SPONSOR CENTER</bold></gradient>"));
        holder.inventory = inventory;

        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (slot >= 45) continue;
            inventory.setItem(slot, createItem(Material.GRAY_STAINED_GLASS_PANE, " ", List.of(), null, -1));
        }

        for (int i = 0; i < Math.min(messages.size(), 36); i++) {
            String preview = messages.get(i).replace("\n", " ");
            if (preview.length() > 90) preview = preview.substring(0, 87) + "...";
            List<String> lore = new ArrayList<>();
            lore.add(colorize("<gray>Haz clic para enviarlo a todo el servidor.</gray>"));
            lore.add(colorize("<dark_gray>"));
            lore.add(colorize("<white>" + preview.replace("§", "") + "</white>"));
            inventory.setItem(i, createItem(Material.PAPER,
                    colorize("<gradient:#44D7FF:#6A5CFF><bold>Anuncio #" + (i + 1) + "</bold></gradient>"),
                    lore, "send_configured", i));
        }

        inventory.setItem(46, createItem(Material.WRITABLE_BOOK,
                colorize("<gradient:#F6D365:#FDA085><bold>Mensaje personalizado</bold></gradient>"),
                List.of(colorize("<gray>Escribe tu propio anuncio en el chat.</gray>"),
                        colorize("<yellow>Se aceptan etiquetas RGB:</yellow>"),
                        colorize("<white><gradient:#44D7FF:#6A5CFF>texto con degradado</gradient></white>")),
                "custom", -1));
        inventory.setItem(49, createItem(Material.CLOCK,
                colorize("<aqua><bold>Envío automático</bold></aqua>"),
                List.of(colorize("<gray>Intervalo: <white>" + getConfig().getLong("settings.interval-seconds", 60L) + " segundos</white>"),
                        colorize("<gray>Modo: <white>" + getConfig().getString("settings.mode", "RANDOM") + "</white>"),
                        colorize("<gray>Estado: " + (getConfig().getBoolean("settings.enabled", true) ? "<green>Activado" : "<red>Desactivado") + "</gray>")),
                "info", -1));
        inventory.setItem(52, createItem(Material.BARRIER,
                colorize("<red><bold>Cerrar</bold></red>"),
                List.of(colorize("<gray>Cierra este menú.</gray>")), "close", -1));

        player.openInventory(inventory);
    }

    private ItemStack createItem(Material material, String name, List<String> lore, String action, int index) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(lore);
        if (action != null) {
            meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
            if (index >= 0) meta.getPersistentDataContainer().set(indexKey, PersistentDataType.INTEGER, index);
        }
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof SponsorMenuHolder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;
        ItemMeta meta = clicked.getItemMeta();
        String action = meta.getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
        if (action == null) return;

        switch (action) {
            case "send_configured" -> {
                Integer index = meta.getPersistentDataContainer().get(indexKey, PersistentDataType.INTEGER);
                List<String> messages = getConfig().getStringList("messages");
                if (index == null || index < 0 || index >= messages.size()) {
                    player.closeInventory();
                    player.sendMessage(colorize("<red>Ese anuncio ya no está disponible. Abre el menú nuevamente.</red>"));
                    return;
                }
                Bukkit.broadcastMessage(formatAnnouncement(messages.get(index)));
                player.sendMessage(colorize("<gradient:#5EE7DF:#B490CA>¡Anuncio enviado al servidor!</gradient>"));
                player.closeInventory();
            }
            case "custom" -> {
                awaitingCustomMessage.add(player.getUniqueId());
                player.closeInventory();
                player.sendMessage(colorize("<gradient:#F6D365:#FDA085><bold>MENSAJE PERSONALIZADO</bold></gradient>"));
                player.sendMessage(colorize("<gray>Escribe el mensaje que quieres enviar. Se admite RGB con</gray> <aqua><gradient:#44D7FF:#6A5CFF>etiquetas gradient</gradient></aqua><gray>.</gray>"));
                player.sendMessage(colorize("<dark_gray>Escribe \"cancelar\" para abortar.</dark_gray>"));
            }
            case "info" -> player.sendMessage(colorize("<gray>Usa <aqua>/sponsor reload</aqua> para recargar la configuración o <aqua>/sponsor toggle</aqua> para pausar los anuncios automáticos.</gray>"));
            case "close" -> player.closeInventory();
            default -> { }
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof SponsorMenuHolder) event.setCancelled(true);
    }

    @EventHandler
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        if (!awaitingCustomMessage.remove(uuid)) return;

        event.setCancelled(true);
        String message = event.getMessage().trim();
        Bukkit.getScheduler().runTask(this, () -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) return;
            if (message.equalsIgnoreCase("cancelar")) {
                player.sendMessage(colorize("<yellow>Envío personalizado cancelado.</yellow>"));
                return;
            }
            if (message.isBlank() || message.length() > 300) {
                player.sendMessage(colorize("<red>El mensaje no puede estar vacío y debe tener máximo 300 caracteres.</red>"));
                return;
            }
            String announcement = "                                  <gradient:#44D7FF:#6A5CFF><bold>ANUNCIO</bold></gradient>\n    <gray>" + message + "</gray>";
            Bukkit.broadcastMessage(formatAnnouncement(announcement));
            player.sendMessage(colorize("<gradient:#5EE7DF:#B490CA>¡Tu mensaje personalizado fue enviado!</gradient>"));
        });
    }

    /** Converts RGB gradient tags and basic color tags into Minecraft legacy codes. */
    static String colorize(String input) {
        if (input == null || input.isEmpty()) return "";
        String result = applyGradients(input);
        Matcher hexMatcher = HEX_TAG.matcher(result);
        StringBuffer hexBuffer = new StringBuffer();
        while (hexMatcher.find()) hexMatcher.appendReplacement(hexBuffer, Matcher.quoteReplacement(toLegacyHex(hexMatcher.group(1))));
        hexMatcher.appendTail(hexBuffer);
        result = hexBuffer.toString();

        Matcher formatMatcher = FORMAT_TAG.matcher(result);
        StringBuffer formatBuffer = new StringBuffer();
        while (formatMatcher.find()) {
            String closing = formatMatcher.group(1);
            String tag = formatMatcher.group(2).toLowerCase();
            String replacement = COLORS.get(tag);
            if (replacement == null) replacement = formatMatcher.group();
            else if (!closing.isEmpty() && !tag.equals("reset")) replacement = "§r";
            formatMatcher.appendReplacement(formatBuffer, Matcher.quoteReplacement(replacement));
        }
        formatMatcher.appendTail(formatBuffer);
        return formatBuffer.toString();
    }

    private static String applyGradients(String input) {
        Matcher matcher = GRADIENT.matcher(input);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            int start = Integer.parseInt(matcher.group(1).substring(1), 16);
            int end = Integer.parseInt(matcher.group(2).substring(1), 16);
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(gradientText(matcher.group(3), start, end)));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    private static String gradientText(String text, int start, int end) {
        int[] codePoints = text.codePoints().toArray();
        if (codePoints.length == 0) return "";
        StringBuilder output = new StringBuilder(text.length() * 14);
        for (int i = 0; i < codePoints.length; i++) {
            double ratio = codePoints.length == 1 ? 0.0 : (double) i / (codePoints.length - 1);
            int red = interpolate((start >> 16) & 0xFF, (end >> 16) & 0xFF, ratio);
            int green = interpolate((start >> 8) & 0xFF, (end >> 8) & 0xFF, ratio);
            int blue = interpolate(start & 0xFF, end & 0xFF, ratio);
            output.append(toLegacyHex((red << 16) | (green << 8) | blue));
            output.appendCodePoint(codePoints[i]);
        }
        return output.toString();
    }

    private static int interpolate(int from, int to, double ratio) {
        return (int) Math.round(from + (to - from) * ratio);
    }

    private static String toLegacyHex(String hex) {
        return toLegacyHex(Integer.parseInt(hex.substring(1), 16));
    }

    private static String toLegacyHex(int rgb) {
        String hex = String.format("%06X", rgb & 0xFFFFFF);
        StringBuilder legacy = new StringBuilder("§x");
        for (int i = 0; i < hex.length(); i++) legacy.append('§').append(hex.charAt(i));
        return legacy.toString();
    }

    private static final class SponsorMenuHolder implements InventoryHolder {
        private Inventory inventory;
        @Override public Inventory getInventory() { return inventory; }
    }
}