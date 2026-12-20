package com.ryouhei.taczui.client;

import com.ryouhei.taczui.DataKey;
import com.ryouhei.taczui.GunOverrides;
import com.ryouhei.taczui.network.TaczUiNetwork;
import com.ryouhei.taczui.network.TaczUiNetwork.PresetAction;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** プリセット：設定一式に名前を付けて保存し、切り替える画面 */
final class PresetScreen extends Screen implements EditorSession.View {
    private static final int MARGIN = 8;
    private static final int LIST_Y = 58;
    private static final int ROW = 22;

    /** 確かめている最中の操作。同じボタンをもう一度押すと実行する */
    private record Confirm(PresetAction action, String name) {
    }

    private final GunListScreen parent;
    private final EditorSession session;
    private List<GunOverrides.Preset> presets = List.of();
    private String name = "";
    private EditBox nameBox;
    private Button saveButton;
    private int scroll;
    @Nullable
    private Confirm confirm;

    PresetScreen(GunListScreen parent) {
        super(Component.translatable("taczui.preset.title"));
        this.parent = parent;
        this.session = parent.session();
        send(PresetAction.LIST, "");
    }

    @Override
    public EditorSession session() {
        return session;
    }

    @Override
    public void onDetail(DataKey key) {
    }

    @Override
    public void onCompatibility() {
    }

    @Override
    public void onPresets(List<GunOverrides.Preset> updated) {
        presets = updated;
        rebuildWidgets();
    }

    private static void send(PresetAction action, String name) {
        TaczUiNetwork.CHANNEL.sendToServer(new TaczUiNetwork.PresetMessage(action, name));
    }

    private boolean exists(String preset) {
        return presets.stream().anyMatch(p -> p.name().equals(preset));
    }

    // ---- 配置 ----

    private int listWidth() {
        return Math.min(width - MARGIN * 2, 400);
    }

    private int left() {
        return (width - listWidth()) / 2;
    }

    private int rows() {
        return Math.max(1, (height - 36 - LIST_Y) / ROW);
    }

    @Override
    protected void init() {
        addRenderableWidget(UiButton.of(Component.translatable("taczui.screen.back"), b -> onClose()).icon(Ui.Icon.BACK).bounds(MARGIN, 4, 90, 18).build());
        int saveWidth = 110;
        nameBox = new UiField(font, left() + 1, 32, listWidth() - saveWidth - 6, 16, Component.translatable("taczui.preset.name"));
        nameBox.setMaxLength(40);
        nameBox.setHint(Component.translatable("taczui.preset.name"));
        nameBox.setValue(name);
        nameBox.setResponder(text -> {
            name = text;
            confirm = null;
            updateSave();
        });
        addRenderableWidget(nameBox);
        saveButton = addRenderableWidget(UiButton.of(Component.empty(), b -> {
            String trimmed = name.trim();
            if (exists(trimmed)) {
                confirmThen(PresetAction.SAVE, trimmed);
            } else {
                send(PresetAction.SAVE, trimmed);
            }
        }).icon(Ui.Icon.PRESET).style(UiButton.Style.BRASS).bounds(left() + listWidth() - saveWidth, 31, saveWidth, 18).tooltip(Tooltip.create(Component.translatable("taczui.preset.save.tooltip"))).build());
        updateSave();

        scroll = Mth.clamp(scroll, 0, Math.max(0, presets.size() - rows()));
        for (int i = 0; i < Math.min(rows(), presets.size() - scroll); i++) {
            GunOverrides.Preset preset = presets.get(scroll + i);
            int y = LIST_Y + i * ROW + 2;
            int right = left() + listWidth() - 4;
            addAction(PresetAction.DELETE, preset, right - 62, y);
            Button load = addAction(PresetAction.LOAD, preset, right - 62 * 2 - 3, y);
            load.active = preset.size() >= 0;
        }
    }

    private Button addAction(PresetAction action, GunOverrides.Preset preset, int x, int y) {
        boolean confirming = new Confirm(action, preset.name()).equals(confirm);
        String key = action == PresetAction.LOAD ? "load" : "delete";
        Component label = confirming ? Component.translatable("taczui.preset.confirm").withStyle(ChatFormatting.YELLOW) : Component.translatable("taczui.preset." + key);
        return addRenderableWidget(UiButton.of(label, b -> confirmThen(action, preset.name()))
                .icon(action == PresetAction.LOAD ? Ui.Icon.CHECK : Ui.Icon.TRASH).style(action == PresetAction.LOAD ? UiButton.Style.STEEL : UiButton.Style.RUST)
                .bounds(x, y, 62, 18)
                .tooltip(Tooltip.create(Component.translatable("taczui.preset." + key + ".tooltip"))).build());
    }

    private void confirmThen(PresetAction action, String preset) {
        Confirm asked = new Confirm(action, preset);
        if (asked.equals(confirm)) {
            confirm = null;
            send(action, preset);
        } else {
            confirm = asked;
        }
        rebuildWidgets();
    }

    private void updateSave() {
        String trimmed = name.trim();
        saveButton.active = !trimmed.isEmpty();
        boolean confirming = new Confirm(PresetAction.SAVE, trimmed).equals(confirm);
        saveButton.setMessage(confirming ? Component.translatable("taczui.preset.confirm_overwrite").withStyle(ChatFormatting.YELLOW)
                : Component.translatable(exists(trimmed) ? "taczui.preset.overwrite" : "taczui.preset.save"));
    }

    // ---- 操作 ----

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int next = Mth.clamp(scroll - (int) Math.signum(delta), 0, Math.max(0, presets.size() - rows()));
        if (next != scroll) {
            scroll = next;
            rebuildWidgets();
        }
        return true;
    }

    @Override
    public void tick() {
        nameBox.tick();
    }

    @Override
    public void onClose() {
        session.clearStatus();
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- 表示 ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        Ui.enableBlend();
        Ui.header(g, width);
        int visible = Math.min(rows(), presets.size() - scroll);
        Ui.mat(g, left() - 6, LIST_Y - 6, left() + listWidth() + 6, LIST_Y + rows() * ROW + 6);
        for (int i = 0; i < visible; i++) {
            Ui.row(g, left(), LIST_Y + i * ROW, left() + listWidth(), LIST_Y + (i + 1) * ROW, i, false);
        }
        super.render(g, mouseX, mouseY, partialTick);
        Component status = session.status();
        Ui.text(g, font, status != null ? status : title, MARGIN + 98, 10, width - MARGIN * 2 - 98, Ui.TEXT);
        for (int i = 0; i < visible; i++) {
            GunOverrides.Preset preset = presets.get(scroll + i);
            boolean auto = preset.name().equals(GunOverrides.AUTO_BACKUP);
            Component label = auto ? Component.translatable("taczui.preset.auto").withStyle(ChatFormatting.AQUA) : Component.literal(preset.name());
            Component size = preset.size() < 0 ? Component.translatable("taczui.preset.unreadable").withStyle(ChatFormatting.RED)
                    : Component.translatable("taczui.preset.size", preset.size());
            int y = LIST_Y + i * ROW + 7;
            int sizeX = left() + listWidth() - 4 - 130 - 60;
            Ui.text(g, font, label, left() + 6, y, sizeX - left() - 12, Ui.TEXT);
            Ui.text(g, font, size, sizeX, y, 56, Ui.SUB_TEXT);
        }
        if (presets.isEmpty()) {
            Ui.centered(g, font, Component.translatable("taczui.preset.empty"), width / 2, LIST_Y + 20, listWidth() - 12, Ui.SUB_TEXT);
        }
        Ui.text(g, font, Component.translatable("taczui.preset.help"), left(), height - 18, listWidth(), Ui.SUB_TEXT);
    }
}
