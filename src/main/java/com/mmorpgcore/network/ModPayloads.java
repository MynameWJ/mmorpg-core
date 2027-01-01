package com.mmorpgcore.network;

import com.mmorpgcore.client.AdminScreen;
import com.mmorpgcore.command.ModCommands;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.logic.Achievements;
import com.mmorpgcore.logic.LifeService;
import com.mmorpgcore.logic.Mitigation;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.RpgRules;
import com.mmorpgcore.util.RpgSync;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** 封包註冊與處理 (CustomPacketPayload + StreamCodec，1.21.1 寫法)。 */
public final class ModPayloads {
    private ModPayloads() {}

    public static final String PROTOCOL_VERSION = "12";

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        registrar.playToClient(SyncPlayerRpgDataPayload.TYPE, SyncPlayerRpgDataPayload.STREAM_CODEC,
                ModPayloads::handleSync);
        registrar.playToClient(SyncSettingPayload.TYPE, SyncSettingPayload.STREAM_CODEC,
                ModPayloads::handleSetting);
        registrar.playToClient(SyncMaidPayload.TYPE, SyncMaidPayload.STREAM_CODEC, ModPayloads::handleMaid);
        registrar.playToClient(PartyPayload.TYPE, PartyPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> PartyPayload.current = payload));
        registrar.playToClient(OverviewPayload.TYPE, OverviewPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> OverviewPayload.current = payload));
        registrar.playToClient(OreSensePayload.TYPE, OreSensePayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> com.mmorpgcore.client.OreSense.receive(payload))); // 只有客戶端會執行到
        registrar.playToClient(AdminConfigPayload.TYPE, AdminConfigPayload.STREAM_CODEC, ModPayloads::handleAdminConfig);
        registrar.playToServer(AdminEditPayload.TYPE, AdminEditPayload.STREAM_CODEC, ModPayloads::handleAdminEdit);
        registrar.playToServer(AllocateStatPayload.TYPE, AllocateStatPayload.STREAM_CODEC,
                ModPayloads::handleAllocate);
        registrar.playToServer(SelectIdentityPayload.TYPE, SelectIdentityPayload.STREAM_CODEC,
                ModPayloads::handleSelectIdentity);
        registrar.playToServer(DummyPayload.TYPE, DummyPayload.STREAM_CODEC, (payload, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer p && !p.isSpectator() && p.level().getEntity(payload.entityId()) instanceof TrainingDummy d
                    && p.distanceTo(d) <= 10) d.handle(p, payload);
        }));
        registrar.playToServer(RequestSyncPayload.TYPE, RequestSyncPayload.STREAM_CODEC,
                ModPayloads::handleRequestSync);
    }

    private static final java.util.Map<java.util.UUID, String> TAB_SHOWN = new java.util.HashMap<>();

    /** 由 RpgSync 呼叫：發送資料快照給玩家。 */
    public static void sendSync(ServerPlayer player) {
        Achievements.progress(player);
        PlayerRpgData snapshot = RpgService.data(player).copy();
        PacketDistributor.sendToPlayer(player, new SyncPlayerRpgDataPayload(snapshot, Mitigation.of(player)));
        String now = snapshot.getLevel() + " " + snapshot.getPlayerClass();
        if (!now.equals(TAB_SHOWN.put(player.getUUID(), now))) player.refreshTabListName();
    }

    /** 發送 setting.toml 內容給玩家 (登入時、/rpg reload 時)。 */
    public static void sendSetting(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new SyncSettingPayload(ConfigManager.settingText()));
    }

    // ---------------- S2C (在客戶端執行；只碰 Player 與設定，不碰客戶端專屬類別) ----------------
    private static void handleSync(SyncPlayerRpgDataPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ctx.player().setData(ModAttachments.PLAYER_DATA, payload.data());
            Mitigation.current = payload.mitigation();
        });
    }

    private static void handleSetting(SyncSettingPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> ConfigManager.applyServerSetting(payload.text()));
    }

    private static void handleMaid(SyncMaidPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            var entity = ctx.player().level().getEntity(payload.entityId());
            if (entity != null) entity.setData(ModAttachments.MAID_DATA, payload.data());
        });
    }

    private static void handleAdminConfig(AdminConfigPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> AdminScreen.receive(payload)); // 只有客戶端會執行到，伺服器不會載入畫面類別
    }

    // ---------------- C2S (在伺服器執行，全部重新驗證) ----------------
    private static void handleAdminEdit(AdminEditPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player) || !player.hasPermissions(2)) return;
            if (payload.edits().isEmpty()) ModCommands.openPanel(player);
            else ModCommands.editFromPanel(player, payload.edits());
        });
    }

    private static void handleAllocate(AllocateStatPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            PlayerRpgData data = RpgService.data(player);

            boolean valid = RpgSetting.get().isValidStat(payload.statName())
                    && payload.amount() >= 1
                    && data.getStatusPoints() >= payload.amount();
            if (!valid) {
                RpgSync.sync(player); // 客戶端資料可能過期，直接校正
                return;
            }
            data.setStatusPoints(data.getStatusPoints() - payload.amount());
            data.addStat(payload.statName(), payload.amount());
            AttributeUpdater.reapply(player);
            RpgSync.sync(player);
        });
    }

    private static void handleSelectIdentity(SelectIdentityPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            PlayerRpgData data = RpgService.data(player);

            // 只允許填補「尚未選擇」的欄位；重製券只會把主職與專精改回 NONE，種族保持不變
            RpgSetting s = RpgSetting.get();
            boolean changed = false;
            if (RpgRules.NONE.equals(data.getRace()) && RpgRules.isValidRace(payload.race())) {
                data.setRace(payload.race());
                changed = true;
                player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, "§6[RPG] §f種族：§a" + s.raceName(payload.race())));
            }
            if (RpgRules.NONE.equals(data.getPlayerClass()) && RpgRules.isValidClass(payload.playerClass()) && s.isActiveClass(payload.playerClass())) {
                data.setPlayerClass(payload.playerClass());
                changed = true;
                player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, "§6[RPG] §f主職：§a" + s.className(payload.playerClass())));
            }
            if (RpgRules.NONE.equals(data.getFocus()) && RpgRules.isValidJob(payload.focus())) {
                LifeService.chooseFocus(player, payload.focus());
                changed = true;
                player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, "§6[RPG] §f副職專精：§a" + s.jobName(payload.focus())));
            }
            if (changed) AttributeUpdater.reapply(player);
            RpgSync.sync(player); // 沒有改到也同步一次，校正客戶端過期的資料
        });
    }

    private static void handleRequestSync(RequestSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            RpgSync.sync(player);
            PacketDistributor.sendToPlayer(player, com.mmorpgcore.logic.Overview.of(player));
        });
    }
}
