package com.mmorpgcore.logic;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.network.PartyPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;

/** 組隊：邀請、接受、退出、踢人、解散、友傷開關、傷害總表。隊伍會存檔，重開或離線都不會消失。只在伺服器執行緒使用。 */
public final class PartyService extends SavedData {
    private static final class Member {
        final String name;
        double damage; // 入隊或歸零後對怪物造成的總傷害 (含自己的女僕)
        double heal; // 補給隊友的血
        double recentHeal; // 最近 30 秒內補的血，分經驗用
        int healTick;
        Member(String name) { this.name = name; }
    }

    /** 第一位是隊長。 */
    private static final class Party {
        final LinkedHashMap<UUID, Member> members = new LinkedHashMap<>();
        Boolean friendlyFire; // null = 依照伺服器設定
        Double even; // 經驗平均分的比例，null = 依照伺服器設定
        double even() { return even == null ? RpgSetting.get().partyEqualShare() : even; }
        UUID leader() { return members.keySet().iterator().next(); }
        boolean fire() { return friendlyFire == null ? RpgSetting.get().partyFriendlyFire() : friendlyFire; }
    }

    private record Invite(UUID from, String name, int expires) {}

    private static final int INVITE_TICKS = 20 * 60;
    private static final int HEAL_TICKS = 20 * 30;
    private static final String FILE = "mmorpgcore_party";

    private final List<Party> parties = new ArrayList<>();
    private final Map<UUID, Invite> invites = new HashMap<>(); // 被邀請的人 → 最近一次邀請，不存檔

    private static PartyService of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(PartyService::new, PartyService::load, null), FILE);
    }

    private static PartyService load(CompoundTag tag, HolderLookup.Provider lookup) {
        PartyService out = new PartyService();
        for (Tag t : tag.getList("parties", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            Party party = new Party();
            for (Tag m : c.getList("members", Tag.TAG_COMPOUND)) {
                CompoundTag one = (CompoundTag) m;
                Member member = new Member(one.getString("name"));
                member.damage = one.getDouble("damage");
                member.heal = one.getDouble("heal");
                party.members.put(one.getUUID("id"), member);
            }
            if (c.contains("friendly_fire")) party.friendlyFire = c.getBoolean("friendly_fire");
            if (c.contains("even")) party.even = c.getDouble("even");
            if (party.members.size() > 1) out.parties.add(party);
        }
        return out;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        ListTag list = new ListTag();
        for (Party party : parties) {
            ListTag members = new ListTag();
            party.members.forEach((id, m) -> {
                CompoundTag one = new CompoundTag();
                one.putUUID("id", id);
                one.putString("name", m.name);
                one.putDouble("damage", m.damage);
                one.putDouble("heal", m.heal);
                members.add(one);
            });
            CompoundTag c = new CompoundTag();
            c.put("members", members);
            if (party.friendlyFire != null) c.putBoolean("friendly_fire", party.friendlyFire);
            if (party.even != null) c.putDouble("even", party.even);
            list.add(c);
        }
        tag.put("parties", list);
        return tag;
    }

    private Party find(UUID id) {
        for (Party p : parties) if (p.members.containsKey(id)) return p;
        return null;
    }

    private static Party active(MinecraftServer server, UUID id) {
        return RpgSetting.get().partyEnabled() ? of(server).find(id) : null;
    }

    // ------------------------------------------------------------------ 查詢
    /** 同隊的所有人 (包含自己)；沒有隊伍或功能關閉時只有自己。 */
    public static List<UUID> members(MinecraftServer server, UUID id) {
        Party p = active(server, id);
        return p == null ? List.of(id) : List.copyOf(p.members.keySet());
    }

    /** 這兩位是隊友，而且隊伍沒有開啟友傷。 */
    public static boolean protects(MinecraftServer server, UUID a, UUID b) {
        if (a == null || b == null || a.equals(b)) return false;
        Party p = active(server, a);
        return p != null && p.members.containsKey(b) && !p.fire();
    }

    private static Entity acting; // 正在施法或命中的人，只在伺服器執行緒使用
    private static long actingTime;

    /** 施法開始時記住是誰，結束時傳 null。 */
    public static void act(Entity who) {
        acting = who;
        if (who != null) actingTime = who.level().getGameTime();
    }

    /** 沒有註明來源的效果或擊退，是不是隊友正在施放的法術造成的。 */
    public static boolean actingProtects(Entity target) {
        return acting != null && target.level() instanceof ServerLevel level && level.getServer().isSameThread()
                && acting.level() == level && level.getGameTime() == actingTime && protects(acting, target);
    }

    public static boolean protects(Entity a, Entity b) {
        return a.level() instanceof ServerLevel level && protects(level.getServer(), CombatXp.playerOf(a), CombatXp.playerOf(b));
    }

    public static void addHeal(ServerPlayer healer, ServerPlayer target, double amount) {
        Party p = active(healer.server, healer.getUUID());
        if (p == null || healer == target || !(amount > 0.0) || !p.members.containsKey(target.getUUID())) return;
        Member m = p.members.get(healer.getUUID());
        int now = healer.server.getTickCount();
        if (now - m.healTick > HEAL_TICKS) m.recentHeal = 0.0;
        m.recentHeal += amount;
        m.heal += amount;
        m.healTick = now;
        of(healer.server).setDirty();
    }

    /** 最近 30 秒內補給隊友的血量。 */
    public static double recentHeal(MinecraftServer server, UUID id) {
        Party p = active(server, id);
        if (p == null) return 0.0;
        Member m = p.members.get(id);
        return server.getTickCount() - m.healTick > HEAL_TICKS ? 0.0 : m.recentHeal;
    }

    /** 把打怪的傷害加進隊伍總表。 */
    public static void addDamage(MinecraftServer server, UUID id, double amount) {
        Party p = active(server, id);
        if (p == null) return;
        p.members.get(id).damage += amount;
        of(server).setDirty();
    }

    // ------------------------------------------------------------------ 操作 (回傳是否成功)
    public static boolean invite(ServerPlayer from, ServerPlayer to) {
        RpgSetting s = RpgSetting.get();
        PartyService all = of(from.server);
        if (!s.partyEnabled()) return fail(from, "伺服器沒有開放組隊");
        if (from == to) return fail(from, "不能邀請自己");
        Party mine = all.find(from.getUUID());
        if (mine != null && !mine.leader().equals(from.getUUID())) return fail(from, "只有隊長可以邀請");
        if (mine != null && mine.members.size() >= s.partyMaxSize()) return fail(from, "隊伍已滿 (" + s.partyMaxSize() + " 人)");
        if (all.find(to.getUUID()) != null) return fail(from, to.getScoreboardName() + " 已經有隊伍了");
        int now = from.server.getTickCount();
        Invite old = all.invites.get(to.getUUID());
        if (old != null && old.expires > now) {
            return fail(from, old.from.equals(from.getUUID()) ? "已經邀請過了，等對方回覆" : "對方正在考慮別人的邀請，晚點再試");
        }
        all.invites.put(to.getUUID(), new Invite(from.getUUID(), from.getScoreboardName(), now + INVITE_TICKS));
        tell(from, "§a已邀請 " + to.getScoreboardName() + "§7 (60 秒內有效)");
        to.sendSystemMessage(com.mmorpgcore.util.Tr.to(to, "§6[組隊] §f" + from.getScoreboardName() + " 邀請你組隊　")
                .append(link(to, "§a[接受]", "/rpg party accept")).append(Component.literal(" ")).append(link(to, "§c[拒絕]", "/rpg party decline")));
        sync(to);
        return true;
    }

    private static Component link(ServerPlayer to, String text, String command) {
        return com.mmorpgcore.util.Tr.to(to, text).withStyle(st -> st.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command)));
    }

    public static boolean accept(ServerPlayer player) {
        PartyService all = of(player.server);
        Invite in = all.invites.remove(player.getUUID());
        String why = null;
        Party party = null;
        if (in == null || in.expires < player.server.getTickCount()) why = "沒有有效的組隊邀請";
        else if (player.server.getPlayerList().getPlayer(in.from) == null) why = in.name + " 已經離線";
        else if (!RpgSetting.get().partyEnabled()) why = "伺服器沒有開放組隊";
        else if (all.find(player.getUUID()) != null) why = "你已經有隊伍了";
        else {
            party = all.find(in.from);
            if (party != null && !party.leader().equals(in.from)) why = "對方已經不是隊長";
            else if (party != null && party.members.size() >= RpgSetting.get().partyMaxSize()) why = "隊伍已滿";
        }
        if (why != null) {
            sync(player); // 邀請已經用掉，讓面板的提示消失
            return fail(player, why);
        }
        if (party == null) {
            party = new Party();
            party.members.put(in.from, new Member(in.name));
            all.parties.add(party);
        }
        party.members.put(player.getUUID(), new Member(player.getScoreboardName()));
        all.setDirty();
        announce(player.server, party, "§a" + player.getScoreboardName() + " 加入隊伍");
        return true;
    }

    public static boolean decline(ServerPlayer player) {
        Invite in = of(player.server).invites.remove(player.getUUID());
        if (in == null) return fail(player, "沒有組隊邀請");
        ServerPlayer from = player.server.getPlayerList().getPlayer(in.from);
        if (from != null) tell(from, "§7" + player.getScoreboardName() + " 拒絕了邀請");
        tell(player, "§7已拒絕");
        sync(player);
        return true;
    }

    public static boolean leave(ServerPlayer player) {
        PartyService all = of(player.server);
        Party party = all.find(player.getUUID());
        if (party == null) return fail(player, "你沒有隊伍");
        tell(player, "§7已離開隊伍");
        all.remove(player.server, party, player.getUUID(), "§7" + player.getScoreboardName() + " 離開隊伍");
        return true;
    }

    public static boolean kick(ServerPlayer leader, String name) {
        PartyService all = of(leader.server);
        Party party = led(leader, "踢人");
        if (party == null) return false;
        for (Map.Entry<UUID, Member> e : party.members.entrySet()) {
            String who = e.getValue().name;
            if (!who.equalsIgnoreCase(name) || e.getKey().equals(leader.getUUID())) continue;
            ServerPlayer out = leader.server.getPlayerList().getPlayer(e.getKey());
            if (out != null) tell(out, "§c你被移出隊伍");
            all.remove(leader.server, party, e.getKey(), "§7" + who + " 被移出隊伍");
            return true;
        }
        return fail(leader, "隊伍裡沒有 " + name);
    }

    public static boolean disband(ServerPlayer leader) {
        Party party = led(leader, "解散");
        if (party == null) return false;
        PartyService all = of(leader.server);
        all.parties.remove(party);
        all.setDirty();
        announce(leader.server, party, "§7隊伍已解散");
        return true;
    }

    public static boolean friendlyFire(ServerPlayer leader, boolean on) {
        Party party = led(leader, "切換友傷");
        if (party == null) return false;
        party.friendlyFire = on;
        of(leader.server).setDirty();
        announce(leader.server, party, on ? "§c友傷已開啟，隊友會互相打到" : "§a友傷已關閉，隊友打不到彼此");
        return true;
    }

    /** 這個人的隊伍有多少比例的經驗平均分，其餘依傷害。 */
    public static double evenShare(MinecraftServer server, UUID id) {
        Party p = active(server, id);
        return p == null ? RpgSetting.get().partyEqualShare() : p.even();
    }

    /** even = 1 平均分，0 只看傷害，null 使用伺服器設定的混合比例。 */
    public static boolean shareMode(ServerPlayer leader, Double even) {
        Party party = led(leader, "切換經驗分法");
        if (party == null) return false;
        double server = RpgSetting.get().partyEqualShare();
        party.even = even == null && (server <= 0.0 || server >= 1.0) ? Double.valueOf(0.5) : even;
        of(leader.server).setDirty();
        double now = party.even();
        announce(leader.server, party, "§f經驗分法改為：§e" + (now >= 1.0 ? "平均分" : now <= 0.0 ? "照傷害分"
                : Math.round(now * 100) + "% 平均分，其餘照傷害"));
        return true;
    }

    public static boolean giveLeader(ServerPlayer leader, String name) {
        Party party = led(leader, "轉讓隊長");
        if (party == null) return false;
        for (Map.Entry<UUID, Member> e : party.members.entrySet()) {
            if (!e.getValue().name.equalsIgnoreCase(name) || e.getKey().equals(leader.getUUID())) continue;
            LinkedHashMap<UUID, Member> old = new LinkedHashMap<>(party.members);
            party.members.clear();
            party.members.put(e.getKey(), e.getValue());
            old.forEach(party.members::putIfAbsent);
            of(leader.server).setDirty();
            announce(leader.server, party, "§e" + e.getValue().name + " 成為隊長");
            return true;
        }
        return fail(leader, "隊伍裡沒有 " + name);
    }

    public static boolean resetDamage(ServerPlayer leader) {
        Party party = led(leader, "歸零傷害表");
        if (party == null) return false;
        party.members.values().forEach(m -> m.damage = m.heal = 0.0);
        of(leader.server).setDirty();
        announce(leader.server, party, "§7傷害總表已歸零");
        return true;
    }

    /** 自己當隊長的隊伍；不是隊長時提示並回傳 null。 */
    private static Party led(ServerPlayer player, String action) {
        Party party = of(player.server).find(player.getUUID());
        if (party != null && party.leader().equals(player.getUUID())) return party;
        fail(player, party == null ? "你沒有隊伍" : "只有隊長可以" + action);
        return null;
    }

    private void remove(MinecraftServer server, Party party, UUID id, String message) {
        party.members.remove(id);
        setDirty();
        if (party.members.size() < 2) { // 剩一個人就自動解散
            parties.remove(party);
            message += "，隊伍解散";
        }
        announce(server, party, message);
        ServerPlayer gone = server.getPlayerList().getPlayer(id);
        if (gone != null) sync(gone);
    }

    // ------------------------------------------------------------------ 通知與同步
    private static boolean fail(ServerPlayer player, String text) {
        tell(player, "§c" + text);
        return false;
    }

    private static void tell(ServerPlayer player, String text) {
        player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, "§6[組隊] " + text));
    }

    private static void announce(MinecraftServer server, Party party, String text) {
        for (UUID id : party.members.keySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) continue;
            tell(p, text);
            sync(p);
        }
    }

    /** 每秒更新有隊伍、或最近在打 Boss 的人。 */
    public static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        if (now % 20 != 0) return;
        PartyService all = of(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Invite in = all.invites.get(p.getUUID());
            boolean expired = in != null && in.expires < now;
            if (expired) all.invites.remove(p.getUUID());
            if (expired || all.find(p.getUUID()) != null || BossBoard.active(p.getUUID(), now)) sync(p);
        }
    }

    public static void sync(ServerPlayer player) {
        MinecraftServer server = player.server;
        RpgSetting s = RpgSetting.get();
        Party party = active(server, player.getUUID());
        if (party != null && party.members.size() > 1) Achievements.award(player, "party");
        List<PartyPayload.Member> list = new ArrayList<>();
        int near = 1;
        if (party != null) {
            for (Map.Entry<UUID, Member> e : party.members.entrySet()) {
                ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                boolean close = p != null && p.isAlive() && p.level() == player.level()
                        && p.distanceToSqr(player) <= s.partyRange() * s.partyRange();
                if (close && p != player) near++;
                list.add(new PartyPayload.Member(e.getKey(), e.getValue().name, p == null ? "NONE" : RpgService.data(p).getPlayerClass(),
                        p == null ? 0 : RpgService.data(p).getLevel(), p == null ? 0F : p.getHealth() / p.getMaxHealth(), p == null ? 0F : p.getMaxHealth(), (float) e.getValue().damage, (float) e.getValue().heal,
                        p == null ? PartyPayload.OFFLINE : close ? PartyPayload.NEAR : PartyPayload.FAR));
            }
        }
        Invite in = of(server).invites.get(player.getUUID());
        PacketDistributor.sendToPlayer(player, new PartyPayload(list, in == null ? "" : in.name,
                party != null && party.fire(), party == null ? 0 : (int) Math.round(party.even() * 100), (float) (s.partyBonus() * (near - 1)), BossBoard.view(player.getUUID())));
    }
}
