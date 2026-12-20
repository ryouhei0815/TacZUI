package com.ryouhei.taczui.client;

import com.google.gson.JsonObject;
import com.ryouhei.taczui.Compatibility;
import com.ryouhei.taczui.DataKey;
import com.ryouhei.taczui.GunOverrides;
import com.ryouhei.taczui.Target;
import com.ryouhei.taczui.network.GunEntry;
import com.ryouhei.taczui.network.TaczUiNetwork;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 一覧画面と編集画面が共有する内容。一覧に戻っても、適用前の入力は残る */
final class EditorSession {
    private static final long STATUS_MS = 8000;

    /** 編集用の画面が、サーバーからの知らせを受け取る窓口 */
    interface View {
        EditorSession session();

        /** key の内容が届いた、または変わった */
        void onDetail(DataKey key);

        /** 付けられる相手が変わった */
        void onCompatibility();

        /** プリセットの一覧が届いた */
        default void onPresets(List<GunOverrides.Preset> presets) {
        }
    }

    /** 編集画面を開いた、戻り先の画面 */
    interface Parent {
        EditorSession session();

        void returnFrom(GunEntry entry);
    }

    /** 種類に合った編集画面 */
    Screen editor(Parent parent, GunEntry entry) {
        clearStatus();
        return entry.dataId().target() == Target.RECIPE ? new RecipeScreen(parent, entry) : new GunEditScreen(parent, entry);
    }

    /** 銃またはアタッチメントのアイテム 1 種類 */
    private record ItemKey(Target target, ResourceLocation id) {
    }

    /** 付けられる相手を変えた 1 回の操作（相手の ID → 付けられるか） */
    record AllowedStep(Map<ResourceLocation, Boolean> before, Map<ResourceLocation, Boolean> after) {
    }

    /** 付けられる相手を変えた履歴。新しい操作ほど前にある。一覧を閉じるまで残る */
    static final class AllowedHistory {
        final Deque<AllowedStep> undo = new ArrayDeque<>();
        final Deque<AllowedStep> redo = new ArrayDeque<>();
    }

    final List<GunEntry> entries;
    private final Map<DataKey, Draft> drafts = new HashMap<>();
    private final Map<ItemKey, ItemStack> icons = new HashMap<>();
    private final Map<ItemKey, AllowedHistory> allowedHistory = new HashMap<>();
    @Nullable
    private Component status;
    private long statusUntil;

    EditorSession(List<GunEntry> entries) {
        this.entries = new ArrayList<>(entries);
    }

    /** 変更の有無などが更新された、最新の行 */
    GunEntry latest(GunEntry entry) {
        return entries.stream().filter(e -> e.dataId().equals(entry.dataId()) && e.itemId().equals(entry.itemId())).findFirst().orElse(entry);
    }

    @Nullable
    Draft draft(DataKey key) {
        return drafts.get(key);
    }

    void request(DataKey key) {
        if (!drafts.containsKey(key)) {
            TaczUiNetwork.CHANNEL.sendToServer(new TaczUiNetwork.SelectMessage(key));
        }
    }

    void putDetail(DataKey key, JsonObject base, JsonObject patch) {
        drafts.put(key, new Draft(key.target(), base, patch, drafts.get(key)));
        entries.replaceAll(e -> e.dataId().equals(key) ? e.withChanged(patch.size() > 0) : e);
    }

    /** 性能か、付けられる相手を変えてあるか */
    boolean changed(GunEntry entry) {
        return entry.changed() || entry.dataId().target() != Target.RECIPE && Compatibility.isChanged(entry.dataId().target(), entry.itemId());
    }

    /** まだ適用していない変更があるか */
    boolean edited(GunEntry entry) {
        Draft draft = drafts.get(entry.dataId());
        return draft != null && draft.edited();
    }

    AllowedHistory allowedHistory(GunEntry entry) {
        return allowedHistory.computeIfAbsent(new ItemKey(entry.dataId().target(), entry.itemId()), k -> new AllowedHistory());
    }

    /** Ctrl（Mac では Cmd）を押しながらのキーか。Shift の有無も合っていること */
    static boolean isShortcut(int keyCode, int modifiers, int wanted, boolean shift) {
        int control = Minecraft.ON_OSX ? GLFW.GLFW_MOD_SUPER : GLFW.GLFW_MOD_CONTROL;
        return keyCode == wanted && (modifiers & control) != 0 && (modifiers & GLFW.GLFW_MOD_ALT) == 0
                && ((modifiers & GLFW.GLFW_MOD_SHIFT) != 0) == shift;
    }

    static boolean isUndo(int keyCode, int modifiers) {
        return isShortcut(keyCode, modifiers, GLFW.GLFW_KEY_Z, false);
    }

    /** Ctrl+Shift+Z。Ctrl+Y でもよい */
    static boolean isRedo(int keyCode, int modifiers) {
        return isShortcut(keyCode, modifiers, GLFW.GLFW_KEY_Z, true) || isShortcut(keyCode, modifiers, GLFW.GLFW_KEY_Y, false);
    }

    void showStatus(Component text) {
        status = text;
        statusUntil = System.currentTimeMillis() + STATUS_MS;
    }

    /** 別の画面に移ったら、前の画面の知らせは消す */
    void clearStatus() {
        status = null;
    }

    /** 表示する知らせ。無ければ null */
    @Nullable
    Component status() {
        return System.currentTimeMillis() < statusUntil ? status : null;
    }

    static Component name(GunEntry entry) {
        return entry.result().isEmpty() ? Component.translatable(entry.nameKey()) : entry.result().getHoverName();
    }

    ItemStack icon(GunEntry entry) {
        if (!entry.result().isEmpty()) return entry.result();
        return icons.computeIfAbsent(new ItemKey(entry.dataId().target(), entry.itemId()), k ->
                k.target == Target.GUN ? GunItemBuilder.create().setId(k.id).build() : AttachmentItemBuilder.create().setId(k.id).build());
    }
}
