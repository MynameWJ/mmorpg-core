package com.mmorpgcore.command;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.ModPayloads;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.RpgSync;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** /mmorpg setlevel | addxp | reset | reload (權限等級 2)。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class ModCommands {
    private ModCommands() {}

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("mmorpg")
                .requires(src -> src.hasPermission(2))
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
                .then(Commands.literal("reset")
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> reset(ctx.getSource(),
                                        EntityArgument.getPlayer(ctx, "player")))))
                .then(Commands.literal("reload")
                        .executes(ctx -> reload(ctx.getSource()))));
    }

    private static int setLevel(CommandSourceStack src, ServerPlayer target, int level) {
        RpgService.setLevel(target, level);
        PlayerRpgData d = RpgService.data(target);
        src.sendSuccess(() -> Component.literal("已將 " + target.getName().getString()
                + " 的等級設為 " + d.getLevel() + "，剩餘屬性點 " + d.getStatusPoints()), true);
        return 1;
    }

    private static int addXp(CommandSourceStack src, ServerPlayer target, double amount) {
        RpgService.addRawXp(target, amount); // 指令給的是「原始經驗」，不套用職業 / 種族 / 加倍券
        RpgSync.sync(target);
        PlayerRpgData d = RpgService.data(target);
        RpgSetting s = RpgSetting.get();
        double need = s.requiredXp(d.getPlayerClass(), d.getLevel());
        src.sendSuccess(() -> Component.literal(String.format("已給予 %s %.1f 點經驗 (目前 Lv.%d，%.1f / %.0f)",
                target.getName().getString(), amount, d.getLevel(), d.getXp(), need)), true);
        return 1;
    }

    private static int reset(CommandSourceStack src, ServerPlayer target) {
        PlayerRpgData d = RpgService.data(target);
        d.resetIdentity(); // 種族、職業、配點(退還所有點數)、美食圖鑑
        AttributeUpdater.reapply(target);
        RpgSync.sync(target);
        src.sendSuccess(() -> Component.literal("已重置 " + target.getName().getString()
                + " 的種族、職業、配點與美食圖鑑 (點數已退還: " + d.getStatusPoints() + ")"), true);
        target.sendSystemMessage(Component.literal("§6[RPG] §f你的角色已被重置，請按 O 重新創角。"));
        return 1;
    }

    private static int reload(CommandSourceStack src) {
        ConfigManager.loadAll();
        for (ServerPlayer p : src.getServer().getPlayerList().getPlayers()) {
            ModPayloads.sendSetting(p);
            RpgService.migrateMode(p);
            AttributeUpdater.reapply(p);
            RpgSync.sync(p);
        }
        src.sendSuccess(() -> Component.literal("已重新載入 MMORPG Core 設定 (config/mmorpg/)。"
                + "怪物設定只影響之後新生成的怪物。"), true);
        return 1;
    }
}
