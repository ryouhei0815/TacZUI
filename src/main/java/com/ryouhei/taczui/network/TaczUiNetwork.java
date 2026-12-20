package com.ryouhei.taczui.network;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.ryouhei.taczui.Compatibility;
import com.ryouhei.taczui.DataKey;
import com.ryouhei.taczui.GunDataException;
import com.ryouhei.taczui.GunOverrides;
import com.ryouhei.taczui.RecipeSchema;
import com.ryouhei.taczui.TaczUi;
import com.ryouhei.taczui.TaczUiCommands;
import com.ryouhei.taczui.Target;
import com.ryouhei.taczui.client.ClientHandler;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.crafting.GunSmithTableRecipe;
import com.tacz.guns.resource.index.CommonAttachmentIndex;
import com.tacz.guns.resource.index.CommonGunIndex;
import net.minecraft.ChatFormatting;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.ConnectionData;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

public final class TaczUiNetwork {
    private static final String VERSION = "7";
    private static final ResourceLocation CHANNEL_NAME = new ResourceLocation(TaczUi.MOD_ID, "main");
    /** サーバー → クライアントの JSON の長さの上限 */
    private static final int MAX_JSON = 262_144;
    /** クライアント → サーバーの JSON の長さの上限。パケット全体が 32767 バイトを超えると切断される */
    public static final int MAX_PATCH_BYTES = 30_000;
    /** 片側にしか入っていなくても接続できる。入れていないプレイヤーへの同期は {@link UnmoddedClients} */
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(CHANNEL_NAME, () -> VERSION,
            NetworkRegistry.acceptMissingOr(VERSION), NetworkRegistry.acceptMissingOr(VERSION));

    private TaczUiNetwork() {
    }

    /**
     * 接続相手にこのMODが入っているか。
     * SimpleChannel.isRemotePresent は使えない。クライアントはサーバーから聞いたチャンネル名もそのまま送り返すので、
     * 入っていなくても true になる。接続時に相手が申告した一覧だけを見る。
     */
    public static boolean isInstalled(Connection connection) {
        ConnectionData data = NetworkHooks.getConnectionData(connection);
        return data != null && data.getChannels().containsKey(CHANNEL_NAME);
    }

    public static void init() {
        CHANNEL.messageBuilder(RequestMessage.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder((m, buf) -> buf.writeEnum(m.request))
                .decoder(buf -> new RequestMessage(buf.readEnum(Request.class)))
                .consumerMainThread(RequestMessage::handle).add();
        CHANNEL.messageBuilder(SelectMessage.class, 1, NetworkDirection.PLAY_TO_SERVER)
                .encoder((m, buf) -> m.dataId.write(buf))
                .decoder(buf -> new SelectMessage(DataKey.read(buf)))
                .consumerMainThread(SelectMessage::handle).add();
        CHANNEL.messageBuilder(SetMessage.class, 2, NetworkDirection.PLAY_TO_SERVER)
                .encoder((m, buf) -> {
                    m.dataId.write(buf);
                    buf.writeUtf(m.patch, MAX_PATCH_BYTES);
                })
                .decoder(buf -> new SetMessage(DataKey.read(buf), buf.readUtf(MAX_PATCH_BYTES)))
                .consumerMainThread(SetMessage::handle).add();
        CHANNEL.messageBuilder(OpenMessage.class, 3, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, buf) -> buf.writeCollection(m.entries, (b, e) -> e.write(b)))
                .decoder(buf -> new OpenMessage(buf.readList(GunEntry::read)))
                .consumerMainThread((m, ctx) -> ClientHandler.openScreen(m.entries)).add();
        CHANNEL.messageBuilder(DetailMessage.class, 4, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, buf) -> {
                    m.dataId.write(buf);
                    buf.writeUtf(m.base, MAX_JSON);
                    buf.writeUtf(m.patch, MAX_JSON);
                })
                .decoder(buf -> new DetailMessage(DataKey.read(buf), buf.readUtf(MAX_JSON), buf.readUtf(MAX_JSON)))
                .consumerMainThread((m, ctx) -> ClientHandler.showDetail(m.dataId, m.base, m.patch)).add();
        CHANNEL.messageBuilder(LiveDataMessage.class, 5, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, buf) -> {
                    m.dataId.write(buf);
                    buf.writeUtf(m.json, MAX_JSON);
                })
                .decoder(buf -> new LiveDataMessage(DataKey.read(buf), buf.readUtf(MAX_JSON)))
                .consumerMainThread((m, ctx) -> ClientHandler.applyData(m.dataId, m.json)).add();
        CHANNEL.messageBuilder(StatusMessage.class, 6, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, buf) -> buf.writeComponent(m.text))
                .decoder(buf -> new StatusMessage(buf.readComponent()))
                .consumerMainThread((m, ctx) -> ClientHandler.showStatus(m.text)).add();
        CHANNEL.messageBuilder(CompatibilityMessage.class, 7, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, buf) -> Compatibility.write(buf, m.changes))
                .decoder(buf -> new CompatibilityMessage(Compatibility.read(buf)))
                .consumerMainThread((m, ctx) -> ClientHandler.applyCompatibility(m.changes)).add();
        CHANNEL.messageBuilder(SetAllowedMessage.class, 8, NetworkDirection.PLAY_TO_SERVER)
                .encoder((m, buf) -> {
                    buf.writeEnum(m.target);
                    buf.writeResourceLocation(m.itemId);
                    buf.writeMap(m.changes, FriendlyByteBuf::writeResourceLocation, FriendlyByteBuf::writeBoolean);
                })
                .decoder(buf -> new SetAllowedMessage(buf.readEnum(Target.class), buf.readResourceLocation(),
                        buf.readMap(FriendlyByteBuf::readResourceLocation, FriendlyByteBuf::readBoolean)))
                .consumerMainThread(SetAllowedMessage::handle).add();
        CHANNEL.messageBuilder(PresetMessage.class, 9, NetworkDirection.PLAY_TO_SERVER)
                .encoder((m, buf) -> {
                    buf.writeEnum(m.action);
                    buf.writeUtf(m.name, 100);
                })
                .decoder(buf -> new PresetMessage(buf.readEnum(PresetAction.class), buf.readUtf(100)))
                .consumerMainThread(PresetMessage::handle).add();
        CHANNEL.messageBuilder(PresetListMessage.class, 10, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, buf) -> buf.writeCollection(m.presets, (b, p) -> {
                    b.writeUtf(p.name());
                    b.writeInt(p.size());
                }))
                .decoder(buf -> new PresetListMessage(buf.readList(b -> new GunOverrides.Preset(b.readUtf(), b.readInt()))))
                .consumerMainThread((m, ctx) -> ClientHandler.showPresets(m.presets)).add();
    }

    // ---- サーバー → クライアント ----

    /** @return 相手にこのMODが入っていなければ false */
    public static boolean openScreen(ServerPlayer player) {
        if (!isInstalled(player.connection.connection)) return false;
        List<GunEntry> entries = new ArrayList<>();
        TimelessAPI.getAllCommonGunIndex().stream()
                .sorted(Comparator.comparing((Map.Entry<ResourceLocation, CommonGunIndex> e) -> String.valueOf(e.getValue().getType()))
                        .thenComparingInt(e -> e.getValue().getSort()).thenComparing(Map.Entry::getKey))
                .forEach(e -> addEntry(entries, e.getKey(), DataKey.gun(e.getValue().getPojo().getData()), e.getValue().getPojo().getName(),
                        String.valueOf(e.getValue().getType())));
        TimelessAPI.getAllCommonAttachmentIndex().stream()
                .sorted(Comparator.comparing((Map.Entry<ResourceLocation, CommonAttachmentIndex> e) -> e.getValue().getType())
                        .thenComparingInt(e -> e.getValue().getSort()).thenComparing(Map.Entry::getKey))
                .forEach(e -> addEntry(entries, e.getKey(), DataKey.attachment(e.getValue().getPojo().getData()), e.getValue().getPojo().getName(),
                        e.getValue().getType().name().toLowerCase(Locale.ROOT)));
        GunOverrides.ids(Target.RECIPE).forEach(key -> addRecipe(entries, key));
        send(player, new OpenMessage(entries));
        return true;
    }

    private static void addEntry(List<GunEntry> entries, ResourceLocation itemId, DataKey key, @Nullable String name, String type) {
        if (GunOverrides.has(key)) {
            entries.add(new GunEntry(itemId, key, Objects.requireNonNullElse(name, itemId.toString()), type, ItemStack.EMPTY, GunOverrides.isChanged(key)));
        }
    }

    private static void addRecipe(List<GunEntry> entries, DataKey key) {
        JsonObject base = GunOverrides.base(key);
        try {
            GunSmithTableRecipe recipe = RecipeSchema.parse(key.id(), base);
            recipe.init();
            if (recipe.getOutput().isEmpty()) return;
            entries.add(new GunEntry(key.id(), key, key.id().toString(), GsonHelper.getAsString(base.getAsJsonObject("result"), "type", "custom"),
                    recipe.getOutput().copyWithCount(1), GunOverrides.isChanged(key)));
        } catch (RuntimeException e) {
            // 中身がおかしいレシピは TaCZ でも作れない。一覧に出さない
            TaczUi.LOGGER.debug("Skipped the recipe {}: {}", key, e.getMessage());
        }
    }

    /** 変わったデータを全員に知らせる。OP には、開いている編集画面の表示も更新してもらう */
    public static void syncData(MinecraftServer server, DataKey dataId, String json) {
        if (dataId.target() != Target.RECIPE) UnmoddedClients.markChanged();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!isInstalled(player.connection.connection)) continue;
            // レシピはバニラのパケットで送ってある
            if (dataId.target() != Target.RECIPE) send(player, new LiveDataMessage(dataId, json));
            if (TaczUi.canEdit(player)) {
                sendDetail(player, dataId);
            }
        }
    }

    public static void syncCompatibility(MinecraftServer server) {
        UnmoddedClients.markChanged();
        server.getPlayerList().getPlayers().forEach(TaczUiNetwork::sendCompatibility);
    }

    /** 付けられる相手の変更を知らせる。改造画面はクライアント側でも判定するので、全員に要る */
    public static void sendCompatibility(ServerPlayer player) {
        if (isInstalled(player.connection.connection)) {
            send(player, new CompatibilityMessage(Compatibility.changes()));
        }
    }

    private static void sendDetail(ServerPlayer player, DataKey dataId) {
        send(player, new DetailMessage(dataId, GunOverrides.base(dataId).toString(), GunOverrides.patch(dataId).toString()));
    }

    private static void send(ServerPlayer player, Object message) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    private record OpenMessage(List<GunEntry> entries) {
    }

    /** 編集画面用：元のデータと、そこからの差分 */
    private record DetailMessage(DataKey dataId, String base, String patch) {
    }

    /** ゲーム用：変更後のデータ */
    private record LiveDataMessage(DataKey dataId, String json) {
    }

    private record StatusMessage(Component text) {
    }

    private record PresetListMessage(List<GunOverrides.Preset> presets) {
    }

    private record CompatibilityMessage(Map<ResourceLocation, Compatibility.Change> changes) {
    }

    // ---- クライアント → サーバー ----

    public enum Request {OPEN, EXPORT}

    public record RequestMessage(Request request) {
        void handle(Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = editor(ctx);
            if (player == null) return;
            if (request == Request.OPEN) {
                openScreen(player);
                return;
            }
            try {
                send(player, new StatusMessage(TaczUiCommands.export()));
            } catch (IOException e) {
                fail(player, e);
            }
        }
    }

    public record SelectMessage(DataKey dataId) {
        void handle(Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = editor(ctx);
            if (player != null && GunOverrides.has(dataId)) {
                sendDetail(player, dataId);
            }
        }
    }

    /** @param patch 元のデータからの差分の JSON。{} なら元に戻す */
    public record SetMessage(DataKey dataId, String patch) {
        void handle(Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = editor(ctx);
            if (player == null || !GunOverrides.has(dataId)) return;
            try {
                JsonObject json = JsonParser.parseString(patch).getAsJsonObject();
                GunOverrides.set(player.server, dataId, json);
                TaczUi.LOGGER.info("{} {} {}", player.getGameProfile().getName(), json.size() == 0 ? "reset" : "changed", dataId);
                send(player, new StatusMessage(Component.translatable(json.size() == 0 ? "taczui.message.reset_short" : "taczui.message.saved")
                        .withStyle(ChatFormatting.GREEN)));
            } catch (GunDataException e) {
                send(player, new StatusMessage(e.component().copy().withStyle(ChatFormatting.RED)));
            } catch (IOException | JsonParseException | IllegalStateException e) {
                fail(player, e);
            }
        }
    }

    /** 付けられる相手の変更を送る。1 つのパケットに入りきらない量なら分ける */
    public static void sendAllowed(Target target, ResourceLocation itemId, Map<ResourceLocation, Boolean> changes) {
        Map<ResourceLocation, Boolean> part = new HashMap<>();
        int bytes = 0;
        for (Map.Entry<ResourceLocation, Boolean> e : changes.entrySet()) {
            int size = e.getKey().toString().length() + 4;
            if (bytes + size > MAX_PATCH_BYTES) {
                CHANNEL.sendToServer(new SetAllowedMessage(target, itemId, part));
                part = new HashMap<>();
                bytes = 0;
            }
            part.put(e.getKey(), e.getValue());
            bytes += size;
        }
        CHANNEL.sendToServer(new SetAllowedMessage(target, itemId, part));
    }

    /** @param changes 相手のアイテムの ID → 付けられるようにするか */
    private record SetAllowedMessage(Target target, ResourceLocation itemId, Map<ResourceLocation, Boolean> changes) {
        void handle(Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = editor(ctx);
            if (player == null) return;
            try {
                GunOverrides.setAllowed(player.server, target, itemId, changes);
                TaczUi.LOGGER.info("{} changed what can be attached to/with {}: {}", player.getGameProfile().getName(), itemId, changes);
                send(player, new StatusMessage(Component.translatable("taczui.message.saved").withStyle(ChatFormatting.GREEN)));
            } catch (GunDataException e) {
                send(player, new StatusMessage(e.component().copy().withStyle(ChatFormatting.RED)));
            } catch (IOException e) {
                fail(player, e);
            }
        }
    }

    public enum PresetAction {LIST, SAVE, LOAD, DELETE}

    /** @param name LIST のときは空 */
    public record PresetMessage(PresetAction action, String name) {
        void handle(Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = editor(ctx);
            if (player == null) return;
            try {
                Component done = switch (action) {
                    case LIST -> null;
                    case SAVE -> {
                        GunOverrides.savePreset(name);
                        yield Component.translatable("taczui.preset.saved", name);
                    }
                    case LOAD -> Component.translatable("taczui.preset.loaded", name, GunOverrides.loadPreset(player.server, name));
                    case DELETE -> {
                        GunOverrides.deletePreset(name);
                        yield Component.translatable("taczui.preset.deleted", name);
                    }
                };
                if (done != null) {
                    TaczUi.LOGGER.info("{}: preset {} {}", player.getGameProfile().getName(), action, name);
                    send(player, new StatusMessage(done.copy().withStyle(ChatFormatting.GREEN)));
                }
            } catch (GunDataException e) {
                send(player, new StatusMessage(e.component().copy().withStyle(ChatFormatting.RED)));
            } catch (IOException | JsonParseException e) {
                fail(player, e);
            }
            try {
                send(player, new PresetListMessage(GunOverrides.presets()));
            } catch (IOException e) {
                fail(player, e);
            }
        }
    }

    @Nullable
    private static ServerPlayer editor(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null) return null;
        if (!TaczUi.canEdit(player)) {
            player.displayClientMessage(Component.translatable("taczui.message.no_permission").withStyle(ChatFormatting.RED), true);
            return null;
        }
        return player;
    }

    private static void fail(ServerPlayer player, Exception e) {
        TaczUi.LOGGER.error("Failed to change or write the gun data", e);
        send(player, new StatusMessage(Component.translatable("taczui.message.file_error", String.valueOf(e.getMessage())).withStyle(ChatFormatting.RED)));
    }
}
