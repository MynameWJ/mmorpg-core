package com.mmorpgcore.command;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.ConfigFile;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.event.RpgEventHandlers;
import com.mmorpgcore.item.TicketSources;
import com.mmorpgcore.logic.MaidService;
import com.mmorpgcore.logic.PartyService;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.AdminConfigPayload;
import com.mmorpgcore.network.AdminEditPayload;
import com.mmorpgcore.network.ModPayloads;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.RpgSync;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** /rpg admin ... 與 /rpg reload (權限等級 2)；舊的 /mmorpg 指令仍可使用。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class ModCommands {
    private ModCommands() {}

    private static final String[] GRADES = {"player", "normal", "elite", "boss"};

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        // 舊指令保留，習慣打 /mmorpg 的人不受影響
        event.getDispatcher().register(playerCommands(Commands.literal("mmorpg").requires(src -> src.hasPermission(2)))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource()))));

        LiteralArgumentBuilder<CommandSourceStack> admin = playerCommands(Commands.literal("admin")
                .requires(src -> src.hasPermission(2))
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player == null) return help(ctx.getSource()); // 伺服器主控台沒有畫面
                    openPanel(player);
                    return 1;
                })
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource()))));

        LiteralArgumentBuilder<CommandSourceStack> difficulty = Commands.literal("difficulty")
                .executes(ctx -> showDifficulty(ctx.getSource()));
        for (String grade : GRADES) {
            difficulty.then(Commands.literal(grade).then(Commands.argument("value", DoubleArgumentType.doubleArg(0.05D, 100.0D))
                    .executes(ctx -> set(ctx.getSource(), true, "difficulty", grade,
                            String.valueOf(DoubleArgumentType.getDouble(ctx, "value"))))));
        }
        admin.then(difficulty);
        admin.then(Commands.literal("suppression")
                .then(Commands.argument("percent", DoubleArgumentType.doubleArg(0.0D, 100.0D))
                        .executes(ctx -> set(ctx.getSource(), true, "difficulty", "suppression_per_level",
                                BigDecimal.valueOf(DoubleArgumentType.getDouble(ctx, "percent")).movePointLeft(2).toPlainString()))));

        var entity = Commands.argument("entity", ResourceArgument.resource(event.getBuildContext(), Registries.ENTITY_TYPE));
        for (String tier : List.of("normal", "elite", "boss", "off")) {
            entity.then(Commands.literal(tier).executes(ctx -> setTier(ctx.getSource(),
                    ResourceArgument.getResource(ctx, "entity", Registries.ENTITY_TYPE).key().location().toString(), tier)));
        }
        admin.then(Commands.literal("tier").then(entity));

        admin.then(Commands.literal("maid").then(Commands.argument("target", EntityArgument.entities())
                .then(Commands.literal("setlevel").then(Commands.argument("level", IntegerArgumentType.integer(1))
                        .executes(ctx -> maids(ctx, "等級已設定", m -> MaidService.setLevel(m, IntegerArgumentType.getInteger(ctx, "level"))))))
                .then(Commands.literal("addxp").then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.0D))
                        .executes(ctx -> maids(ctx, "已給予經驗", m -> MaidService.addRawXp(m, DoubleArgumentType.getDouble(ctx, "amount"))))))
                .then(Commands.literal("reroll").executes(ctx -> maids(ctx, "已重骰資質", m -> {
                    MaidService.data(m).roll(m.getRandom());
                    MaidService.refresh(m);
                })))));

        LiteralArgumentBuilder<CommandSourceStack> list = Commands.literal("list");
        LiteralArgumentBuilder<CommandSourceStack> get = Commands.literal("get");
        LiteralArgumentBuilder<CommandSourceStack> set = Commands.literal("set");
        LiteralArgumentBuilder<CommandSourceStack> def = Commands.literal("default");
        for (boolean mob : new boolean[] {false, true}) {
            String file = mob ? "mob" : "setting";
            list.then(Commands.literal(file).executes(ctx -> listSections(ctx.getSource(), mob))
                    .then(section(mob).executes(ctx -> listKeys(ctx.getSource(), mob, str(ctx, "section")))));
            get.then(Commands.literal(file).then(section(mob).then(key(mob)
                    .executes(ctx -> get(ctx.getSource(), mob, str(ctx, "section"), str(ctx, "key"))))));
            set.then(Commands.literal(file).then(section(mob).then(key(mob)
                    .then(Commands.argument("value", StringArgumentType.greedyString())
                            .suggests((ctx, sb) -> {
                                String raw = ConfigManager.view(mob).getRaw(str(ctx, "section"), str(ctx, "key"));
                                return raw == null ? sb.buildFuture() : sb.suggest(flat(raw)).buildFuture();
                            })
                            .executes(ctx -> set(ctx.getSource(), mob, str(ctx, "section"), str(ctx, "key"), str(ctx, "value")))))));
            def.then(Commands.literal(file).then(section(mob).then(key(mob)
                    .executes(ctx -> set(ctx.getSource(), mob, str(ctx, "section"), str(ctx, "key"), null)))));
        }
        admin.then(list).then(get).then(set).then(def);

        event.getDispatcher().register(Commands.literal("rpg")
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> com.mmorpgcore.util.Tr.to(ctx.getSource(), 
                            "§6[RPG] §f按 O 開啟角色面板。管理員可用 §e/rpg admin§f 與 §e/rpg reload"), false);
                    return 1;
                })
                .then(admin)
                .then(Commands.literal("party")
                        .then(Commands.literal("invite").then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> done(PartyService.invite(ctx.getSource().getPlayerOrException(), EntityArgument.getPlayer(ctx, "player"))))))
                        .then(party("accept", PartyService::accept))
                        .then(party("decline", PartyService::decline))
                        .then(party("leave", PartyService::leave))
                        .then(party("disband", PartyService::disband))
                        .then(party("reset", PartyService::resetDamage))
                        .then(Commands.literal("share")
                                .then(party("mixed", p -> PartyService.shareMode(p, null)))
                                .then(party("even", p -> PartyService.shareMode(p, 1.0D)))
                                .then(party("damage", p -> PartyService.shareMode(p, 0.0D))))
                        .then(Commands.literal("leader").then(Commands.argument("name", StringArgumentType.word())
                                .suggests((ctx, sb) -> SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), sb))
                                .executes(ctx -> done(PartyService.giveLeader(ctx.getSource().getPlayerOrException(), str(ctx, "name"))))))
                        .then(Commands.literal("friendlyfire")
                                .then(party("on", p -> PartyService.friendlyFire(p, true)))
                                .then(party("off", p -> PartyService.friendlyFire(p, false))))
                        .then(Commands.literal("kick").then(Commands.argument("name", StringArgumentType.word())
                                .suggests((ctx, sb) -> SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), sb))
                                .executes(ctx -> done(PartyService.kick(ctx.getSource().getPlayerOrException(), str(ctx, "name")))))))
                .then(Commands.literal("reload").requires(src -> src.hasPermission(2))
                        .executes(ctx -> reload(ctx.getSource()))));
    }

    private static int done(boolean ok) { return ok ? 1 : 0; }

    private static LiteralArgumentBuilder<CommandSourceStack> party(String name, Predicate<ServerPlayer> action) {
        return Commands.literal(name).executes(ctx -> done(action.test(ctx.getSource().getPlayerOrException())));
    }

    private static int maids(CommandContext<CommandSourceStack> ctx, String done, Consumer<Mob> action) throws CommandSyntaxException {
        List<Mob> targets = new ArrayList<>();
        for (Entity e : EntityArgument.getEntities(ctx, "target")) {
            if (MaidService.isMaid(e)) targets.add((Mob) e);
        }
        if (targets.isEmpty()) {
            ctx.getSource().sendFailure(com.mmorpgcore.util.Tr.to(ctx.getSource(), "選到的生物裡沒有女僕，或女僕等級功能已關閉"));
            return 0;
        }
        targets.forEach(action);
        ctx.getSource().sendSuccess(() -> com.mmorpgcore.util.Tr.to(ctx.getSource(), "§6[RPG] §f" + targets.size() + " 隻女僕" + done), true);
        return targets.size();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> playerCommands(LiteralArgumentBuilder<CommandSourceStack> root) {
        return root
                .then(Commands.literal("setlevel")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("level", IntegerArgumentType.integer(1))
                                        .executes(ctx -> setLevel(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"),
                                                IntegerArgumentType.getInteger(ctx, "level"))))))
                .then(Commands.literal("addxp")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.0D))
                                        .executes(ctx -> addXp(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"),
                                                DoubleArgumentType.getDouble(ctx, "amount"))))))
                .then(Commands.literal("setjob")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("job", StringArgumentType.word())
                                        .suggests((ctx, sb) -> SharedSuggestionProvider.suggest(com.mmorpgcore.util.RpgRules.JOBS, sb))
                                        .then(Commands.argument("level", IntegerArgumentType.integer(0))
                                                .executes(ctx -> setJob(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"),
                                                        StringArgumentType.getString(ctx, "job"), IntegerArgumentType.getInteger(ctx, "level")))))))
                .then(Commands.literal("reset")
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> reset(ctx.getSource(),
                                        EntityArgument.getPlayer(ctx, "player")))));
    }

    // ------------------------------------------------------------------ 設定檔指令
    private static String str(CommandContext<CommandSourceStack> ctx, String name) {
        return StringArgumentType.getString(ctx, name);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> section(boolean mob) {
        return Commands.argument("section", StringArgumentType.string()).suggests((ctx, sb) ->
                SharedSuggestionProvider.suggest(ConfigManager.view(mob).sections().stream()
                        .map(StringArgumentType::escapeIfRequired), sb));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> key(boolean mob) {
        return Commands.argument("key", StringArgumentType.string()).suggests((ctx, sb) ->
                SharedSuggestionProvider.suggest(ConfigManager.view(mob).section(str(ctx, "section")).keySet().stream()
                        .map(StringArgumentType::escapeIfRequired), sb));
    }

    private static String flat(String raw) {
        return raw.replaceAll("\\s*\\n\\s*", " ");
    }

    private static Component line(CommandSourceStack src, String text, String command) {
        return com.mmorpgcore.util.Tr.to(src, text).withStyle(st -> st
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, com.mmorpgcore.util.Tr.to(src, "點一下填入指令"))));
    }

    private static int help(CommandSourceStack src) {
        String[][] rows = {
                {"difficulty ", "查看或調整難度 (玩家 / 一般 / 菁英 / Boss)"},
                {"suppression ", "等級壓制，每級百分之幾 (例 1.65)"},
                {"tier ", "把某種怪設為一般 / 菁英 / Boss / 關閉等級"},
                {"list setting", "瀏覽玩家設定"}, {"list mob", "瀏覽怪物設定"},
                {"set setting ", "修改玩家設定"}, {"set mob ", "修改怪物設定"},
                {"default mob ", "把一項還原成預設值 (玩家設定用 setting)"},
                {"setlevel ", "設定玩家等級"}, {"addxp ", "給玩家經驗"},
                {"setjob ", "設定副職等級 (CHEF 廚師、MINER 礦工、FARMER 農夫、FISHER 漁夫)"}, {"reset ", "重置玩家角色"},
                {"maid @e[type=touhou_little_maid:maid,limit=1,sort=nearest] ", "最近的女僕：setlevel / addxp / reroll (重骰資質)"}};
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "§6[RPG] 管理指令 §7(點一下可填入，改完立刻生效並存檔)"), false);
        for (String[] r : rows) {
            src.sendSuccess(() -> line(src, "§e/rpg admin " + r[0].trim() + " §7- " + r[1], "/rpg admin " + r[0]), false);
        }
        src.sendSuccess(() -> line(src, "§e/rpg reload §7- 手動改完設定檔後重新讀取", "/rpg reload"), false);
        return 1;
    }

    private static int showDifficulty(CommandSourceStack src) {
        ConfigFile f = ConfigManager.view(true);
        double player = Math.max(0.05D, f.getDouble("difficulty", "player", 0.8D));
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "§6[RPG] 目前難度 §7(1.0 = 原版手感)"), false);
        String[] names = {"玩家", "一般怪", "菁英", "Boss"};
        for (int i = 0; i < GRADES.length; i++) {
            String g = GRADES[i];
            double v = f.getDouble("difficulty", g, 1.0D);
            String text = "§e" + names[i] + " §f" + v
                    + (i == 0 ? "" : String.format(" §7→ 血量與傷害 x%.2f (另加等級成長)", v / player));
            src.sendSuccess(() -> line(src, text, "/rpg admin difficulty " + g + " "), false);
        }
        double sup = f.getDouble("difficulty", "suppression_per_level", 0.0165D) * 100.0D;
        src.sendSuccess(() -> line(src, String.format("§e等級壓制 §f每級 %.2f%%", sup), "/rpg admin suppression "), false);
        return 1;
    }

    private static int listSections(CommandSourceStack src, boolean mob) {
        String command = "/rpg admin list " + (mob ? "mob " : "setting ");
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "§6[RPG] " + (mob ? "怪物" : "玩家") + "設定的分類 §7(點一下展開)"), false);
        for (String sec : ConfigManager.view(mob).sections()) {
            src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "§e[" + sec + "]").withStyle(st -> st.withClickEvent(new ClickEvent(
                    ClickEvent.Action.RUN_COMMAND, command + StringArgumentType.escapeIfRequired(sec)))), false);
        }
        return 1;
    }

    private static int listKeys(CommandSourceStack src, boolean mob, String section) {
        Map<String, String> keys = ConfigManager.view(mob).section(section);
        if (keys.isEmpty()) {
            src.sendFailure(com.mmorpgcore.util.Tr.to(src, "找不到分類 [" + section + "]"));
            return 0;
        }
        String prefix = "/rpg admin set " + (mob ? "mob " : "setting ") + StringArgumentType.escapeIfRequired(section) + " ";
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "§6[" + section + "] §7(點一下修改)"), false);
        keys.forEach((k, v) -> src.sendSuccess(() -> line(src, "§e" + k + " §f= " + flat(v),
                prefix + StringArgumentType.escapeIfRequired(k) + " "), false));
        return 1;
    }

    private static int get(CommandSourceStack src, boolean mob, String section, String key) {
        String raw = ConfigManager.view(mob).getRaw(section, key);
        if (raw == null) {
            src.sendFailure(com.mmorpgcore.util.Tr.to(src, "找不到設定 [" + section + "] " + key));
            return 0;
        }
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "§e[" + section + "] " + key + " §f= " + flat(raw)), false);
        return 1;
    }

    /** value = null 代表還原預設值。 */
    private static int set(CommandSourceStack src, boolean mob, String section, String key, String value) {
        String before = ConfigManager.view(mob).getRaw(section, key);
        String after;
        try {
            after = ConfigManager.edit(mob, section, key, value);
        } catch (IllegalArgumentException e) {
            src.sendFailure(com.mmorpgcore.util.Tr.to(src, "沒有修改：" + e.getMessage()));
            return 0;
        } catch (IOException e) {
            src.sendFailure(com.mmorpgcore.util.Tr.to(src, "無法寫入設定檔：" + e.getMessage()));
            return 0;
        }
        applyAll(src);
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "§6[RPG] §e[" + section + "] " + key + " §7" + flat(String.valueOf(before))
                + " §f→ §a" + flat(after)), true);
        return 1;
    }

    // ------------------------------------------------------------------ 管理介面
    public static void openPanel(ServerPlayer player) { sendPanel(player, "", true); }

    private static void sendPanel(ServerPlayer player, String message, boolean open) {
        PacketDistributor.sendToPlayer(player, new AdminConfigPayload(ConfigManager.view(false).serialize(),
                ConfigManager.view(true).serialize(), message, open));
    }

    /** 介面送來的修改：逐項驗證並存檔，最後只重新載入一次。呼叫端已檢查權限。 */
    public static void editFromPanel(ServerPlayer player, List<AdminEditPayload.Edit> edits) {
        int done = 0;
        String error = "";
        for (AdminEditPayload.Edit e : edits) {
            try {
                ConfigManager.edit(e.mob(), e.section(), e.key(), e.value());
                done++;
            } catch (IOException | IllegalArgumentException ex) {
                if (error.isEmpty()) error = e.key() + "：" + ex.getMessage();
            }
        }
        if (done > 0) {
            int count = done;
            CommandSourceStack src = player.createCommandSourceStack();
            applyAll(src);
            src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "§6[RPG] §f已用管理介面修改 " + count + " 項設定"), true);
        }
        String text = (done > 0 ? "§a已套用 " + done + " 項" : "") + (error.isEmpty() ? "" : (done > 0 ? "，" : "") + "§c沒有修改 " + error);
        sendPanel(player, text.length() > 300 ? text.substring(0, 300) : text, false);
    }

    private static int setTier(CommandSourceStack src, String id, String tier) {
        ConfigFile f = ConfigManager.view(true);
        if (f.getRaw("mob_enabled", id) == null) {
            src.sendFailure(com.mmorpgcore.util.Tr.to(src, id + " 不是可以擁有等級的生物"));
            return 0;
        }
        try {
            ConfigManager.edit(true, "mob_enabled", id, String.valueOf(!tier.equals("off")));
            if (!tier.equals("off")) {
                for (String t : List.of("normal", "elite", "boss")) {
                    List<String> ids = new ArrayList<>(f.getStringList("tier_list", t, List.of()));
                    boolean changed = ids.removeIf(id::equals);
                    if (t.equals(tier)) changed = ids.add(id);
                    if (changed) ConfigManager.edit(true, "tier_list", t, ids.isEmpty() ? "[]" : String.join(";", ids));
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            src.sendFailure(com.mmorpgcore.util.Tr.to(src, "修改失敗：" + e.getMessage()));
            return 0;
        }
        applyAll(src);
        String name = switch (tier) {
            case "elite" -> "菁英";
            case "boss" -> "Boss";
            case "off" -> "沒有等級 (維持原版)";
            default -> "一般怪";
        };
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "§6[RPG] §f已將 §e" + id + " §f設為 §a" + name), true);
        return 1;
    }

    /** 重新讀取設定，並讓所有線上玩家與已載入的怪物立刻套用。 */
    private static void applyAll(CommandSourceStack src) {
        ConfigManager.loadAll();
        for (ServerPlayer p : src.getServer().getPlayerList().getPlayers()) {
            ModPayloads.sendSetting(p);
            RpgService.migrate(p);
            AttributeUpdater.reapply(p);
            RpgSync.sync(p);
        }
        TicketSources.applyRecipes(src.getServer(), true);
        RpgEventHandlers.refreshMobs(src.getServer());
    }

    private static int setLevel(CommandSourceStack src, ServerPlayer target, int level) {
        RpgService.setLevel(target, level);
        PlayerRpgData d = RpgService.data(target);
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "已將 " + target.getName().getString()
                + " 的等級設為 " + d.getLevel() + "，剩餘屬性點 " + d.getStatusPoints()), true);
        return 1;
    }

    private static int setJob(CommandSourceStack src, ServerPlayer target, String job, int level) {
        String id = job.toUpperCase(java.util.Locale.ROOT);
        RpgSetting s = RpgSetting.get();
        if (!com.mmorpgcore.util.RpgRules.JOBS.contains(id)) {
            src.sendFailure(com.mmorpgcore.util.Tr.to(src, "沒有這個副職：" + job + "，可用 " + String.join("、", com.mmorpgcore.util.RpgRules.JOBS)));
            return 0;
        }
        PlayerRpgData d = RpgService.data(target);
        d.setLifeXp(id, s.jobThreshold(level));
        AttributeUpdater.reapply(target);
        RpgSync.sync(target);
        int now = s.jobLevel(d, id);
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "已將 " + target.getName().getString() + " 的" + s.jobName(id) + "設為 Lv." + now
                + (now < level ? id.equals(d.getFocus()) ? " (已到上限)" : " (不是專精，最高 " + s.jobOtherMax() + " 級)" : "")), true);
        return 1;
    }

    private static int addXp(CommandSourceStack src, ServerPlayer target, double amount) {
        RpgService.addRawXp(target, amount); // 指令給的是「原始經驗」，不套用職業 / 種族 / 加倍券
        RpgSync.sync(target);
        PlayerRpgData d = RpgService.data(target);
        RpgSetting s = RpgSetting.get();
        double need = s.requiredXp(d.getPlayerClass(), d.getLevel());
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, String.format("已給予 %s %.1f 點經驗 (目前 Lv.%d，%.1f / %.0f)",
                target.getName().getString(), amount, d.getLevel(), d.getXp(), need)), true);
        return 1;
    }

    private static int reset(CommandSourceStack src, ServerPlayer target) {
        PlayerRpgData d = RpgService.data(target);
        d.resetIdentity(); // 種族、主職、副職、配點 (退還所有點數)、美食圖鑑
        AttributeUpdater.reapply(target);
        RpgSync.sync(target);
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "已重置 " + target.getName().getString()
                + " 的種族、主職、副職、配點與美食圖鑑 (點數已退還: " + d.getStatusPoints() + ")"), true);
        target.sendSystemMessage(com.mmorpgcore.util.Tr.to(target, "§6[RPG] §f你的角色已被重置，請按 O 重新創角。"));
        return 1;
    }

    private static int reload(CommandSourceStack src) {
        applyAll(src);
        src.sendSuccess(() -> com.mmorpgcore.util.Tr.to(src, "已重新載入 MMORPG Core 設定，玩家與附近的怪物都已套用。"), true);
        return 1;
    }
}
