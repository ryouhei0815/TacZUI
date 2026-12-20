package com.ryouhei.taczui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.util.AllowAttachmentTagMatcher;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * どの銃にどのアタッチメントを付けられるかの変更。
 * ガンパックの許可リストは書き換えず、「この組は付けられる / 付けられない」だけを持ち、TaCZ の判定の最後に割り込ませる。
 * ID はどちらもアイテムのもの（例 tacz:ak47、tacz:scope_acog_ta31）。シングルではサーバー側とクライアント側で同じものを見る。
 */
public final class Compatibility {
    /** 1 つの銃の変更。add は付けられるようにしたもの、remove は付けられなくしたもの */
    public record Change(Set<ResourceLocation> add, Set<ResourceLocation> remove) {
        boolean isEmpty() {
            return add.isEmpty() && remove.isEmpty();
        }
    }

    /** 銃 → 変更。中身は書き換えず、変えるときは丸ごと入れ替える（どのスレッドからも読めるように） */
    private static volatile Map<ResourceLocation, Change> changes = Map.of();

    private Compatibility() {
    }

    public static Map<ResourceLocation, Change> changes() {
        return changes;
    }

    public static void replace(Map<ResourceLocation, Change> updated) {
        changes = Map.copyOf(updated);
    }

    /** 変更してあれば、付けられるかどうか。変更が無ければ null */
    @Nullable
    public static Boolean override(ResourceLocation gunId, ResourceLocation attachmentId) {
        Change change = changes.get(gunId);
        if (change == null) return null;
        if (change.add.contains(attachmentId)) return true;
        return change.remove.contains(attachmentId) ? false : null;
    }

    /** 付けられるようにした部品のために、銃に元は無い種類の枠を開けるか */
    public static boolean opensSlot(ResourceLocation gunId, AttachmentType type) {
        Change change = changes.get(gunId);
        return change != null && change.add.stream().anyMatch(id -> typeOf(id) == type);
    }

    @Nullable
    static AttachmentType typeOf(ResourceLocation attachmentId) {
        return TimelessAPI.getCommonAttachmentIndex(attachmentId).map(index -> index.getType()).orElse(null);
    }

    /** ガンパックの設定だけで付けられるか。許可リストに入っていても、銃にその種類の枠が無ければ付けられない */
    public static boolean original(ResourceLocation gunId, ResourceLocation attachmentId) {
        return hasSlot(gunId, typeOf(attachmentId)) && listed(gunId, attachmentId);
    }

    static boolean listed(ResourceLocation gunId, ResourceLocation attachmentId) {
        return AllowAttachmentTagMatcher.match0(Pair.of(gunId, attachmentId));
    }

    static boolean hasSlot(ResourceLocation gunId, @Nullable AttachmentType type) {
        return type != null && TimelessAPI.getCommonGunIndex(gunId).map(index -> index.getGunData().getAllowAttachments())
                .map(types -> types.contains(type)).orElse(false);
    }

    public static boolean allowed(ResourceLocation gunId, ResourceLocation attachmentId) {
        Boolean override = override(gunId, attachmentId);
        return override != null ? override : original(gunId, attachmentId);
    }

    /**
     * TaCZ の許可リストの判定に割り込ませる答え。割り込まなくてよければ null。
     * 元は無い枠を開けたときは、許可リストに載っているだけだった同じ種類の部品まで付かないようにする。
     */
    @Nullable
    public static Boolean verdict(ResourceLocation gunId, ResourceLocation attachmentId) {
        Boolean override = override(gunId, attachmentId);
        if (override != null || !changes.containsKey(gunId)) return override;
        AttachmentType type = typeOf(attachmentId);
        return type != null && opensSlot(gunId, type) && !hasSlot(gunId, type) ? false : null;
    }

    /**
     * 許可リストを丸ごと書き直さないと表せない変更か。
     * 外したものがあるときと、元は無い枠を開けたとき（元のリストに載っていた同じ種類の部品まで付いてしまう）。
     */
    public static boolean needsFullList(ResourceLocation gunId, Change change) {
        return !change.remove.isEmpty() || change.add.stream().anyMatch(id -> !hasSlot(gunId, typeOf(id)));
    }

    /** 今付けられるものを全部並べた許可リスト */
    public static JsonArray fullList(ResourceLocation gunId) {
        Set<ResourceLocation> allowed = new TreeSet<>();
        TimelessAPI.getAllCommonAttachmentIndex().stream().map(Map.Entry::getKey).filter(id -> allowed(gunId, id)).forEach(allowed::add);
        JsonArray list = toJson(allowed);
        // アダプター（1.2.0 以降）はアタッチメントではなく、リストのグループ名で決まる
        Set<String> original = CommonAssetsManager.get().getAllowAttachmentTags(gunId);
        if (original != null) {
            original.stream().filter(tag -> tag.matches("#[^:]+:adapter/.*")).forEach(list::add);
        }
        return list;
    }

    /** この銃またはアタッチメントに関わる変更があるか */
    public static boolean isChanged(Target target, ResourceLocation itemId) {
        if (target == Target.GUN) return changes.containsKey(itemId);
        return changes.values().stream().anyMatch(c -> c.add.contains(itemId) || c.remove.contains(itemId));
    }

    /** 1 つの組を変えた後の内容。元の設定と同じになるなら、変更の記録を消す */
    static Map<ResourceLocation, Change> with(Map<ResourceLocation, Change> before, ResourceLocation gunId, ResourceLocation attachmentId, boolean allowed) {
        Map<ResourceLocation, Change> updated = new TreeMap<>(before);
        Change change = copyWithout(before.getOrDefault(gunId, new Change(Set.of(), Set.of())), attachmentId);
        if (allowed != original(gunId, attachmentId)) {
            (allowed ? change.add : change.remove).add(attachmentId);
        }
        put(updated, gunId, change);
        return updated;
    }

    private static Change copyWithout(Change change, ResourceLocation attachmentId) {
        Change copy = new Change(new TreeSet<>(change.add), new TreeSet<>(change.remove));
        copy.add.remove(attachmentId);
        copy.remove.remove(attachmentId);
        return copy;
    }

    private static void put(Map<ResourceLocation, Change> map, ResourceLocation gunId, Change change) {
        if (change.isEmpty()) {
            map.remove(gunId);
        } else {
            map.put(gunId, change);
        }
    }

    // ---- 保存ファイル ----

    static JsonObject toJson() {
        JsonObject root = new JsonObject();
        new TreeMap<>(changes).forEach((gunId, change) -> {
            JsonObject o = new JsonObject();
            o.add("add", toJson(change.add));
            o.add("remove", toJson(change.remove));
            root.add(gunId.toString(), o);
        });
        return root;
    }

    static JsonArray toJson(Set<ResourceLocation> ids) {
        JsonArray array = new JsonArray();
        new TreeSet<>(ids).forEach(id -> array.add(id.toString()));
        return array;
    }

    static Map<ResourceLocation, Change> fromJson(JsonObject root) {
        Map<ResourceLocation, Change> loaded = new TreeMap<>();
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            JsonObject o = GsonHelper.convertToJsonObject(e.getValue(), e.getKey());
            Change change = new Change(ids(o, "add"), ids(o, "remove"));
            change.remove.removeAll(change.add);
            put(loaded, id(e.getKey()), change);
        }
        return loaded;
    }

    private static Set<ResourceLocation> ids(JsonObject o, String key) {
        Set<ResourceLocation> ids = new TreeSet<>();
        for (JsonElement e : GsonHelper.getAsJsonArray(o, key, new JsonArray())) {
            ids.add(id(GsonHelper.convertToString(e, key)));
        }
        return ids;
    }

    private static ResourceLocation id(String text) {
        ResourceLocation id = ResourceLocation.tryParse(text);
        if (id == null) throw new JsonParseException("Invalid id: " + text);
        return id;
    }

    // ---- 通信 ----

    public static void write(FriendlyByteBuf buf, Map<ResourceLocation, Change> map) {
        buf.writeMap(map, FriendlyByteBuf::writeResourceLocation, (b, change) -> {
            b.writeCollection(change.add, FriendlyByteBuf::writeResourceLocation);
            b.writeCollection(change.remove, FriendlyByteBuf::writeResourceLocation);
        });
    }

    public static Map<ResourceLocation, Change> read(FriendlyByteBuf buf) {
        return buf.readMap(FriendlyByteBuf::readResourceLocation, b -> new Change(
                b.readCollection(n -> new TreeSet<>(), FriendlyByteBuf::readResourceLocation),
                b.readCollection(n -> new TreeSet<>(), FriendlyByteBuf::readResourceLocation)));
    }
}
