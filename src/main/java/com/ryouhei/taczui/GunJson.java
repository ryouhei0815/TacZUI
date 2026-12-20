package com.ryouhei.taczui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import net.minecraft.util.GsonHelper;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * 銃とアタッチメントのデータの JSON の操作。項目の場所は「bullet.extra_damage.damage_adjust.0.damage」のように書く（数字は配列の番号）。
 * 差分は JSON Merge Patch（RFC 7386）：書いた項目だけ上書きし、配列は丸ごと置き換え、null は項目を消す。
 */
public final class GunJson {
    private GunJson() {
    }

    @Nullable
    public static JsonElement get(JsonObject root, String path) {
        JsonElement current = root;
        for (String key : path.split("\\.")) {
            current = child(current, key);
            if (current == null) return null;
        }
        return current;
    }

    @Nullable
    private static JsonElement child(JsonElement parent, String key) {
        JsonElement child = null;
        if (parent.isJsonObject()) {
            child = parent.getAsJsonObject().get(key);
        } else if (parent.isJsonArray()) {
            int index = Integer.parseInt(key);
            child = index < parent.getAsJsonArray().size() ? parent.getAsJsonArray().get(index) : null;
        }
        return child == null || child.isJsonNull() ? null : child;
    }

    /** 途中のオブジェクトが無ければ作る */
    public static void set(Target target, JsonObject root, String path, JsonElement value) {
        JsonElement parent = root;
        String[] keys = path.split("\\.");
        StringBuilder walked = new StringBuilder();
        for (int i = 0; i < keys.length - 1; i++) {
            walked.append(i == 0 ? "" : ".").append(keys[i]);
            JsonElement next = child(parent, keys[i]);
            if (next == null) {
                next = target.newSection(root, walked.toString());
                parent.getAsJsonObject().add(keys[i], next);
            }
            parent = next;
        }
        String last = keys[keys.length - 1];
        if (parent.isJsonArray()) {
            parent.getAsJsonArray().set(Integer.parseInt(last), value);
        } else {
            parent.getAsJsonObject().add(last, value);
        }
    }

    public static void remove(JsonObject root, String path) {
        int dot = path.lastIndexOf('.');
        JsonElement parent = dot < 0 ? root : get(root, path.substring(0, dot));
        if (parent != null && parent.isJsonObject()) {
            parent.getAsJsonObject().remove(path.substring(dot + 1));
        }
    }

    /** ignite は true / false だけでも書ける。項目ごとに扱えるように、いつも {entity, block} の形にそろえる */
    static void normalizeIgnite(JsonObject data, String path) {
        JsonElement ignite = get(data, path);
        if (ignite != null && GsonHelper.isBooleanValue(ignite)) {
            JsonObject o = new JsonObject();
            o.add("entity", ignite);
            o.add("block", ignite);
            int dot = path.lastIndexOf('.');
            (dot < 0 ? data : get(data, path.substring(0, dot)).getAsJsonObject()).add("ignite", o);
        }
    }

    public static JsonObject merge(JsonObject base, JsonObject patch) {
        JsonObject result = base.deepCopy();
        mergeInto(result, patch);
        return result;
    }

    private static void mergeInto(JsonObject target, JsonObject patch) {
        for (Map.Entry<String, JsonElement> e : patch.entrySet()) {
            JsonElement value = e.getValue();
            if (value.isJsonNull()) {
                target.remove(e.getKey());
            } else if (value.isJsonObject()) {
                JsonElement old = target.get(e.getKey());
                JsonObject section = old != null && old.isJsonObject() ? old.getAsJsonObject() : new JsonObject();
                mergeInto(section, value.getAsJsonObject());
                target.add(e.getKey(), section);
            } else {
                target.add(e.getKey(), value.deepCopy());
            }
        }
    }

    /** merge(base, 結果) が target と同じになる最小の差分。変わっていなければ空 */
    public static JsonObject diff(JsonObject base, JsonObject target) {
        JsonObject patch = new JsonObject();
        for (Map.Entry<String, JsonElement> e : target.entrySet()) {
            JsonElement old = base.get(e.getKey());
            JsonElement value = e.getValue();
            if (same(old, value)) continue;
            if (value.isJsonObject()) {
                JsonObject inner = diff(old != null && old.isJsonObject() ? old.getAsJsonObject() : new JsonObject(), value.getAsJsonObject());
                if (inner.size() > 0) patch.add(e.getKey(), inner);
            } else {
                patch.add(e.getKey(), value.deepCopy());
            }
        }
        for (String key : base.keySet()) {
            if (!target.has(key)) patch.add(key, JsonNull.INSTANCE);
        }
        return patch;
    }

    /** 1 と 1.0 は同じとみなす */
    public static boolean same(@Nullable JsonElement a, @Nullable JsonElement b) {
        if (a == null || b == null || a.isJsonNull() || b.isJsonNull()) {
            return (a == null || a.isJsonNull()) && (b == null || b.isJsonNull());
        }
        if (GsonHelper.isNumberValue(a) && GsonHelper.isNumberValue(b)) {
            return a.getAsBigDecimal().compareTo(b.getAsBigDecimal()) == 0;
        }
        if (a.isJsonArray() && b.isJsonArray()) {
            JsonArray x = a.getAsJsonArray();
            JsonArray y = b.getAsJsonArray();
            if (x.size() != y.size()) return false;
            for (int i = 0; i < x.size(); i++) {
                if (!same(x.get(i), y.get(i))) return false;
            }
            return true;
        }
        if (a.isJsonObject() && b.isJsonObject()) {
            JsonObject x = a.getAsJsonObject();
            JsonObject y = b.getAsJsonObject();
            if (!x.keySet().equals(y.keySet())) return false;
            for (String key : x.keySet()) {
                if (!same(x.get(key), y.get(key))) return false;
            }
            return true;
        }
        return a.equals(b);
    }
}
