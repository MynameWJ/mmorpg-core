package com.mmorpgcore.data;

import com.mmorpgcore.MmorpgCore;
import java.util.function.Supplier;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class ModAttachments {
    private ModAttachments() {}

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, MmorpgCore.MODID);

    /** 玩家資料：Codec 序列化 + 死亡複製 (copyOnDeath)。客戶端同步走自訂 Payload (第 4 部分)。 */
    public static final Supplier<AttachmentType<PlayerRpgData>> PLAYER_DATA = ATTACHMENTS.register(
            "player_rpg_data",
            () -> AttachmentType.builder(() -> new PlayerRpgData())
                    .serialize(PlayerRpgData.CODEC)
                    .copyOnDeath()
                    .build());

    /** 女僕等級資料：隨女僕存檔。 */
    public static final Supplier<AttachmentType<MaidRpgData>> MAID_DATA = ATTACHMENTS.register(
            "maid_rpg_data",
            () -> AttachmentType.builder(() -> new MaidRpgData())
                    .serialize(MaidRpgData.CODEC)
                    .build());

    /** 區塊裡被放置過的礦石，再挖不給經驗。 */
    public static final Supplier<AttachmentType<PlacedOres>> PLACED_ORES = ATTACHMENTS.register(
            "placed_ores",
            () -> AttachmentType.builder(() -> new PlacedOres()).serialize(PlacedOres.CODEC).build());

    /** 怪物等級資料：只需持久化，不需死亡複製。 */
    public static final Supplier<AttachmentType<MobLevelData>> MOB_DATA = ATTACHMENTS.register(
            "mob_level_data",
            () -> AttachmentType.builder(() -> new MobLevelData())
                    .serialize(MobLevelData.CODEC)
                    .build());
}
