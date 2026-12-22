package me.shop;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.bukkit.*;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

public class ShopPlugin extends JavaPlugin implements Listener {
    private File dataFile;
    private YamlConfiguration data;

    /** One open menu: its inventory and what each slot does. */
    private static final class Menu implements InventoryHolder {
        Inventory inv;
        final Map<Integer, Runnable> clicks = new HashMap<>();
        public Inventory getInventory() { return inv; }
    }

    private record Product(Material icon, String name, String color, double price, boolean shards) {}

    @Override public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (cmd.getName().equals("shop")) {
            if (a.length == 1 && a[0].equalsIgnoreCase("reload") && s.hasPermission("shop.admin")) {
                reloadConfig();
                s.sendMessage("§aShop reloaded.");
            } else if (s instanceof Player p) main(p);
        } else if (cmd.getName().equals("tags")) {
            if (s instanceof Player p) tags(p);
        } else if (a.length == 3 && a[0].equalsIgnoreCase("give") && s.hasPermission("shop.admin")) {
            Player t = Bukkit.getPlayerExact(a[1]);
            try {
                long n = Long.parseLong(a[2]);
                if (t == null) s.sendMessage("§cThat player isn't online.");
                else {
                    setShards(t, Math.max(0, shards(t) + n));
                    s.sendMessage("§a" + t.getName() + " now has " + shards(t) + " Shards.");
                }
            } catch (NumberFormatException e) { s.sendMessage("§cThat isn't a whole number."); }
        } else if (s instanceof Player p) p.sendMessage("§dShards: §f" + shards(p));
        return true;
    }

    // ---------- data ----------
    private String key(Player p, String k) { return p.getUniqueId() + "." + k; }
    private long shards(Player p) { return data.getLong(key(p, "shards")); }
    private void setShards(Player p, long n) { data.set(key(p, "shards"), n); save(); }
    private void save() {
        try { data.save(dataFile); } catch (IOException e) { getLogger().severe("Could not save data.yml: " + e.getMessage()); }
    }

    // ---------- money (Vault) ----------
    private boolean takeMoney(Player p, double cost) {
        try {
            Class<?> eco = Class.forName("net.milkbowl.vault.economy.Economy");
            var reg = getServer().getServicesManager().getRegistration(eco);
            if (reg == null) { p.sendMessage("§cNo economy plugin found."); return false; }
            Object res = eco.getMethod("withdrawPlayer", OfflinePlayer.class, double.class).invoke(reg.getProvider(), p, cost);
            boolean ok = (boolean) res.getClass().getMethod("transactionSuccess").invoke(res);
            if (!ok) p.sendMessage("§cYou can't afford that.");
            return ok;
        } catch (ReflectiveOperationException e) {
            p.sendMessage("§cVault is not installed.");
            return false;
        }
    }

    private boolean takeShards(Player p, double cost) {
        long c = (long) Math.ceil(cost);
        if (shards(p) < c) { p.sendMessage("§cNot enough Shards."); return false; }
        setShards(p, shards(p) - c);
        return true;
    }

    // ---------- menu helpers ----------
    private Menu menu(int rows, String title) {
        Menu m = new Menu();
        m.inv = Bukkit.createInventory(m, rows * 9, title);
        return m;
    }

    private void put(Menu m, int slot, ItemStack it, Runnable click) {
        m.inv.setItem(slot, it);
        if (click != null) m.clicks.put(slot, click);
    }

    private ItemStack named(ItemStack it, String name, String... lore) {
        ItemMeta meta = it.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(Arrays.asList(lore));
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        it.setItemMeta(meta);
        return it;
    }

    private ItemStack info(Material mat, String color, String title, String tag, String[] body, String action) {
        List<String> lore = new ArrayList<>(List.of("§7[" + tag + "]", "", color + "Information"));
        for (String line : body) lore.add(line.isEmpty() ? "" : color + "¦ §f" + line);
        lore.add("");
        lore.add("§e▷ §e§l§nCLICK§e " + action);
        return named(new ItemStack(mat), color + "§l" + title, lore.toArray(String[]::new));
    }

    private static String pretty(String id) {
        StringBuilder b = new StringBuilder();
        for (String w : id.toLowerCase().split("_")) b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1)).append(' ');
        return b.toString().trim();
    }

    private static String money(double d) { return d == Math.floor(d) ? String.format("%,d", (long) d) : String.format("%,.2f", d); }

    // ---------- main shop ----------
    private void main(Player p) {
        Menu m = menu(5, "Shop");
        category(m, p, 10, "food", "Food", "§6", Material.COOKED_BEEF);
        category(m, p, 12, "blocks", "Blocks", "§a", Material.GRASS_BLOCK);
        category(m, p, 14, "redstone", "Redstone", "§c", Material.REDSTONE);
        category(m, p, 16, "gear", "Gear", "§9", Material.TOTEM_OF_UNDYING);
        category(m, p, 20, "mobdrops", "Mob Drops", "§5", Material.BONE);
        category(m, p, 22, "farming", "Farming", "§e", Material.WHEAT);
        category(m, p, 24, "decoration", "Decoration", "§d", Material.LANTERN);
        put(m, 30, info(Material.NAME_TAG, "§b", "TAGS", "shop",
                new String[]{"Click here, to buy tags", "shown behind your name", "", "Equip ▷ §b/tags"}, "To Open"), () -> tags(p));
        put(m, 32, info(Material.AMETHYST_SHARD, "§5", "SHARD SHOP", "shop",
                new String[]{"Click here, to open", "the §5§lSHARD SHOP"}, "To Open"), () -> shardShop(p));
        p.openInventory(m.inv);
    }

    private void category(Menu m, Player p, int slot, String id, String name, String color, Material icon) {
        String up = name.toUpperCase();
        put(m, slot, info(icon, color, up, "shop",
                new String[]{"Click here, to open", "the " + color + "§l" + up + "§f shop", "",
                        "Currency ▷ " + color + "Money", "Items ▷ " + color + items(id).size()}, "To Open"),
                () -> open(p, id, name, color, 0));
    }

    private List<Material> items(String id) {
        List<Material> list = new ArrayList<>();
        for (String s : getConfig().getStringList("categories." + id)) {
            Material mat = Material.matchMaterial(s);
            if (mat != null) list.add(mat);
        }
        return list;
    }

    private void open(Player p, String id, String name, String color, int page) {
        List<Material> list = items(id);
        boolean paged = list.size() > 21;
        int pages = paged ? (list.size() + 44) / 45 : 1;
        String title = "Shop ¦ " + (id.equals("mobdrops") ? "Mobdrops" : name);
        Menu m = menu(paged ? 6 : 5, paged ? title + " (" + (page + 1) + "/" + pages + ")" : title);
        int start = page * 45, end = paged ? Math.min(start + 45, list.size()) : list.size();
        for (int i = start; i < end; i++) {
            Material mat = list.get(i);
            int slot = i - start;
            if (!paged) slot = 10 + (i / 7) * 9 + i % 7 + (id.equals("food") && i >= 14 ? 2 : 0);
            Product pr = new Product(mat, pretty(mat.name()), color, getConfig().getDouble("prices." + mat.name(), 100), false);
            put(m, slot, productIcon(pr, 1), () -> amount(p, pr, 1, () -> open(p, id, name, color, page)));
        }
        put(m, paged ? 49 : 40, info(Material.RED_CANDLE, "§c", "BACK", "shop",
                new String[]{"Click here, to go back", "to the main shop", "", "To ▷ §cMain Shop"}, "To Go Back"), () -> main(p));
        if (paged) {
            String pg = (page + 1) + "/" + pages;
            put(m, 45, info(Material.RED_CANDLE, "§c", "PREVIOUS PAGE", "shop",
                    new String[]{"Go back to the previous", "page of shop items", "", "Page ▷ §c" + pg}, "To Go Back"),
                    page > 0 ? () -> open(p, id, name, color, page - 1) : null);
            put(m, 53, info(Material.LIME_CANDLE, "§a", "NEXT PAGE", "shop",
                    new String[]{"Go forward to the next", "page of shop items", "", "Page ▷ §a" + pg}, "To Continue"),
                    page < pages - 1 ? () -> open(p, id, name, color, page + 1) : null);
        }
        p.openInventory(m.inv);
    }

    // ---------- buying ----------
    private ItemStack productIcon(Product pr, int n) {
        String c = pr.color();
        String cost = pr.shards() ? money(pr.price() * n) + " Shards" : "$" + money(pr.price() * n);
        ItemStack it = info(pr.icon(), c, pr.name().toUpperCase(), "shop",
                new String[]{"Click here, to buy this", "and pick the amount", "", "Price ▷ " + c + cost, "Amount ▷ " + c + n + "x"}, "To Buy");
        enchant(it);
        return it;
    }

    private void amount(Player p, Product pr, int n, Runnable back) {
        Menu m = menu(3, "Shop ¦ Amount");
        int max = pr.shards() ? 64 : 2304;
        int[] steps = {-64, -10, -1, 1, 10, 64};
        int[] slots = {10, 11, 12, 14, 15, 16};
        for (int i = 0; i < steps.length; i++) {
            int step = steps[i];
            Material pane = step < 0 ? Material.RED_STAINED_GLASS_PANE : Material.LIME_STAINED_GLASS_PANE;
            put(m, slots[i], named(new ItemStack(pane), (step < 0 ? "§c" : "§a+") + step),
                    () -> amount(p, pr, Math.max(1, Math.min(max, n + step)), back));
        }
        ItemStack shown = productIcon(pr, n);
        shown.setAmount(Math.min(n, shown.getMaxStackSize()));
        put(m, 13, shown, null);
        put(m, 18, named(new ItemStack(Material.RED_CANDLE), "§c§lBACK"), back);
        put(m, 22, named(new ItemStack(Material.LIME_CANDLE), "§a§lCONFIRM"), () -> buy(p, pr, n));
        p.openInventory(m.inv);
    }

    private void buy(Player p, Product pr, int n) {
        ItemStack item = new ItemStack(pr.icon());
        enchant(item);
        give(p, item, n, () -> pr.shards() ? takeShards(p, pr.price() * n) : takeMoney(p, pr.price() * n));
    }

    private void give(Player p, ItemStack item, int n, BooleanSupplier pay) {
        int max = item.getMaxStackSize(), room = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) {
            if (s == null || s.getType().isAir()) room += max;
            else if (s.isSimilar(item)) room += Math.max(0, max - s.getAmount());
        }
        if (room < n) { p.sendMessage("§cNot enough inventory space."); return; }
        if (!pay.getAsBoolean()) return;
        for (int left = n; left > 0; left -= max) {
            ItemStack stack = item.clone();
            stack.setAmount(Math.min(left, max));
            p.getInventory().addItem(stack);
        }
        p.sendMessage("§aPurchased " + n + "x " + pretty(item.getType().name()) + ".");
    }

    /** Max enchants for the diamond gear. */
    private void enchant(ItemStack it) {
        String t = it.getType().name();
        if (!t.startsWith("DIAMOND_")) return;
        Map<Enchantment, Integer> e = new HashMap<>(Map.of(Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        if (t.endsWith("SWORD")) {
            e.put(Enchantment.SHARPNESS, 5); e.put(Enchantment.LOOTING, 3);
            e.put(Enchantment.SWEEPING_EDGE, 3); e.put(Enchantment.FIRE_ASPECT, 2);
        } else if (t.endsWith("PICKAXE") || t.endsWith("AXE")) {
            e.put(Enchantment.EFFICIENCY, 5); e.put(Enchantment.FORTUNE, 3);
            if (t.equals("DIAMOND_AXE")) e.put(Enchantment.SHARPNESS, 5);
        } else {
            e.put(Enchantment.PROTECTION, 4);
            if (t.endsWith("HELMET")) { e.put(Enchantment.RESPIRATION, 3); e.put(Enchantment.AQUA_AFFINITY, 1); }
            if (t.endsWith("LEGGINGS")) e.put(Enchantment.SWIFT_SNEAK, 3);
            if (t.endsWith("BOOTS")) { e.put(Enchantment.FEATHER_FALLING, 4); e.put(Enchantment.DEPTH_STRIDER, 3); e.put(Enchantment.SOUL_SPEED, 3); }
        }
        it.addUnsafeEnchantments(e);
    }

    // ---------- shard shop ----------
    private ItemStack shardButton(Material icon, String color, String title, String... body) {
        return info(icon, color, title, "shards", body, "to View");
    }

    private void shardShop(Player p) {
        Menu m = menu(3, "Shard Shop");
        put(m, 11, shardButton(Material.SPAWNER, "§c", "SPAWNERS", "Browse this shop to", "purchase mob spawners."), () -> spawners(p));
        put(m, 13, shardButton(Material.DIAMOND_PICKAXE, "§b", "TOOLS", "Browse this shop to", "purchase custom tools.", "", "Items Owned: §b0/5"),
                () -> p.sendMessage("§bCustom tools are coming soon."));
        put(m, 15, shardButton(Material.TRIAL_KEY, "§9", "KEYS", "Browse this shop to", "purchase crate keys.", "",
                "Items Owned: §9" + data.getInt(key(p, "keys")) + "/15", "Feature Access: §9/crates"), () -> keys(p));
        put(m, 22, named(new ItemStack(Material.RED_CANDLE), "§c§lBACK"), () -> main(p));
        p.openInventory(m.inv);
    }

    private void spawners(Player p) {
        Menu m = menu(3, "Shards ¦ Spawners");
        ConfigurationSection sec = getConfig().getConfigurationSection("spawners");
        int slot = 0;
        if (sec != null) for (String id : sec.getKeys(false)) {
            if (slot >= 18) break;
            EntityType type;
            try { type = EntityType.valueOf(id); } catch (IllegalArgumentException ex) { continue; }
            double price = sec.getDouble(id);
            ItemStack item = new ItemStack(Material.SPAWNER);
            BlockStateMeta meta = (BlockStateMeta) item.getItemMeta();
            CreatureSpawner cs = (CreatureSpawner) meta.getBlockState();
            cs.setSpawnedType(type);
            meta.setBlockState(cs);
            meta.setDisplayName("§c" + pretty(id) + " Spawner");
            item.setItemMeta(meta);
            put(m, slot++, info(Material.SPAWNER, "§c", pretty(id).toUpperCase() + " SPAWNER", "shards",
                    new String[]{"Price ▷ §c" + money(price) + " Shards"}, "to Buy"),
                    () -> give(p, item, 1, () -> takeShards(p, price)));
        }
        put(m, 22, named(new ItemStack(Material.RED_CANDLE), "§c§lBACK"), () -> shardShop(p));
        p.openInventory(m.inv);
    }

    private void keys(Player p) {
        Menu m = menu(3, "Shards ¦ Keys");
        ConfigurationSection sec = getConfig().getConfigurationSection("keys");
        int slot = 0;
        if (sec != null) for (String id : sec.getKeys(false)) {
            if (slot >= 18) break;
            String name = sec.getString(id + ".name", id), command = sec.getString(id + ".command", "");
            double price = sec.getDouble(id + ".price");
            put(m, slot++, info(Material.TRIPWIRE_HOOK, "§9", name, "shards",
                    new String[]{"Price ▷ §9" + money(price) + " Shards"}, "to Buy"), () -> {
                int owned = data.getInt(key(p, "keys"));
                if (owned >= 15) { p.sendMessage("§cYou've reached the key limit."); return; }
                if (command.isBlank() || !takeShards(p, price)) return;
                if (Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("%player%", p.getName()))) {
                    data.set(key(p, "keys"), owned + 1);
                    save();
                } else {
                    setShards(p, shards(p) + (long) Math.ceil(price));
                    p.sendMessage("§cThat key isn't set up. Shards refunded.");
                }
            });
        }
        put(m, 22, named(new ItemStack(Material.RED_CANDLE), "§c§lBACK"), () -> shardShop(p));
        p.openInventory(m.inv);
    }

    // ---------- tags ----------
    private void tags(Player p) {
        Menu m = menu(3, "Shop ¦ Tags");
        ConfigurationSection sec = getConfig().getConfigurationSection("tags");
        int slot = 0;
        if (sec != null) for (String id : sec.getKeys(false)) {
            if (slot >= 18) break;
            String tag = ChatColor.translateAlternateColorCodes('&', sec.getString(id + ".name", id));
            double price = sec.getDouble(id + ".price");
            boolean owned = data.getStringList(key(p, "tags")).contains(id);
            put(m, slot++, named(new ItemStack(Material.NAME_TAG), tag,
                    owned ? "§aOwned. Click to equip." : "§fPrice ▷ §b$" + money(price)), () -> {
                if (!owned) {
                    if (!takeMoney(p, price)) return;
                    List<String> list = data.getStringList(key(p, "tags"));
                    list.add(id);
                    data.set(key(p, "tags"), list);
                }
                data.set(key(p, "tag"), id);
                save();
                applyTag(p);
                tags(p);
            });
        }
        put(m, 21, named(new ItemStack(Material.BARRIER), "§cRemove tag"), () -> { data.set(key(p, "tag"), null); save(); applyTag(p); });
        put(m, 22, named(new ItemStack(Material.RED_CANDLE), "§c§lBACK"), () -> main(p));
        p.openInventory(m.inv);
    }

    private void applyTag(Player p) {
        String id = data.getString(key(p, "tag"));
        String tag = id == null ? null : getConfig().getString("tags." + id + ".name");
        String name = tag == null ? p.getName() : p.getName() + " " + ChatColor.translateAlternateColorCodes('&', tag) + "§r";
        p.setDisplayName(name);
        p.setPlayerListName(name);
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) { applyTag(e.getPlayer()); }

    // ---------- clicks (nothing can be taken out of a menu) ----------
    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (!(e.getClick() == ClickType.LEFT || e.getClick() == ClickType.RIGHT)) return;
        Runnable r = m.clicks.get(e.getRawSlot());
        // run next tick: opening menus inside the click event is unsafe
        if (r != null) Bukkit.getScheduler().runTask(this, () -> {
            if (e.getWhoClicked().getOpenInventory().getTopInventory().getHolder() == m) r.run();
        });
    }

    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
}
