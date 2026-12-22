package studio.velnora.specialpvp;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** Automatic RGB chat announcements for Bukkit/Spigot/Paper 1.21.4. */
public final class SpecialPvPPlugin extends JavaPlugin implements CommandExecutor {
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
    private BukkitTask broadcastTask;
    private int lastMessageIndex = -1;
    private int sequentialIndex = 0;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (getCommand("broadcast") != null) getCommand("broadcast").setExecutor(this);
        scheduleBroadcasts();
        getLogger().info("SpecialPvP AutoBroadcast enabled.");
    }

    @Override
    public void onDisable() { cancelBroadcastTask(); }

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
        return colorize(getConfig().getString("settings.prefix", "") + messages.get(index));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("specialpvp.admin")) {
            sender.sendMessage(colorize("<red>No tienes permiso para usar este comando.</red>"));
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(colorize("<gradient:#44D7FF:#6A5CFF>SpecialPvP</gradient> <gray>Uso:</gray> <aqua>/broadcast reload</aqua><gray>,</gray> <aqua>/broadcast test</aqua><gray>,</gray> <aqua>/broadcast toggle</aqua>"));
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "reload" -> {
                reloadConfig(); lastMessageIndex = -1; sequentialIndex = 0; scheduleBroadcasts();
                sender.sendMessage(colorize("<gradient:#5EE7DF:#B490CA>Configuración de anuncios recargada correctamente.</gradient>"));
            }
            case "test" -> {
                String message = getNextFormattedMessage();
                sender.sendMessage(message == null
                        ? colorize("<red>No hay mensajes configurados en config.yml.</red>") : message);
            }
            case "toggle" -> {
                boolean enabled = !getConfig().getBoolean("settings.enabled", true);
                getConfig().set("settings.enabled", enabled); saveConfig(); scheduleBroadcasts();
                sender.sendMessage(colorize(enabled
                        ? "<gradient:#56CCF2:#2F80ED>Los anuncios automáticos están activados.</gradient>"
                        : "<gradient:#F7971E:#FFD200>Los anuncios automáticos están desactivados.</gradient>"));
            }
            default -> sender.sendMessage(colorize("<gray>Uso:</gray> <aqua>/broadcast reload</aqua><gray>,</gray> <aqua>/broadcast test</aqua><gray>,</gray> <aqua>/broadcast toggle</aqua>"));
        }
        return true;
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
}