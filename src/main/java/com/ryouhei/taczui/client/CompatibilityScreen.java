package com.ryouhei.taczui.client;

import com.ryouhei.taczui.Compatibility;
import com.ryouhei.taczui.DataKey;
import com.ryouhei.taczui.Target;
import com.ryouhei.taczui.network.GunEntry;
import com.ryouhei.taczui.network.TaczUiNetwork;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 付けられる相手の編集画面。アタッチメントから開くと銃が、銃から開くとアタッチメントが並ぶ。
 * 上のスロットを押すと外れ、下のインベントリにあるものを押すと加わる。アイテムは減らない。
 * 操作するたびに反映と保存をし、「一つ戻す」「やり直す」で 1 操作ずつ行き来できる。
 */
public final class CompatibilityScreen extends Screen implements EditorSession.View {
    private static final int MARGIN = 8;
    private static final int SLOT = Ui.SLOT;
    private static final int PANEL_Y = 27;
    private static final int LIST_Y = PANEL_Y + 16;
    private static final int INVENTORY_HEIGHT = SLOT * 4 + 4;

    private final GunEditScreen parent;
    private final EditorSession session;
    private final GunEntry entry;
    /** 並べる相手の種類 */
    private final Target other;
    /**
     * 上に並べる 1 つ。
     *
     * @param original ガンパックの設定で付けられるか
     * @param on       今付けられるか
     */
    private record Slot(GunEntry entry, boolean original, boolean on) {
        private boolean changed() {
            return original != on;
        }
    }

    /** コピーした一覧。銃の一覧とアタッチメントの一覧は別々に持つ */
    private record Copied(Component from, Set<ResourceLocation> ids) {
    }

    private static final Map<Target, Copied> CLIPBOARD = new EnumMap<>(Target.class);
    private static final long REPLY_TIMEOUT_MS = 3000;

    private final EditorSession.AllowedHistory history;
    /** サーバーに送って、まだ返事が来ていない変更。続けて操作しても順番が崩れないように、先に画面へ反映する */
    private final Map<ResourceLocation, Boolean> sent = new HashMap<>();
    private long lastSent;
    private List<GunEntry> candidates = List.of();
    /** 付けられるもの。その後ろに、外したもの（押すと戻せる） */
    private List<Slot> shown = List.of();
    private int allowedCount;
    private int scrollRow;
    private final List<TypeButton> typeButtons = new ArrayList<>();
    private Button removeAllButton;
    private Button restoreButton;
    private Button undoButton;
    private Button redoButton;
    private Button pasteButton;

    CompatibilityScreen(GunEditScreen parent, EditorSession session, GunEntry entry) {
        super(EditorSession.name(entry));
        this.parent = parent;
        this.session = session;
        this.entry = entry;
        this.other = entry.dataId().target() == Target.GUN ? Target.ATTACHMENT : Target.GUN;
        this.history = session.allowedHistory(entry);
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

    // ---- 内容 ----

    private ResourceLocation gunId(ResourceLocation otherId) {
        return other == Target.GUN ? otherId : entry.itemId();
    }

    private ResourceLocation attachmentId(ResourceLocation otherId) {
        return other == Target.GUN ? entry.itemId() : otherId;
    }

    private boolean allowed(ResourceLocation otherId) {
        Boolean value = sent.get(otherId);
        return value != null ? value : saved(otherId);
    }

    private boolean saved(ResourceLocation otherId) {
        return Compatibility.allowed(gunId(otherId), attachmentId(otherId));
    }

    private boolean original(ResourceLocation otherId) {
        return Compatibility.original(gunId(otherId), attachmentId(otherId));
    }

    private void refresh() {
        sent.entrySet().removeIf(e -> saved(e.getKey()) == e.getValue());
        candidates = session.entries.stream().filter(e -> e.dataId().target() == other)
                .sorted(Comparator.comparing(GunEntry::type, GunListScreen.typeOrder(other))).toList();
        List<Slot> on = new ArrayList<>();
        List<Slot> removed = new ArrayList<>();
        for (GunEntry e : candidates) {
            Slot slot = new Slot(e, original(e.itemId()), allowed(e.itemId()));
            if (slot.on) {
                on.add(slot);
            } else if (slot.original) {
                removed.add(slot);
            }
        }
        allowedCount = on.size();
        shown = Stream.concat(on.stream(), removed.stream()).toList();
        scrollRow = Mth.clamp(scrollRow, 0, maxScrollRow());
        if (undoButton == null) return;
        for (TypeButton button : typeButtons) {
            long count = on.stream().filter(s -> s.entry.type().equals(button.type)).count();
            button.active = count > 0;
            button.setTooltip(Tooltip.create(Component.translatable("taczui.compat.remove_type.tooltip", GunListScreen.typeName(other, button.type), count)));
        }
        removeAllButton.active = !on.isEmpty();
        restoreButton.active = shown.stream().anyMatch(Slot::changed);
        undoButton.active = !history.undo.isEmpty();
        redoButton.active = !history.redo.isEmpty();
        Copied copied = CLIPBOARD.get(other);
        pasteButton.active = copied != null;
        pasteButton.setTooltip(Tooltip.create(copied == null ? Component.translatable("taczui.compat.paste.empty")
                : Component.translatable("taczui.compat.paste.tooltip", copied.from, copied.ids.size())));
    }

    /** インベントリのアイテムが、加えられる種類ならその ID */
    @Nullable
    private ResourceLocation idOf(ItemStack stack) {
        ResourceLocation id = null;
        if (other == Target.GUN) {
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun != null) id = gun.getGunId(stack);
        } else {
            IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
            if (attachment != null) id = attachment.getAttachmentId(stack);
        }
        ResourceLocation found = id;
        return found != null && session.entries.stream().anyMatch(e -> e.dataId().target() == other && e.itemId().equals(found)) ? found : null;
    }

    private ItemStack inventoryStack(int slot) {
        return minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getInventory().items.get(slot);
    }

    // ---- 配置 ----

    private int columns() {
        return Mth.clamp((width - MARGIN * 2 - 26) / SLOT, 9, 20);
    }

    private int panelWidth() {
        return columns() * SLOT + 26;
    }

    private int panelX() {
        return (width - panelWidth()) / 2;
    }

    private int panelBottom() {
        return height - 28;
    }

    private int inventoryY() {
        return panelBottom() - 7 - INVENTORY_HEIGHT;
    }

    private int inventoryX() {
        return listX();
    }

    /** インベントリの右の、まとめて外すボタンを置く所 */
    private int toolsX() {
        return inventoryX() + SLOT * 9 + 12;
    }

    private int toolsWidth() {
        return panelX() + panelWidth() - 10 - toolsX();
    }

    private int rows() {
        return Math.max(1, (inventoryY() - 13 - LIST_Y) / SLOT);
    }

    private int maxScrollRow() {
        return Math.max(0, (shown.size() + columns() - 1) / columns() - rows());
    }

    private int listX() {
        return panelX() + 7;
    }

    @Override
    protected void init() {
        addRenderableWidget(UiButton.of(Component.translatable("taczui.compat.back"), b -> onClose()).icon(Ui.Icon.BACK).bounds(MARGIN, 4, 90, 18).build());
        addRenderableWidget(UiButton.of(Component.translatable("taczui.compat.copy"), b -> copy())
                .icon(Ui.Icon.COPY).bounds(width - MARGIN - 133, 4, 63, 18).tooltip(Tooltip.create(Component.translatable("taczui.compat.copy.tooltip." + other.folder))).build());
        pasteButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.compat.paste"), b -> paste())
                .icon(Ui.Icon.PASTE).bounds(width - MARGIN - 68, 4, 68, 18).build());
        refresh();
        typeButtons.clear();
        List<String> types = candidates.stream().map(GunEntry::type).distinct().toList();
        // 3 段に収まるように列を増やす。元からある種類（銃 8、部品 6）は 3 列までで収まる
        int columns = Math.max(types.size() > 6 ? 3 : 2, (types.size() + 2) / 3);
        for (int i = 0; i < types.size(); i++) {
            String type = types.get(i);
            int x = toolsX() + toolsWidth() * (i % columns) / columns;
            int next = toolsX() + toolsWidth() * (i % columns + 1) / columns;
            ItemStack icon = session.icon(candidates.stream().filter(e -> e.type().equals(type)).findFirst().orElseThrow());
            typeButtons.add(addRenderableWidget(new TypeButton(x, inventoryY() + i / columns * 19, next - x - 2, type, icon)));
        }
        removeAllButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.compat.remove_all"), b -> change(candidates, e -> false))
                .icon(Ui.Icon.TRASH).style(UiButton.Style.RUST).bounds(toolsX(), inventoryY() + 58, toolsWidth() - 2, 18).build());
        restoreButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.compat.restore"), b -> change(candidates, e -> original(e.itemId())))
                .icon(Ui.Icon.RESET).bounds(width - MARGIN - 237, height - 24, 95, 20).tooltip(Tooltip.create(Component.translatable("taczui.compat.restore.tooltip"))).build());
        undoButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.compat.undo"), b -> undo())
                .icon(Ui.Icon.UNDO).bounds(width - MARGIN - 139, height - 24, 68, 20).tooltip(Tooltip.create(Component.translatable("taczui.compat.undo.tooltip"))).build());
        redoButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.compat.redo"), b -> redo())
                .icon(Ui.Icon.REDO).bounds(width - MARGIN - 68, height - 24, 68, 20).tooltip(Tooltip.create(Component.translatable("taczui.compat.redo.tooltip"))).build());
        refresh();
    }

    // ---- 操作 ----

    /** 上のスロットの番号。無ければ -1 */
    private int listSlotAt(double mouseX, double mouseY) {
        double x = mouseX - listX();
        double y = mouseY - LIST_Y;
        if (x < 0 || y < 0 || x >= columns() * SLOT || y >= rows() * SLOT) return -1;
        int index = (scrollRow + (int) y / SLOT) * columns() + (int) x / SLOT;
        return index < shown.size() ? index : -1;
    }

    /** インベントリのスロットの番号（0～8 がホットバー）。無ければ -1 */
    private int inventorySlotAt(double mouseX, double mouseY) {
        double x = mouseX - inventoryX();
        double y = mouseY - inventoryY();
        if (x < 0 || x >= SLOT * 9 || y < 0) return -1;
        int column = (int) x / SLOT;
        if (y < SLOT * 3) return 9 + (int) y / SLOT * 9 + column;
        return y >= SLOT * 3 + 4 && y < INVENTORY_HEIGHT ? column : -1;
    }

    /** entries の状態をまとめて変えて保存する。実際に変わるものだけを、1 回の操作として履歴に残す */
    private void change(List<GunEntry> entries, Predicate<GunEntry> wanted) {
        Map<ResourceLocation, Boolean> before = new HashMap<>();
        Map<ResourceLocation, Boolean> after = new HashMap<>();
        for (GunEntry e : entries) {
            boolean on = allowed(e.itemId());
            if (wanted.test(e) != on) {
                before.put(e.itemId(), on);
                after.put(e.itemId(), !on);
            }
        }
        if (after.isEmpty()) return;
        history.undo.push(new EditorSession.AllowedStep(before, after));
        history.redo.clear();
        send(after);
    }

    private void undo() {
        if (history.undo.isEmpty()) return;
        EditorSession.AllowedStep step = history.undo.pop();
        history.redo.push(step);
        send(step.before());
    }

    private void redo() {
        if (history.redo.isEmpty()) return;
        EditorSession.AllowedStep step = history.redo.pop();
        history.undo.push(step);
        send(step.after());
    }

    /** 今付けられるものの一覧を覚える */
    private void copy() {
        Set<ResourceLocation> ids = candidates.stream().map(GunEntry::itemId).filter(this::allowed).collect(Collectors.toUnmodifiableSet());
        CLIPBOARD.put(other, new Copied(title, ids));
        session.showStatus(Component.translatable("taczui.compat.copied", ids.size()).withStyle(ChatFormatting.GREEN));
        refresh();
    }

    /** 一覧を、コピーしたものと同じにする */
    private void paste() {
        Copied copied = CLIPBOARD.get(other);
        if (copied != null) {
            change(candidates, e -> copied.ids.contains(e.itemId()));
        }
    }

    private void send(Map<ResourceLocation, Boolean> changes) {
        sent.putAll(changes);
        lastSent = System.currentTimeMillis();
        TaczUiNetwork.sendAllowed(entry.dataId().target(), entry.itemId(), changes);
        refresh();
    }

    private void click(ResourceLocation otherId, boolean allowed) {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        change(candidates.stream().filter(e -> e.itemId().equals(otherId)).toList(), e -> allowed);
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
        if (EditorSession.isShortcut(keyCode, modifiers, GLFW.GLFW_KEY_C, false)) {
            copy();
            return true;
        }
        if (EditorSession.isShortcut(keyCode, modifiers, GLFW.GLFW_KEY_V, false)) {
            paste();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button != 0) return false;
        int listSlot = listSlotAt(mouseX, mouseY);
        if (listSlot >= 0) {
            click(shown.get(listSlot).entry.itemId(), !shown.get(listSlot).on);
            return true;
        }
        int inventorySlot = inventorySlotAt(mouseX, mouseY);
        if (inventorySlot >= 0) {
            ResourceLocation id = idOf(inventoryStack(inventorySlot));
            if (id != null && !allowed(id)) {
                click(id, true);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        scrollRow = Mth.clamp(scrollRow - (int) Math.signum(delta), 0, maxScrollRow());
        return true;
    }

    @Override
    public void tick() {
        // 保存に失敗したなどで返事どおりにならなかったら、サーバーの状態を表示し直す
        if (!sent.isEmpty() && System.currentTimeMillis() - lastSent > REPLY_TIMEOUT_MS) {
            sent.clear();
            refresh();
        }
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
        Ui.mat(g, panelX(), PANEL_Y, panelX() + panelWidth(), panelBottom());
        super.render(g, mouseX, mouseY, partialTick);
        Ui.slot(g, MARGIN + 96, 4);
        g.renderItem(session.icon(entry), MARGIN + 97, 5);
        Ui.text(g, font, title, MARGIN + 118, 10, width - MARGIN * 2 - 118 - 139, Ui.TEXT);
        Component head = Component.translatable("taczui.compat.title." + other.folder, allowedCount);
        g.drawString(font, head, listX(), PANEL_Y + 6, Ui.HEADING);
        g.drawString(font, Component.translatable("container.inventory"), inventoryX(), inventoryY() - 10, Ui.HEADING);
        g.drawString(font, Component.translatable("taczui.compat.remove_type"), toolsX(), inventoryY() - 10, Ui.HEADING);

        int hoveredList = listSlotAt(mouseX, mouseY);
        for (int i = 0; i < rows() * columns(); i++) {
            int x = listX() + i % columns() * SLOT;
            int y = LIST_Y + i / columns() * SLOT;
            int index = scrollRow * columns() + i;
            Slot slot = index < shown.size() ? shown.get(index) : null;
            Ui.slot(g, x, y, slot == null || !slot.changed() ? Ui.SlotState.NORMAL : slot.on ? Ui.SlotState.ADDED : Ui.SlotState.REMOVED);
            if (slot == null) continue;
            g.renderItem(session.icon(slot.entry), x + 1, y + 1);
            if (!slot.on) Ui.overlay(g, x, y, Ui.REMOVED);
            if (index == hoveredList) Ui.overlay(g, x, y, Ui.HOVER);
        }
        renderScrollbar(g);

        int hoveredInventory = inventorySlotAt(mouseX, mouseY);
        for (int slot = 0; slot < 36; slot++) {
            int x = inventoryX() + slot % 9 * SLOT;
            int y = inventoryY() + (slot < 9 ? SLOT * 3 + 4 : (slot / 9 - 1) * SLOT);
            ItemStack stack = inventoryStack(slot);
            ResourceLocation id = idOf(stack);
            Ui.slot(g, x, y);
            if (stack.isEmpty()) continue;
            g.renderItem(stack, x + 1, y + 1);
            g.renderItemDecorations(font, stack, x + 1, y + 1);
            // 加えられないもの（種類が違う、もう付けられる）は暗くする
            if (id == null || allowed(id)) {
                Ui.overlay(g, x, y, Ui.DIM);
            } else if (slot == hoveredInventory) {
                Ui.overlay(g, x, y, Ui.HOVER);
            }
        }
        Component status = session.status();
        Component line = status != null ? status : Component.translatable("taczui.compat.help").withStyle(ChatFormatting.GRAY);
        Ui.text(g, font, line, MARGIN, height - 18, restoreButton.getX() - MARGIN - 4, Ui.TEXT);
        renderSlotTooltip(g, mouseX, mouseY, hoveredList, hoveredInventory);
    }

    private void renderSlotTooltip(GuiGraphics g, int mouseX, int mouseY, int listSlot, int inventorySlot) {
        List<Component> lines = new ArrayList<>();
        if (listSlot >= 0) {
            Slot slot = shown.get(listSlot);
            GunEntry e = slot.entry;
            lines.add(EditorSession.name(e));
            lines.add(GunListScreen.packName(e.itemId().getNamespace()).copy().withStyle(ChatFormatting.BLUE));
            boolean on = slot.on;
            if (slot.changed()) {
                lines.add(Component.translatable(on ? "taczui.compat.added" : "taczui.compat.removed").withStyle(on ? ChatFormatting.GREEN : ChatFormatting.RED));
            }
            lines.add(Component.translatable(on ? "taczui.compat.click_remove" : "taczui.compat.click_restore").withStyle(ChatFormatting.YELLOW));
        } else if (inventorySlot >= 0 && !inventoryStack(inventorySlot).isEmpty()) {
            ItemStack stack = inventoryStack(inventorySlot);
            ResourceLocation id = idOf(stack);
            lines.add(stack.getHoverName());
            lines.add(id == null ? Component.translatable("taczui.compat.wrong_item." + other.folder).withStyle(ChatFormatting.GRAY)
                    : allowed(id) ? Component.translatable("taczui.compat.already").withStyle(ChatFormatting.GRAY)
                    : Component.translatable("taczui.compat.click_add").withStyle(ChatFormatting.YELLOW));
        }
        if (!lines.isEmpty()) {
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    /** 1 つの種類をまとめて外すボタン。その種類の代表の絵と名前を出す */
    private final class TypeButton extends UiButton {
        private final String type;
        private final ItemStack icon;

        private TypeButton(int x, int y, int width, String type, ItemStack icon) {
            super(UiButton.of(GunListScreen.typeName(other, type), b ->
                    change(candidates.stream().filter(e -> e.type().equals(type)).toList(), e -> false)).bounds(x, y, width, 18));
            this.type = type;
            this.icon = icon;
        }

        @Override
        public void renderString(GuiGraphics g, Font font, int color) {
            g.renderItem(icon, getX() + 2, getY() + 1);
            if (getWidth() > 40) {
                Ui.text(g, font, getMessage(), getX() + 20, getY() + 5, getWidth() - 23, color);
            }
        }
    }

    private void renderScrollbar(GuiGraphics g) {
        if (maxScrollRow() == 0) return;
        int height = rows() * SLOT;
        int thumb = Math.max(10, height * rows() / (rows() + maxScrollRow()));
        Ui.scrollbar(g, listX() + columns() * SLOT + 4, LIST_Y, LIST_Y + height, (double) scrollRow / maxScrollRow(), thumb);
    }
}
