package com.mmorpgcore.logic;

import static com.mmorpgcore.network.OverviewPayload.*;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.compat.CurioCompat;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.network.OverviewPayload;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgRules;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** 面板「整體」分頁的資料：把玩家身上每一個加成對回是哪件裝備、飾品、屬性點給的。只讀取，不改任何數值。 */
public final class Overview {
    private Overview() {}

    private record Source(int group, Component name) {}
    private static final List<String> FIRST = List.of("minecraft:generic.max_health", "minecraft:generic.attack_damage", "minecraft:generic.attack_speed", "apothic_attributes:crit_chance",
            "apothic_attributes:crit_damage", "irons_spellbooks:spell_power", "irons_spellbooks:max_mana", "irons_spellbooks:mana_regen", "irons_spellbooks:cooldown_reduction",
            "ars_nouveau:ars_nouveau.perk.max_mana", "ars_nouveau:ars_nouveau.perk.mana_regen", "minecraft:generic.armor", "minecraft:generic.armor_toughness", "minecraft:generic.movement_speed");

    public static OverviewPayload of(ServerPlayer player) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData data = RpgService.data(player);
        List<Row> rows = new ArrayList<>();
        String main = switch (data.getPlayerClass()) { case RpgRules.MAGE -> "MAGIC"; case RpgRules.ARCHER -> "RANGED"; case RpgRules.GUNNER -> "GUN"; default -> "MELEE"; };
        for (String kind : new String[] {"MELEE", "RANGED", "MAGIC", "GUN"}) {
            if (kind.equals("MAGIC") && !s.magicMode() || kind.equals("GUN") && !s.gunMode()) continue;
            rows.add(kind.equals(main) ? 0 : rows.size(), damage(s, data, kind));
        }
        Mitigation guard = Mitigation.of(player);
        rows.add(new Row(CUT, 1, 1 - guard.total(), List.of(new Part(GEAR, Component.literal("護甲、保護附魔 (含體質給的護甲)"), TIMES, -guard.gear()),
                new Part(OTHER, Component.literal("主職的最後減傷"), TIMES, -guard.job()))));

        List<String> known = ConfigManager.mob().trinketMods();
        Set<String> items = CurioCompat.wornItems(player), all = using(player, items);
        boolean modded = all.stream().anyMatch(i -> i.startsWith(GEAR_MARK) && foreign(i.substring(GEAR_MARK.length())));
        int kind = items.isEmpty() ? modded ? BY_GEAR : NOBODY : modded ? BY_BOTH : BY_TRINKET;
        boolean cut = !CurioCompat.otherSources(player, known).isEmpty(); // 有沒有戴會打折的飾品
        Map<Holder<Attribute>, Map<ResourceLocation, Source>> from = new HashMap<>();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = player.getItemBySlot(slot);
            if (!stack.isEmpty()) stack.forEachModifier(slot, (a, m) -> put(from, a, m.id(), new Source(GEAR, stack.getHoverName())));
        }
        List<ItemStack> worn = new ArrayList<>();
        CurioCompat.eachWorn(player, (stack, gives) -> {
            Source src = new Source(TRINKET, stack.getHoverName());
            worn.add(stack);
            gives.forEach((a, m) -> put(from, a, m.id(), src));
        });
        for (MobEffectInstance e : player.getActiveEffects()) {
            Source src = effect(player, e, worn);
            e.getEffect().value().createModifiers(e.getAmplifier(), (a, m) -> put(from, a, m.id(), src));
        }

        List<Row> attributes = new ArrayList<>();
        for (Holder.Reference<Attribute> a : BuiltInRegistries.ATTRIBUTE.holders().toList()) {
            AttributeInstance inst = player.getAttribute(a);
            String id = a.key().location().toString();
            if (inst == null || inst.getModifiers().isEmpty() || id.startsWith(MmorpgCore.MODID + ":")) continue;
            List<Part> parts = new ArrayList<>();
            for (AttributeModifier m : inst.getModifiers()) {
                if (Math.abs(m.amount()) < 1.0E-7) continue;
                Source src = own(s, data, m.id());
                if (src == null) src = from.getOrDefault(a, Map.of()).get(m.id());
                if (src == null) src = guess(player, m.id(), worn);
                parts.add(new Part(src.group, src.name, switch (m.operation()) { case ADD_VALUE -> ADD; case ADD_MULTIPLIED_BASE -> BASE; case ADD_MULTIPLIED_TOTAL -> TIMES; }, m.amount()));
            }
            parts.sort(Comparator.comparingInt(Part::op));
            if (!parts.isEmpty()) attributes.add(new Row(id, inst.getBaseValue(), inst.getValue(), parts));
        }
        attributes.sort(Comparator.comparingInt((Row r) -> FIRST.contains(r.key()) ? FIRST.indexOf(r.key()) : FIRST.size()).thenComparing(Row::key));
        boolean both = CurioCompat.cursed(player);
        Late mob = late(player, all, false, cut ? s.lateFree(both, false) : 0.0), boss = late(player, all, true, cut ? s.lateFree(both, true) : 0.0);
        if (kind == BY_GEAR && mob.hits() + boss.hits() > 0 && Math.abs(mob.given() - 1) < 0.005 && Math.abs(boss.given() - 1) < 0.005) kind = NOBODY; // 量過了，沒有這種效果
        int after = rows.size() - 1; // 接在各種傷害後面、減傷前面
        if (!List.of("MAGIC", "RANGED", "GUN").contains(main)) {
            var hand = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE); // 空手時沒有任何加成，表裡沒有這列
            Row r = attributes.stream().filter(x -> x.key().equals("minecraft:generic.attack_damage")).findFirst().orElseGet(() -> new Row("minecraft:generic.attack_damage", hand.getBaseValue(), hand.getValue(), List.of()));
            rows.add(after, swing(player, data, r, rows.get(0), "mob", mob, kind));
            rows.add(after + 1, swing(player, data, r, rows.get(0), "boss", boss, kind));
        }
        rows.addAll(attributes);
        Set<String> listed = new java.util.HashSet<>();
        for (Row r : attributes) for (Part p : r.parts()) if (p.group() == TRINKET) listed.add(p.name().getString());
        List<Component> silent = new ArrayList<>();
        for (ItemStack stack : worn) if (listed.add(stack.getHoverName().getString())) silent.add(stack.getHoverName());
        return new OverviewPayload(rows.size() > 200 ? rows.subList(0, 200) : rows, silent, kind,
                mob, boss);
    }

    private static void put(Map<Holder<Attribute>, Map<ResourceLocation, Source>> map, Holder<Attribute> a, ResourceLocation id, Source src) {
        map.computeIfAbsent(a, k -> new HashMap<>()).putIfAbsent(id, src);
    }

    /** 本模組自己加的。 */
    private static Source own(RpgSetting s, PlayerRpgData d, ResourceLocation id) {
        if (!id.getNamespace().equals(MmorpgCore.MODID)) return null;
        String path = id.getPath();
        String[] p = path.split("/");
        String what = switch (p[0]) {
            case "race" -> "種族 " + s.raceName(d.getRace());
            case "class" -> "主職 " + s.className(d.getPlayerClass());
            case "job" -> "副職";
            case "stat" -> "等級 " + d.getLevel();
            case "gear_limit" -> "裝備超過等級上限，打折";
            case "trinket_health" -> "飾品加的血太多，打折";
            default -> "RPG";
        };
        if (p[0].equals("stat") && !p[1].equals("_level")) {
            for (RpgSetting.StatDef st : s.stats()) if (st.id().toLowerCase(Locale.ROOT).equals(p[1])) return new Source(STAT, Component.literal(points(s, d, st)));
        }
        return new Source(p[0].equals("gear_limit") ? GEAR : p[0].equals("trinket_health") ? TRINKET : OTHER, Component.literal(what));
    }

    private static String points(RpgSetting s, PlayerRpgData d, RpgSetting.StatDef st) { return st.displayName() + " " + s.statPoints(d, st.id()) + " 點"; }

    private static String mod(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace(); }

    /** 有的模組登記時用簡寫 (fargos = fargostalismans)。 */
    private static boolean same(String a, String b) { return a.equals(b) || Math.min(a.length(), b.length()) >= 5 && (a.startsWith(b) || b.startsWith(a)); }

    /** 這個代號是哪一件飾品給的：代號裡有那件的名字，或那個模組身上只有這一件。都不是就 null。 */
    private static ItemStack which(ServerPlayer player, ResourceLocation id, List<ItemStack> worn) {
        ItemStack best = null, only = null;
        int length = 4, count = 0;
        for (ItemStack stack : worn) {
            ResourceLocation item = BuiltInRegistries.ITEM.getKey(stack.getItem());
            boolean mod = same(item.getNamespace(), id.getNamespace());
            if (!mod && !id.getPath().contains(item.getNamespace())) continue; // 也有人登記成 minecraft:item.模組.名字
            if (id.getPath().contains(item.getPath()) && item.getPath().length() > length) { best = stack; length = item.getPath().length(); }
            if (!mod) continue;
            only = stack;
            count++;
        }
        if (best != null || count != 1) return best;
        for (EquipmentSlot slot : EquipmentSlot.values()) if (same(mod(player.getItemBySlot(slot)), id.getNamespace())) return null; // 也可能是那個模組的武器或套裝給的
        return only;
    }

    /** 藥水效果：身上飾品的模組給的算飾品。法術模組的效果多半是自己放的法術，不算。 */
    private static Source effect(ServerPlayer player, MobEffectInstance e, List<ItemStack> worn) {
        Component name = e.getEffect().value().getDisplayName();
        ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(e.getEffect().value());
        if (id == null || RpgSetting.get().trinketHealExempt().contains(id.getNamespace()) || worn.stream().noneMatch(s -> same(mod(s), id.getNamespace()))) return new Source(OTHER, name);
        ItemStack one = which(player, id, worn);
        return new Source(TRINKET, one == null ? name : one.getHoverName());
    }

    /** 沒登記來源的加成：認得出是哪件飾品就寫那件，否則寫模組名稱。 */
    private static Source guess(ServerPlayer player, ResourceLocation id, List<ItemStack> worn) {
        if (id.getPath().equals("sprinting")) return new Source(OTHER, Component.literal("疾跑"));
        ItemStack one = which(player, id, worn);
        if (one != null) return new Source(TRINKET, one.getHoverName());
        String mod = id.getNamespace();
        boolean trinket = worn.stream().anyMatch(s -> same(mod(s), mod));
        String name = mod.equals("minecraft") ? "原版效果" : ModList.get().getModContainerById(mod).map(c -> c.getModInfo().getDisplayName()).orElse(mod);
        return new Source(trinket ? TRINKET : OTHER, Component.literal(name + (trinket ? " 的效果" : "")));
    }

    /** 傷害加成：跟 RpgEventHandlers 的公式相同 (不含連打、偷襲、距離這類看情況的)。 */
    private static Row damage(RpgSetting s, PlayerRpgData d, String kind) {
        List<Part> parts = new ArrayList<>();
        double grow = kind.equals("MAGIC") ? s.mageGrowth(d.getPlayerClass(), d.getLevel()) : 1.0;
        String prof = kind.equals("MELEE") ? RpgRules.MELEE : kind.equals("MAGIC") ? RpgRules.MAGIC : RpgRules.RANGED;
        for (String name : kind.equals("GUN") ? new String[] {"ranged_damage", "gun_damage"} : new String[] {kind.toLowerCase(Locale.ROOT) + "_damage"}) give(parts, s, d, name, ADD, grow);
        double skill = d.getProficiencyLevel(prof) * s.profBonusPerLevel(prof) * grow;
        if (skill != 0.0) parts.add(new Part(OTHER, Component.literal("熟練 " + d.getProficiencyLevel(prof) + " 級"), ADD, skill));
        give(parts, s, d, "class_" + kind.toLowerCase(Locale.ROOT), CLASS, 1.0);
        give(parts, s, d, "damage_dealt", DEALT, 1.0);
        double early = kind.equals("GUN") ? s.gunEarly(d.getLevel()) : 1.0;
        if (early != 1.0) parts.add(new Part(OTHER, Component.literal("低等級槍械調整"), TIMES, early - 1.0));
        Row row = new Row(DAMAGE + kind, 1.0, 0.0, parts);
        return new Row(row.key(), 1.0, row.total(-1), parts);
    }

    /** 普攻一下打多少：同級、沒護甲、蓄滿力、沒暴擊。攻擊傷害 + 附魔，乘上近戰傷害、武器超過等級的打折、飾品打中時的加傷。 */
    private static Row swing(ServerPlayer player, PlayerRpgData d, Row attack, Row melee, String kind, Late late, int by) {
        var source = player.damageSources().playerAttack(player);
        double power = attack.value(), sharp = net.minecraft.world.item.enchantment.EnchantmentHelper.modifyDamage(player.serverLevel(), player.getWeaponItem(), player, source, (float) power);
        List<Part> parts = new ArrayList<>(attack.parts());
        times(parts, GEAR, "附魔 (鋒利之類)", power <= 0.0 ? 1.0 : sharp / power);
        times(parts, GEAR, "武器超過等級上限，打折", GearScaling.weaponFactor(player, d.getLevel(), source, player, sharp));
        if (!com.mmorpgcore.event.RpgEventHandlers.isMelee(player.getMainHandItem())) { // 空手、拿工具：不吃近戰加成，職業的代價照算
            double cost = Math.max(0.0, 1.0 + RpgSetting.get().virtualBonus(d, "damage_dealt"));
            parts.add(new Part(OTHER, Component.literal(BARE), TIMES, cost - 1.0));
            if (late.hits() > 0) times(parts, by == BY_GEAR ? GEAR : TRINKET, HIT_NAME[by], late.given());
            Row row = new Row(SWING + kind, attack.base(), 0.0, parts);
            return new Row(row.key(), row.base(), row.total(-1), parts);
        }
        double own = melee.total(STAT);
        times(parts, STAT, "近戰傷害 (屬性點的部分)", own <= 0.0 ? 1.0 : melee.total(-1) / own);
        times(parts, OTHER, "近戰傷害 (職業、種族、熟練)", own);
        if (late.hits() > 0) times(parts, by == BY_GEAR ? GEAR : TRINKET, HIT_NAME[by], late.given());
        Row row = new Row(SWING + kind, attack.base(), 0.0, parts);
        return new Row(row.key(), row.base(), row.total(-1), parts);
    }

    private static final String[] HIT_NAME = {"打中時的加傷", "飾品打中時的加傷", "武器防具打中時的加傷", "飾品、武器打中時的加傷"};

    private static void times(List<Part> parts, int group, String name, double times) { if (Math.abs(times - 1.0) > 1.0E-4) parts.add(new Part(group, Component.literal(name), TIMES, times - 1.0)); }

    private static void give(List<Part> parts, RpgSetting s, PlayerRpgData d, String name, int op, double grow) {
        for (RpgSetting.Give g : s.sources(d, name)) if (g.amount() != 0.0) parts.add(new Part(g.stat() == null ? OTHER : STAT, Component.literal(g.stat() == null ? g.from() : points(s, d, g.stat())), op, g.amount() * grow));
    }

    // ------------------------------------------------------------------ 飾品打中時多乘的倍數
    private static final class Hit {
        final boolean strict, swing; final LivingEntity victim; final DamageContainer from; final long time; final double base;
        double raw, given;
        Hit(boolean strict, LivingEntity victim, DamageContainer from, double base, double raw, double given) {
            this.swing = melee(from); this.strict = strict; this.victim = victim; this.from = from; this.time = victim.level().getGameTime(); this.base = base; this.raw = raw; this.given = given;
        }
    }
    private static final class Log { Set<String> items = Set.of(); final ArrayDeque<Hit> hits = new ArrayDeque<>(); }
    private static final Map<ServerPlayer, Log> LOGS = new WeakHashMap<>();

    private record Swing(ServerPlayer player, net.minecraft.world.entity.Entity victim, long time, double plain) {}
    private static Swing swing;
    private static DamageContainer main; // 真正揮出去的那一下；同一瞬間後面再來的都是武器或飾品補的
    private static Hit open; // 還在處理中的那一下，這期間飾品追加的傷害算在它身上
    private static DamageContainer seen;
    private static double afterFirst = 1.0, afterHigh, early = 1.0;

    /** 載入完成後才掛，確保每個階段都排在別的模組後面。只看不改。 */
    public static void listen() {
        boolean apothic = ModCompat.isLoaded(ModCompat.APOTHIC_ATTRIBUTES);
        var bus = NeoForge.EVENT_BUS;
        // 記下「照攻擊力、蓄力、附魔、跳劈算」這一下應該多少。有些飾品會讓普攻自動暴擊，有些武器出手就先打折，差多少就是它們給的
        bus.addListener(EventPriority.LOWEST, (net.neoforged.neoforge.event.entity.player.CriticalHitEvent e) -> {
            swing = null;
            if (!(e.getEntity() instanceof ServerPlayer p)) return;
            double charge = p.getAttackStrengthScale(0.5F), usual = e.isVanillaCritical() ? e.getVanillaMultiplier() : 1.0;
            float power = (float) p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
            double sharp = net.minecraft.world.item.enchantment.EnchantmentHelper.modifyDamage(p.serverLevel(), p.getWeaponItem(), e.getTarget(), p.damageSources().playerAttack(p), power) - power; // 附魔不吃暴擊
            double plain = power * (0.2 + charge * charge * 0.8) * usual + sharp * charge;
            if (plain > 0.0) swing = new Swing(p, e.getTarget(), p.level().getGameTime(), plain);
        });
        // 有些飾品在扣護甲之前就加傷。Apothic 的暴擊 (HIGH) 與箭傷也在這裡，不是飾品給的，要跳過
        bus.addListener(EventPriority.HIGHEST, true, (LivingIncomingDamageEvent e) -> {
            if (!(e.getSource().getEntity() instanceof ServerPlayer)) return;
            boolean skip = e.getOriginalAmount() <= 0.0F || apothic && e.getSource().getDirectEntity() instanceof Projectile;
            seen = e.getContainer();
            afterFirst = skip ? 1.0 : e.getAmount() / e.getOriginalAmount();
            if (swing != null && melee(e.getContainer()) && swing.player == e.getSource().getDirectEntity() && swing.victim == e.getEntity() && swing.time == e.getEntity().level().getGameTime()) { double more = e.getOriginalAmount() / swing.plain; if (Math.abs(more - 1.0) > 0.01) afterFirst *= more; swing = null; main = e.getContainer(); }
            afterHigh = e.getAmount();
            early = 1.0;
        });
        if (apothic) bus.addListener(EventPriority.HIGH, true, (LivingIncomingDamageEvent e) -> { if (e.getContainer() == seen) afterHigh = e.getAmount(); });
        bus.addListener(EventPriority.LOWEST, true, (LivingDamageEvent.Post e) -> {
            com.mmorpgcore.event.RpgEventHandlers.onDamageDone(e);
            if (open != null && open.victim == e.getEntity() && open.from.getSource() == e.getSource() && open.from.getOriginalDamage() == e.getOriginalDamage()) open = null;
        });
    }

    /** 扣完護甲、還沒有人加傷之前：把扣掉的加回去，就是前一個階段全部算完的傷害。有的模組在那個階段的最後才改，只能這樣量。 */
    public static void before(LivingDamageEvent.Pre event) {
        DamageContainer c = event.getContainer();
        if (c != seen) return;
        double full = c.getNewDamage();
        for (DamageContainer.Reduction r : DamageContainer.Reduction.values()) full += c.getReduction(r);
        early = afterHigh <= 0.0 ? 1.0 : afterFirst * full / afterHigh;
    }

    /** 最後真正扣的傷害跟我們算的不同：補上差額。 */
    public static void fix(DamageContainer from, double raw, double given) {
        if (open == null || open.from != from) return;
        open.raw = Math.max(0.0, open.raw + raw / open.base);
        open.given = Math.max(0.0, open.given + given / open.base);
    }

    /** 真的揮出去的那一下。 */
    private static boolean melee(DamageContainer from) { var s = from.getSource(); return s.getDirectEntity() instanceof ServerPlayer p && (s.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK) || com.mmorpgcore.event.RpgEventHandlers.ownType(s, p)); }

    /** 每一下算完後記下來，換了飾品就重新記。base = 沒有別的模組插手時的傷害，raw、given = 打折前後各是它的幾倍。 */
    public static void hit(ServerPlayer player, LivingEntity victim, DamageContainer from, boolean strict, double base, double raw, double given) {
        Set<String> worn = CurioCompat.wornItems(player);
        if (worn.isEmpty()) { // 沒戴飾品：只看近戰武器打中的那一下，法術與槍的效果各有自己的算法
            Log now = LOGS.get(player);
            Hit last = now == null ? null : now.hits.peekLast();
            boolean extra = last != null && last.swing && last.victim == victim && last.time == victim.level().getGameTime(); // 揮完這一下，武器又補的一段
            if (!extra && (!melee(from) || !com.mmorpgcore.event.RpgEventHandlers.isMelee(player.getMainHandItem()))) return;
        }
        Set<String> items = using(player, worn);
        Log log = LOGS.computeIfAbsent(player, k -> new Log());
        if (!items.equals(log.items)) { log.hits.clear(); log.items = items; open = null; }
        Hit last = log.hits.peekLast();
        if (last != null && last != open && last.swing && (!melee(from) || last.from == main && from != main) && last.victim == victim && last.time == victim.level().getGameTime()) { // 揮完才補的一段，也算在那一下
            last.raw += raw * base / last.base;
            last.given += given * base / last.base;
            return;
        }
        if (open != null && open.victim == victim && open.time == victim.level().getGameTime() && last == open) { // 打中之後飾品又追加的一段
            open.raw += raw * base / open.base;
            open.given += given * base / open.base;
            return;
        }
        double first = from == seen ? early : 1.0;
        open = new Hit(strict, victim, from, base / first, raw * first, given * first);
        log.hits.addLast(open);
        if (log.hits.size() > 60) log.hits.pollFirst();
    }

    private static final String GEAR_MARK = "gear:";
    private static boolean foreign(String id) { return !id.startsWith("minecraft:") && !id.startsWith(MmorpgCore.MODID + ":"); }

    /** 身上會影響打中效果的東西：飾品，加上手上的武器與防具。換了任何一件就重新量。 */
    private static Set<String> using(ServerPlayer player, Set<String> worn) {
        Set<String> out = new java.util.HashSet<>(worn);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = player.getItemBySlot(slot);
            if (slot != EquipmentSlot.OFFHAND && !stack.isEmpty()) out.add(GEAR_MARK + BuiltInRegistries.ITEM.getKey(stack.getItem()));
        }
        return out;
    }

    private static Late late(ServerPlayer player, Set<String> items, boolean strict, double free) {
        Log log = LOGS.get(player);
        int n = 0;
        double raw = 0.0, given = 0.0, low = Double.MAX_VALUE, high = 0.0;
        if (log != null && log.items.equals(items)) for (Hit h : log.hits) if (h.strict == strict) { n++; raw += h.raw; given += h.given; low = Math.min(low, h.given); high = Math.max(high, h.given); }
        return n == 0 ? new Late(0, 1, 1, free, 1, 1) : new Late(n, raw / n, given / n, free, low, high);
    }
}
