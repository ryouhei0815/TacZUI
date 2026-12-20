package com.ryouhei.taczui.client;

import com.ryouhei.taczui.Compatibility;
import com.ryouhei.taczui.DataKey;
import com.ryouhei.taczui.Target;
import com.ryouhei.taczui.network.GunEntry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 元の設定から変えたものを全部並べる画面。押すとその編集画面が開く */
final class ChangesScreen extends Screen implements EditorSession.View, EditorSession.Parent {
    private static final int MARGIN = 8;
    private static final int TOP = 38;
    private static final int LINE = 11;
    private static final int HEADER = 20;

    /** 1 つの銃・部品・レシピの変更。y は一覧の先頭からの位置 */
    private record Block(GunEntry entry, List<FormattedCharSequence> lines, int y, int height) {
    }

    private final GunListScreen parent;
    private final EditorSession session;
    private List<Block> blocks = List.of();
    private double scroll;
    private boolean draggingScrollbar;

    ChangesScreen(GunListScreen parent) {
        super(Component.translatable("taczui.change.title"));
        this.parent = parent;
        this.session = parent.session();
        session.entries.stream().filter(GunEntry::changed).map(GunEntry::dataId).distinct().forEach(session::request);
    }

    @Override
    public EditorSession session() {
        return session;
    }

    @Override
    public void onDetail(DataKey key) {
        refresh();
    }

    @Override
    public void onCompatibility() {
        refresh();
    }

    @Override
    public void returnFrom(GunEntry entry) {
        session.clearStatus();
        minecraft.setScreen(this);
    }

    private void refresh() {
        List<Block> updated = new ArrayList<>();
        Set<DataKey> described = new HashSet<>();
        int y = 0;
        for (GunEntry entry : session.entries) {
            if (!session.changed(entry)) continue;
            List<Component> text = new ArrayList<>();
            // 同じデータを使うものがいくつもあるときは、最初の 1 つにだけ性能の変更を書く
            if (entry.changed() && described.add(entry.dataId())) {
                Draft draft = session.draft(entry.dataId());
                if (draft == null) {
                    text.add(Component.translatable("taczui.change.loading"));
                } else {
                    text.addAll(ChangeText.describe(entry.dataId().target(), draft.base, draft.saved));
                }
            }
            if (entry.dataId().target() == Target.GUN) {
                Compatibility.Change change = Compatibility.changes().get(entry.itemId());
                if (change != null) {
                    change.add().forEach(id -> text.add(part("taczui.change.allowed", id, ChatFormatting.GREEN)));
                    change.remove().forEach(id -> text.add(part("taczui.change.disallowed", id, ChatFormatting.RED)));
                }
            }
            if (text.isEmpty()) continue;
            List<FormattedCharSequence> lines = new ArrayList<>();
            text.forEach(t -> lines.addAll(font.split(t, listWidth() - 36)));
            int height = HEADER + lines.size() * LINE + 4;
            updated.add(new Block(entry, lines, y, height));
            y += height;
        }
        blocks = updated;
        scroll = Mth.clamp(scroll, 0, maxScroll());
    }

    private Component part(String key, ResourceLocation id, ChatFormatting color) {
        Component name = session.entries.stream().filter(e -> e.dataId().target() == Target.ATTACHMENT && e.itemId().equals(id))
                .findFirst().map(EditorSession::name).orElse(Component.literal(id.toString()));
        return Component.translatable(key, name).withStyle(color);
    }

    // ---- 配置 ----

    private int listWidth() {
        return Math.min(width - MARGIN * 2, 440);
    }

    private int left() {
        return (width - listWidth()) / 2;
    }

    private int bottom() {
        return height - MARGIN - 8;
    }

    private int contentHeight() {
        return blocks.isEmpty() ? 0 : blocks.get(blocks.size() - 1).y + blocks.get(blocks.size() - 1).height;
    }

    private int maxScroll() {
        return Math.max(0, contentHeight() - (bottom() - TOP));
    }

    @Override
    protected void init() {
        addRenderableWidget(UiButton.of(Component.translatable("taczui.screen.back"), b -> onClose()).icon(Ui.Icon.BACK).bounds(MARGIN, 4, 90, 18).build());
        refresh();
    }

    // ---- 操作 ----

    @Nullable
    private Block blockAt(double mouseX, double mouseY) {
        if (mouseX < left() || mouseX >= left() + listWidth() - 8 || mouseY < TOP || mouseY >= bottom()) return null;
        double y = mouseY - TOP + scroll;
        return blocks.stream().filter(b -> y >= b.y && y < b.y + b.height).findFirst().orElse(null);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        Block block = blockAt(mouseX, mouseY);
        if (button == 0 && block != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            minecraft.setScreen(session.editor(this, block.entry));
            return true;
        }
        if (button == 0 && maxScroll() > 0 && mouseX >= left() + listWidth() - 8 && mouseX < left() + listWidth() && mouseY >= TOP && mouseY < bottom()) {
            draggingScrollbar = true;
            dragTo(mouseY);
            return true;
        }
        return false;
    }

    private int thumbHeight() {
        int view = bottom() - TOP;
        return Math.max(12, view * view / Math.max(view, contentHeight()));
    }

    private void dragTo(double mouseY) {
        int thumb = thumbHeight();
        scroll = Mth.clamp((mouseY - TOP - thumb / 2.0) / (bottom() - TOP - thumb) * maxScroll(), 0, maxScroll());
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!draggingScrollbar) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        dragTo(mouseY);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingScrollbar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        scroll = Mth.clamp(scroll - delta * LINE * 3, 0, maxScroll());
        return true;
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
        Ui.mat(g, left() - 6, TOP - 8, left() + listWidth() + 6, bottom() + 8);
        super.render(g, mouseX, mouseY, partialTick);
        g.drawString(font, Component.empty().append(title).append(" (" + blocks.size() + ")"), MARGIN + 98, 10, Ui.TEXT);
        int right = left() + listWidth();
        if (blocks.isEmpty()) {
            Ui.centered(g, font, Component.translatable("taczui.change.empty"), width / 2, TOP + 20, listWidth(), Ui.SUB_TEXT);
            return;
        }
        Block hovered = blockAt(mouseX, mouseY);
        g.enableScissor(left(), TOP, right, bottom());
        for (Block block : blocks) {
            int y = TOP + block.y - (int) scroll;
            if (y + block.height < TOP || y > bottom()) continue;
            Ui.card(g, left(), y, right - 9, y + block.height - 2, block == hovered, false);
            Ui.slot(g, left() + 3, y + 2);
            g.renderItem(session.icon(block.entry), left() + 4, y + 3);
            Component kind = Component.translatable("taczui.target." + block.entry.dataId().target().folder).withStyle(ChatFormatting.GRAY);
            Component name = Component.empty().append(EditorSession.name(block.entry)).append(" ").append(kind);
            Ui.text(g, font, name, left() + 24, y + 6, listWidth() - 40, Ui.CHANGED);
            for (int i = 0; i < block.lines.size(); i++) {
                g.drawString(font, block.lines.get(i), left() + 24, y + HEADER + i * LINE, Ui.TEXT);
            }
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            Ui.scrollbar(g, right - Ui.SCROLLBAR, TOP, bottom(), scroll / maxScroll(), thumbHeight());
        }
    }
}
