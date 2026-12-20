package com.ryouhei.taczui.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ryouhei.taczui.GunJson;
import com.ryouhei.taczui.Target;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** 1 つのデータの編集中の内容 */
final class Draft {
    final Target target;
    /** 変更前の内容 */
    final JsonObject base;
    /** 保存済みの内容 */
    final JsonObject saved;
    JsonObject working;
    /** 値として使えない入力（場所 → 入力した文字）。直すまで適用できない */
    final Map<String, String> bad = new HashMap<>();
    /** 変える前の working。新しいものほど前にある */
    private final Deque<JsonObject> undo;
    private final Deque<JsonObject> redo;
    /** 最後に記録した working の写し */
    private JsonObject recorded;
    /** 直前の記録が入力欄によるものなら、その場所。同じ欄に続けて打った文字は 1 回の操作とみなす */
    @Nullable
    private String lastEdited;

    /** @param previous 同じデータをこれまで編集していた内容。戻す・やり直すの履歴を引き継ぐ */
    Draft(Target target, JsonObject base, JsonObject patch, @Nullable Draft previous) {
        this.target = target;
        this.base = base;
        this.saved = GunJson.merge(base, patch);
        this.working = saved.deepCopy();
        this.recorded = saved.deepCopy();
        this.undo = previous == null ? new ArrayDeque<>() : previous.undo;
        this.redo = previous == null ? new ArrayDeque<>() : previous.redo;
        // 適用しただけなら、中身は同じなので何も足さない
        if (previous != null && GunJson.diff(saved, previous.recorded).size() > 0) {
            undo.push(previous.recorded);
            redo.clear();
        }
    }

    /** working が変わっていれば、戻せるように記録する */
    void record(@Nullable String editedPath) {
        if (!GunJson.same(recorded, working)) {
            if (editedPath == null || !editedPath.equals(lastEdited)) {
                undo.push(recorded);
            }
            recorded = working.deepCopy();
            redo.clear();
            lastEdited = editedPath;
        } else if (editedPath == null) {
            lastEdited = null;
        }
    }

    boolean canUndo() {
        return !undo.isEmpty();
    }

    boolean canRedo() {
        return !redo.isEmpty();
    }

    void undo() {
        move(undo, redo);
    }

    void redo() {
        move(redo, undo);
    }

    private void move(Deque<JsonObject> from, Deque<JsonObject> to) {
        if (from.isEmpty()) return;
        to.push(recorded);
        recorded = from.pop();
        working = recorded.deepCopy();
        lastEdited = null;
        bad.clear();
    }

    boolean edited() {
        return !bad.isEmpty() || GunJson.diff(saved, working).size() > 0;
    }

    boolean differsFromBase() {
        return !bad.isEmpty() || GunJson.diff(base, working).size() > 0;
    }

    /** 書かれていなければ TaCZ の既定値 */
    @Nullable
    JsonElement value(JsonObject data, String path) {
        JsonElement value = GunJson.get(data, path);
        return value != null ? value : target.defaultValue(path);
    }

    boolean changed(String path) {
        return bad.containsKey(path) || !GunJson.same(value(base, path), value(working, path));
    }

    void reset(String path) {
        bad.keySet().removeIf(p -> p.equals(path) || p.startsWith(path + "."));
        JsonElement old = GunJson.get(base, path);
        if (old != null) {
            GunJson.set(target, working, path, old.deepCopy());
        } else {
            GunJson.remove(working, path);
        }
    }
}
