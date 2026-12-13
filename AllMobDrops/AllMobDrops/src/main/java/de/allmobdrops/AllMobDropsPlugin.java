package de.allmobdrops;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Goat;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PiglinBarterEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * AllMobDrops: Sammle die Drops eines vorgegebenen Mobs. Sind alle da,
 * kommt der naechste Mob dran. Andere Item-Quellen (Kisten, Handel, ...) sind gesperrt.
 */
public final class AllMobDropsPlugin extends JavaPlugin implements Listener, TabExecutor {

    /** Ein benoetigter Drop. Mehrere Varianten ("A|B") = eine davon reicht. */
    private record Req(List<Material> options) {
        boolean met(Set<Material> got) {
            for (Material m : options) {
                if (got.contains(m)) return true;
            }
            return false;
        }

        Component name() {
            Component c = Component.empty();
            for (int i = 0; i < options.size(); i++) {
                if (i > 0) c = c.append(Component.text(" / "));
                c = c.append(Component.translatable(options.get(i).translationKey()));
            }
            return c;
        }
    }

    private record Stage(String mob, List<Req> reqs) {}

    private final List<Stage> stages = new ArrayList<>();
    private final Map<String, Integer> stageIndex = new HashMap<>();
    private final Map<String, Set<Material>> got = new HashMap<>();
    private int current = 0;
    private boolean running = false;
    private BossBar bar;
    private File dataFile;

    // ------------------------------------------------------------------ Start/Stop

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "stages.yml").exists()) {
            saveResource("stages.yml", false);
        }
        dataFile = new File(getDataFolder(), "data.yml");

        bar = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
        loadStages();
        loadData();

        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("amd")).setExecutor(this);

        for (Player p : Bukkit.getOnlinePlayers()) p.showBossBar(bar);
        updateBar();
        getLogger().info("Version 1.1 - " + stages.size() + " Stufen geladen.");
    }

    @Override
    public void onDisable() {
        saveData();
        if (bar != null) {
            for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
        }
    }

    // ------------------------------------------------------------------ Laden/Speichern

    private void loadStages() {
        stages.clear();
        stageIndex.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "stages.yml"));
        for (Map<?, ?> entry : y.getMapList("stages")) {
            Object mobObj = entry.get("mob");
            if (mobObj == null) continue;
            String mob = mobObj.toString().toLowerCase(Locale.ROOT).replace("minecraft:", "").trim();

            NamespacedKey key;
            try {
                key = NamespacedKey.minecraft(mob);
            } catch (IllegalArgumentException ex) {
                getLogger().warning("Ungueltiger Mob-Name: " + mob);
                continue;
            }
            if (Registry.ENTITY_TYPE.get(key) == null) {
                getLogger().warning("Unbekannter Mob (in dieser Version?): " + mob + " - Stufe uebersprungen.");
                continue;
            }
            if (stageIndex.containsKey(mob)) {
                getLogger().warning("Mob doppelt in stages.yml: " + mob + " - zweiter Eintrag ignoriert.");
                continue;
            }

            List<Req> reqs = new ArrayList<>();
            if (entry.get("drops") instanceof List<?> list) {
                for (Object o : list) {
                    List<Material> opts = new ArrayList<>();
                    for (String part : String.valueOf(o).split("\\|")) {
                        Material mat = Material.matchMaterial(part.trim());
                        if (mat == null) {
                            getLogger().warning("Unbekanntes Item bei " + mob + ": " + part.trim() + " - ignoriert.");
                        } else {
                            opts.add(mat);
                        }
                    }
                    if (!opts.isEmpty()) reqs.add(new Req(opts));
                }
            }
            if (reqs.isEmpty()) continue;

            stageIndex.put(mob, stages.size());
            stages.add(new Stage(mob, reqs));
        }
    }

    private void loadData() {
        got.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        current = y.getInt("current", 0);
        running = y.getBoolean("running", false);
        ConfigurationSection sec = y.getConfigurationSection("collected");
        if (sec != null) {
            for (String mob : sec.getKeys(false)) {
                Set<Material> set = new HashSet<>();
                for (String s : sec.getStringList(mob)) {
                    Material m = Material.matchMaterial(s);
                    if (m != null) set.add(m);
                }
                got.put(mob, set);
            }
        }
        current = Math.max(0, Math.min(current, stages.size()));
        advance(false);
    }

    private void saveData() {
        if (dataFile == null) return;
        YamlConfiguration y = new YamlConfiguration();
        y.set("current", current);
        y.set("running", running);
        for (Map.Entry<String, Set<Material>> e : got.entrySet()) {
            List<String> names = new ArrayList<>();
            for (Material m : e.getValue()) names.add(m.name());
            y.set("collected." + e.getKey(), names);
        }
        try {
            y.save(dataFile);
        } catch (IOException ex) {
            getLogger().warning("Konnte data.yml nicht speichern: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ Fortschritt

    private boolean stageComplete(Stage s) {
        Set<Material> g = got.getOrDefault(s.mob(), Set.of());
        for (Req r : s.reqs()) {
            if (!r.met(g)) return false;
        }
        return true;
    }

    /** Geht zur naechsten Stufe, solange die aktuelle komplett ist. */
    private void advance(boolean announce) {
        while (current < stages.size() && stageComplete(stages.get(current))) {
            Stage done = stages.get(current);
            current++;
            if (!announce) continue;
            Bukkit.broadcast(Component.text("Alle Drops von ", NamedTextColor.GREEN)
                    .append(mobName(done.mob()))
                    .append(Component.text(" gesammelt!", NamedTextColor.GREEN)));
            if (current < stages.size()) {
                Bukkit.broadcast(Component.text("Nächster Mob: ", NamedTextColor.GOLD)
                        .append(mobName(stages.get(current).mob()).color(NamedTextColor.YELLOW)));
            } else {
                Bukkit.broadcast(Component.text("CHALLENGE GESCHAFFT! Alle Mob-Drops sind gesammelt.",
                        NamedTextColor.GOLD));
            }
        }
    }

    private static Component mobName(String mob) {
        return Component.translatable("entity.minecraft." + mob);
    }

    private void updateBar() {
        if (bar == null) return;
        if (stages.isEmpty()) {
            bar.name(Component.text("Keine Stufen geladen - stages.yml prüfen", NamedTextColor.RED));
            bar.progress(1f);
            return;
        }
        if (current >= stages.size()) {
            bar.name(Component.text("Challenge geschafft!", NamedTextColor.GREEN));
            bar.progress(1f);
            return;
        }
        if (!running && current == 0 && got.isEmpty()) {
            bar.name(Component.text("AllMobDrops - mit /amd start loslegen", NamedTextColor.GRAY));
            bar.progress(0f);
            return;
        }
        Stage st = stages.get(current);
        Set<Material> g = got.getOrDefault(st.mob(), Set.of());
        int done = 0;
        for (Req r : st.reqs()) {
            if (r.met(g)) done++;
        }
        Component title = Component.text(running ? "" : "[pausiert] ", NamedTextColor.GRAY)
                .append(Component.text("Stufe " + (current + 1) + "/" + stages.size() + ": ", NamedTextColor.GOLD))
                .append(mobName(st.mob()).color(NamedTextColor.YELLOW))
                .append(Component.text("  " + done + "/" + st.reqs().size() + " Drops", NamedTextColor.WHITE));
        bar.name(title);
        bar.progress(Math.min(1f, (float) done / st.reqs().size()));
    }

    private boolean rule(String key, boolean def) {
        return getConfig().getBoolean("rules." + key, def);
    }

    /** Challenge laeuft und die Regel ist an. */
    private boolean active(String key, boolean def) {
        return running && rule(key, def);
    }

    private boolean active(String key) {
        return active(key, true);
    }

    private static void deny(Player p, String text) {
        p.sendActionBar(Component.text(text, NamedTextColor.RED));
    }

    private static boolean holds(Player p, Material... mats) {
        Material main = p.getInventory().getItemInMainHand().getType();
        Material off = p.getInventory().getItemInOffHand().getType();
        for (Material m : mats) {
            if (main == m || off == m) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ Events: Drops zaehlen

    private boolean playerNearby(LivingEntity e) {
        if (e.getKiller() != null) return true;
        for (Player p : e.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(e.getLocation()) < 64.0 * 64.0) return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent e) {
        if (!running) return;
        LivingEntity dead = e.getEntity();
        if (dead instanceof Player) return;

        String mob = dead.getType().getKey().getKey();
        Integer idx = stageIndex.get(mob);
        if (idx == null || idx < current) return; // nicht Teil der Challenge oder schon erledigt
        if (!playerNearby(dead)) return;
        if (rule("debug", false)) {
            List<String> names = new ArrayList<>();
            for (ItemStack d : e.getDrops()) names.add(d.getType().name());
            getLogger().info("[debug] " + mob + " gestorben (Stufe " + (idx + 1) + ", aktuell " + (current + 1)
                    + "), Drops: " + names);
        }

        if (idx > current) {
            // Mob ist noch nicht dran
            if (rule("block-future-mob-drops", true) && !e.getDrops().isEmpty()) {
                e.getDrops().clear();
                Player killer = dead.getKiller();
                if (killer != null) {
                    killer.sendActionBar(Component.text("Dieser Mob ist noch nicht dran - keine Drops.",
                            NamedTextColor.RED));
                }
            }
            return;
        }

        Stage st = stages.get(idx);
        Set<Material> g = got.computeIfAbsent(mob, k -> new HashSet<>());
        List<Material> found = new ArrayList<>();
        for (ItemStack drop : e.getDrops()) {
            Material type = drop.getType();
            for (Req r : st.reqs()) {
                if (r.options().contains(type) && !r.met(g)) {
                    g.add(type);
                    found.add(type);
                }
            }
        }
        if (found.isEmpty()) return;

        // Erst den Stand sichern, dann Meldungen - so geht der Fortschritt auch bei einem Meldungsfehler nicht verloren.
        saveData();
        for (Material m : found) {
            try {
                Bukkit.broadcast(Component.text("+ ", NamedTextColor.GREEN)
                        .append(Component.translatable(m.translationKey()))
                        .append(Component.text(" von ", NamedTextColor.GRAY))
                        .append(mobName(mob)));
            } catch (Throwable t) {
                getLogger().warning("Meldung fehlgeschlagen: " + t);
            }
        }
        try {
            advance(true);
        } catch (Throwable t) {
            getLogger().warning("Stufenwechsel-Meldung fehlgeschlagen: " + t);
        }
        saveData();
        updateBar();
    }

    // ------------------------------------------------------------------ Events: andere Quellen sperren

    @EventHandler(ignoreCancelled = true)
    public void onLoot(LootGenerateEvent e) {
        if (!running || !rule("block-chest-loot", true)) return;
        e.setLoot(new ArrayList<>());
    }

    @EventHandler(ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (!running || !rule("block-fishing", true)) return;
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH) return;
        if (e.getCaught() != null) e.getCaught().remove();
        e.setExpToDrop(0);
        e.setCancelled(true);
        e.getPlayer().sendActionBar(Component.text("Angeln gibt hier nichts.", NamedTextColor.RED));
    }

    @EventHandler(ignoreCancelled = true)
    public void onOpenInventory(InventoryOpenEvent e) {
        if (!running || !rule("block-trades", true)) return;
        if (e.getInventory().getType() == InventoryType.MERCHANT) {
            e.setCancelled(true);
            e.getPlayer().sendActionBar(Component.text("Handeln ist in dieser Challenge gesperrt.",
                    NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onBarter(PiglinBarterEvent e) {
        if (!running || !rule("block-bartering", true)) return;
        e.getOutcome().clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockDrop(BlockDropItemEvent e) {
        if (!active("block-mining-drops", true)) return;
        // Kisten, Faesser usw.: Inhalt bleibt erhalten, sonst wuerden gelagerte Items verschwinden
        if (e.getBlockState() instanceof InventoryHolder) return;
        e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShear(PlayerShearEntityEvent e) {
        if (!active("block-shearing", true)) return;
        e.setCancelled(true);
        deny(e.getPlayer(), "Scheren ist in dieser Challenge gesperrt.");
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (!active("block-milking", true)) return;
        Entity target = e.getRightClicked();
        if (!(target instanceof Cow) && !(target instanceof Goat)) return;
        if (holds(e.getPlayer(), Material.BUCKET, Material.BOWL)) {
            e.setCancelled(true);
            deny(e.getPlayer(), "Melken und Pilzsuppe sind in dieser Challenge gesperrt.");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (!running || e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        Material block = e.getClickedBlock().getType();
        Player p = e.getPlayer();

        if (rule("block-beehives", true)
                && (block == Material.BEEHIVE || block == Material.BEE_NEST)
                && holds(p, Material.GLASS_BOTTLE, Material.SHEARS)) {
            e.setCancelled(true);
            deny(p, "Honig und Waben sind in dieser Challenge gesperrt.");
            return;
        }
        if (rule("block-archaeology", true)) {
            boolean brushing = (block == Material.SUSPICIOUS_SAND || block == Material.SUSPICIOUS_GRAVEL)
                    && holds(p, Material.BRUSH);
            if (brushing || block == Material.VAULT) {
                e.setCancelled(true);
                deny(p, "Diese Belohnung ist in dieser Challenge gesperrt.");
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHarvest(PlayerHarvestBlockEvent e) {
        if (!active("block-harvesting", true)) return;
        e.setCancelled(true);
        deny(e.getPlayer(), "Ernten ist in dieser Challenge gesperrt.");
    }

    /** Hennen-Eier und aehnliche Item-Drops von Lebewesen (kein Mob-Tod). */
    @EventHandler(ignoreCancelled = true)
    public void onEntityDrop(EntityDropItemEvent e) {
        if (!active("block-entity-item-drops", true)) return;
        if (e.getEntity() instanceof Player) return;
        e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (active("block-explosion-drops", true)) e.setYield(0f);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (active("block-explosion-drops", true)) e.setYield(0f);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeaves(LeavesDecayEvent e) {
        if (active("block-leaf-decay", true)) e.setCancelled(true);
    }

    /** Fliessendes Wasser/Lava zerstoert keine Pflanzen, Fackeln usw. mehr (die wuerden Items droppen). */
    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        if (!active("block-flow-drops", true)) return;
        Material to = e.getToBlock().getType();
        if (to.isAir() || to == Material.WATER || to == Material.LAVA) return;
        e.setCancelled(true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().showBossBar(bar);
    }

    // ------------------------------------------------------------------ Befehle

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);

        boolean publicCmd = sub.equals("status") || sub.equals("list");
        if (!publicCmd && !sender.hasPermission("allmobdrops.admin")) {
            sender.sendMessage(Component.text("Dafür brauchst du Operator-Rechte.", NamedTextColor.RED));
            return true;
        }

        switch (sub) {
            case "status" -> status(sender);
            case "list" -> list(sender);
            case "start" -> {
                running = true;
                saveData();
                updateBar();
                Bukkit.broadcast(Component.text("AllMobDrops gestartet!", NamedTextColor.GOLD));
                status(sender);
            }
            case "stop" -> {
                running = false;
                saveData();
                updateBar();
                Bukkit.broadcast(Component.text("AllMobDrops pausiert.", NamedTextColor.GRAY));
            }
            case "skip" -> {
                if (current >= stages.size()) {
                    sender.sendMessage(Component.text("Es gibt keine offene Stufe mehr.", NamedTextColor.GRAY));
                    break;
                }
                Stage st = stages.get(current);
                Set<Material> g = got.computeIfAbsent(st.mob(), k -> new HashSet<>());
                for (Req r : st.reqs()) {
                    if (!r.met(g)) g.add(r.options().get(0));
                }
                advance(true);
                saveData();
                updateBar();
            }
            case "reset" -> {
                if (args.length < 2 || !args[1].equalsIgnoreCase("confirm")) {
                    sender.sendMessage(Component.text("Das löscht den ganzen Fortschritt! Zum Bestätigen: /amd reset confirm",
                            NamedTextColor.RED));
                    break;
                }
                got.clear();
                current = 0;
                running = false;
                saveData();
                updateBar();
                sender.sendMessage(Component.text("Fortschritt zurückgesetzt.", NamedTextColor.YELLOW));
            }
            case "reload" -> {
                reloadConfig();
                loadStages();
                current = Math.max(0, Math.min(current, stages.size()));
                advance(false);
                saveData();
                updateBar();
                sender.sendMessage(Component.text(stages.size() + " Stufen neu geladen.", NamedTextColor.YELLOW));
            }
            default -> sender.sendMessage(Component.text("/amd <status|list|start|stop|skip|reset confirm|reload>",
                    NamedTextColor.GRAY));
        }
        return true;
    }

    private void status(CommandSender sender) {
        if (stages.isEmpty()) {
            sender.sendMessage(Component.text("Keine Stufen geladen - stages.yml prüfen.", NamedTextColor.RED));
            return;
        }
        if (current >= stages.size()) {
            sender.sendMessage(Component.text("Challenge geschafft! Alle Stufen sind erledigt.", NamedTextColor.GREEN));
            return;
        }
        Stage st = stages.get(current);
        Set<Material> g = got.getOrDefault(st.mob(), Set.of());

        Component missing = Component.empty();
        boolean first = true;
        for (Req r : st.reqs()) {
            if (r.met(g)) continue;
            if (!first) missing = missing.append(Component.text(", ", NamedTextColor.GRAY));
            missing = missing.append(r.name().color(NamedTextColor.WHITE));
            first = false;
        }

        sender.sendMessage(Component.text("Stufe " + (current + 1) + "/" + stages.size() + ": ", NamedTextColor.GOLD)
                .append(mobName(st.mob()).color(NamedTextColor.YELLOW))
                .append(Component.text(running ? "" : "  (pausiert)", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("Fehlt noch: ", NamedTextColor.GRAY).append(missing));
    }

    private void list(CommandSender sender) {
        Component line = Component.empty();
        for (int i = 0; i < stages.size(); i++) {
            NamedTextColor color = i < current ? NamedTextColor.GREEN
                    : i == current ? NamedTextColor.YELLOW : NamedTextColor.DARK_GRAY;
            if (i > 0) line = line.append(Component.text(", ", NamedTextColor.GRAY));
            line = line.append(mobName(stages.get(i).mob()).color(color));
        }
        sender.sendMessage(Component.text("Reihenfolge (grün = erledigt, gelb = aktuell):", NamedTextColor.GOLD));
        sender.sendMessage(line);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return Stream.of("status", "list", "start", "stop", "skip", "reset", "reload")
                    .filter(s -> s.startsWith(prefix))
                    .toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("reset")) return List.of("confirm");
        return List.of();
    }
}
