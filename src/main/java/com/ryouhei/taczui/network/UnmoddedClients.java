package com.ryouhei.taczui.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.ryouhei.taczui.Compatibility;
import com.ryouhei.taczui.TaczUi;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ServerMessageSyncGunPack;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.network.DataType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.GsonHelper;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * このMODを入れていないプレイヤーにも変更を届ける。
 * TaCZ 自身の同期パケットに、変えた内容を織り込んで送る。受け取る側には TaCZ だけあればよい。
 */
public final class UnmoddedClients {
    private static final String ALLOW_PREFIX = "allow_attachments/";
    private static final String SLOTS = "allow_attachment_types";
    /** 全部のデータを送り直すので、続けて変えたときは 1 回にまとめる */
    private static final int DELAY_TICKS = 20;
    /** 1.1.7 のパケットは、これより長い JSON を送れない */
    private static final int OLD_MAX_JSON = 32767;

    /** 送るまでの残り。0 なら送るものは無い */
    private static int countdown;

    private UnmoddedClients() {
    }

    private static boolean isUnmodded(ServerPlayer player) {
        return !TaczUiNetwork.isInstalled(player.connection.connection);
    }

    /** 性能か、付けられる組み合わせが変わった */
    static void markChanged() {
        if (countdown == 0) countdown = DELAY_TICKS;
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && countdown > 0 && --countdown == 0) {
            sendTo(event.getServer().getPlayerList().getPlayers());
        }
    }

    /** 参加したときと /reload の後。性能は TaCZ の同期にもう入っているので、組み合わせを変えてあるときだけ送り直す */
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        if (Compatibility.changes().isEmpty()) return;
        sendTo(event.getPlayer() != null ? List.of(event.getPlayer()) : event.getPlayerList().getPlayers());
    }

    private static void sendTo(List<ServerPlayer> players) {
        CommonAssetsManager assets = CommonAssetsManager.getInstance();
        List<ServerPlayer> targets = players.stream().filter(UnmoddedClients::isUnmodded).toList();
        if (assets == null || targets.isEmpty()) return;
        try {
            List<?> messages = createMessages(withCompatibility(assets.getNetworkCache()));
            targets.forEach(player -> messages.forEach(message -> NetworkHandler.sendToClientPlayer(message, player)));
        } catch (ReflectiveOperationException e) {
            TaczUi.LOGGER.error("Failed to send the changes to the players without TaCZ UI; they see them after rejoining", e);
        }
    }

    private static boolean splitsMessages() {
        try {
            ServerMessageSyncGunPack.class.getMethod("createMessages", Map.class);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /** TaCZ 1.2.0 は圧縮して分けて送り、1.1.7 は 1 つで送る */
    public static List<?> createMessages(Map<DataType, Map<ResourceLocation, String>> cache) throws ReflectiveOperationException {
        if (splitsMessages()) {
            return (List<?>) ServerMessageSyncGunPack.class.getMethod("createMessages", Map.class).invoke(null, cache);
        }
        return List.of(ServerMessageSyncGunPack.class.getConstructor(Map.class).newInstance(cache));
    }

    /** 付けられる組み合わせの変更を、ガンパックの許可リストと銃の枠に書き込んだもの。渡されたものは変えない */
    public static Map<DataType, Map<ResourceLocation, String>> withCompatibility(Map<DataType, Map<ResourceLocation, String>> cache) {
        Map<ResourceLocation, Compatibility.Change> changes = Compatibility.changes();
        if (changes.isEmpty()) return cache;
        Map<ResourceLocation, String> tags = new HashMap<>(cache.getOrDefault(DataType.ATTACHMENT_TAGS, Map.of()));
        Map<ResourceLocation, String> guns = new HashMap<>(cache.getOrDefault(DataType.GUN_DATA, Map.of()));
        changes.forEach((gunId, change) -> TimelessAPI.getCommonGunIndex(gunId).ifPresent(index -> {
            put(tags, gunId.withPrefix(ALLOW_PREFIX), allowList(tags.get(gunId.withPrefix(ALLOW_PREFIX)), gunId, change));
            ResourceLocation dataId = index.getPojo().getData();
            String data = guns.get(dataId);
            if (data != null) put(guns, dataId, withSlots(data, gunId));
        }));
        Map<DataType, Map<ResourceLocation, String>> patched = new HashMap<>(cache);
        patched.put(DataType.ATTACHMENT_TAGS, tags);
        patched.put(DataType.GUN_DATA, guns);
        return patched;
    }

    private static void put(Map<ResourceLocation, String> map, ResourceLocation id, String json) {
        if (json.length() > OLD_MAX_JSON && !splitsMessages()) {
            TaczUi.LOGGER.warn("{} is too large to send to the players without TaCZ UI", id);
        } else {
            map.put(id, json);
        }
    }

    private static String allowList(String original, ResourceLocation gunId, Compatibility.Change change) {
        if (Compatibility.needsFullList(gunId, change)) return Compatibility.fullList(gunId).toString();
        // 足すだけなら、元のリスト（タグも使える）の後ろに並べる
        JsonArray list = original == null ? new JsonArray() : JsonParser.parseString(original).getAsJsonArray();
        change.add().forEach(id -> list.add(id.toString()));
        return list.toString();
    }

    private static String withSlots(String data, ResourceLocation gunId) {
        List<JsonElement> added = new ArrayList<>();
        JsonObject json = JsonParser.parseString(data).getAsJsonObject();
        JsonArray slots = GsonHelper.getAsJsonArray(json, SLOTS, new JsonArray()).deepCopy();
        for (AttachmentType type : AttachmentType.values()) {
            JsonElement name = new JsonPrimitive(type.name().toLowerCase(Locale.ROOT));
            if (Compatibility.opensSlot(gunId, type) && !slots.contains(name)) added.add(name);
        }
        if (added.isEmpty()) return data;
        added.forEach(slots::add);
        json.add(SLOTS, slots);
        return json.toString();
    }
}
