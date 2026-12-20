package com.ryouhei.taczui.client;

import com.google.gson.JsonObject;
import com.ryouhei.taczui.DataKey;
import com.ryouhei.taczui.GunJson;
import com.ryouhei.taczui.Target;
import com.ryouhei.taczui.network.GunEntry;
import com.ryouhei.taczui.network.TaczUiNetwork;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;

/** 1 つのデータを編集し、「適用して保存」でまとめて反映する画面の土台。戻す・やり直すもここで扱う */
abstract class DraftScreen extends Screen implements EditorSession.View {
    static final int MARGIN = 8;

    final EditorSession.Parent parent;
    final EditorSession session;
    final Target target;
    GunEntry entry;
    Button applyButton;
    Button resetButton;
    private Button undoButton;
    private Button redoButton;

    DraftScreen(EditorSession.Parent parent, GunEntry entry) {
        super(EditorSession.name(entry));
        this.parent = parent;
        this.session = parent.session();
        this.entry = session.latest(entry);
        this.target = entry.dataId().target();
        session.request(entry.dataId());
    }

    /** 編集中の内容に合わせて、入力欄などを作り直す */
    abstract void rebuildFields(boolean keepScroll);

    @Override
    public EditorSession session() {
        return session;
    }

    @Nullable
    final Draft draft() {
        return session.draft(entry.dataId());
    }

    /** 下に並ぶ 4 つのボタン */
    final void addDraftButtons() {
        int available = width - MARGIN * 2;
        int buttonWidth = Math.min(110, (available - 9) / 4);
        int y = height - 25;
        undoButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.compat.undo"), b -> undo())
                .icon(Ui.Icon.UNDO).bounds(MARGIN, y, buttonWidth, 20).tooltip(Tooltip.create(Component.translatable("taczui.screen.undo.tooltip"))).build());
        redoButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.compat.redo"), b -> redo())
                .icon(Ui.Icon.REDO).bounds(MARGIN + buttonWidth + 3, y, buttonWidth, 20).tooltip(Tooltip.create(Component.translatable("taczui.screen.redo.tooltip"))).build());
        resetButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.screen.reset"), b -> reset())
                .icon(Ui.Icon.RESET).bounds(width - MARGIN - buttonWidth * 2 - 3, y, buttonWidth, 20).build());
        applyButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.screen.apply"), b -> apply())
                .icon(Ui.Icon.CHECK).style(UiButton.Style.BRASS).bounds(width - MARGIN - buttonWidth, y, buttonWidth, 20).build());
    }

    /** 値が変わるたびに呼ぶ。editedPath は入力欄で変えたときの場所 */
    final void updateButtons(@Nullable String editedPath) {
        Draft draft = draft();
        if (draft != null) draft.record(editedPath);
        undoButton.active = draft != null && draft.canUndo();
        redoButton.active = draft != null && draft.canRedo();
        applyButton.active = draft != null && draft.bad.isEmpty() && draft.edited();
        resetButton.active = draft != null && (draft.differsFromBase() || draft.edited());
    }

    final void apply() {
        Draft draft = draft();
        if (draft == null || !draft.bad.isEmpty() || !draft.edited()) return;
        String patch = GunJson.diff(draft.base, draft.working).toString();
        if (patch.getBytes(StandardCharsets.UTF_8).length > TaczUiNetwork.MAX_PATCH_BYTES) {
            session.showStatus(Component.translatable("taczui.message.too_large").withStyle(s -> s.withColor(Ui.ERROR)));
            return;
        }
        TaczUiNetwork.CHANNEL.sendToServer(new TaczUiNetwork.SetMessage(entry.dataId(), patch));
    }

    private void undo() {
        if (draft() == null) return;
        draft().undo();
        rebuildFields(true);
    }

    private void redo() {
        if (draft() == null) return;
        draft().redo();
        rebuildFields(true);
    }

    private void reset() {
        Draft draft = draft();
        if (draft == null) return;
        if (GunJson.diff(draft.base, draft.saved).size() > 0) {
            TaczUiNetwork.CHANNEL.sendToServer(new TaczUiNetwork.SetMessage(entry.dataId(), "{}"));
        } else {
            session.putDetail(entry.dataId(), draft.base, new JsonObject());
            rebuildFields(true);
        }
    }

    /** 開いたとき、保存が終わったとき、他の OP が変えたときに届く */
    @Override
    public void onDetail(DataKey key) {
        if (key.equals(entry.dataId())) {
            entry = session.latest(entry);
            rebuildFields(true);
        }
    }

    @Override
    public void onCompatibility() {
        // この画面の表示には関わらない
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (EditorSession.isUndo(keyCode, modifiers)) {
            undo();
            return true;
        }
        if (EditorSession.isRedo(keyCode, modifiers)) {
            redo();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** 元の画面に戻る。Esc でも同じ */
    @Override
    public void onClose() {
        parent.returnFrom(entry);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
