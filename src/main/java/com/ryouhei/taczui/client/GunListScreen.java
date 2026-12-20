package com.ryouhei.taczui.client;

import com.ryouhei.taczui.DataKey;
import com.ryouhei.taczui.GunSchema;
import com.ryouhei.taczui.Target;
import com.ryouhei.taczui.network.GunEntry;
import com.ryouhei.taczui.network.TaczUiNetwork;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.resource.pojo.PackInfo;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** 銃・アタッチメント・作業台のレシピの一覧。クリエイティブの持ち物のように、種類またはアドオンごとのタブに分ける */
public final class GunListScreen extends Screen implements EditorSession.View, EditorSession.Parent {
    private enum Grouping {TYPE, PACK}

    /** 一覧の 1 つのタブ。key が空なら「すべて」 */
    private record Group(String key, Component name, ItemStack icon, List<GunEntry> entries) {
    }

    private static final List<String> GUN_TYPES = List.of("pistol", "smg", "rifle", "dmr", "sniper", "shotgun", "mg", "rpg");
    private static final List<String> RECIPE_TYPES = List.of("gun", "attachment", "ammo", "custom");
    private static final int MARGIN = 8;
    private static final int TAB_WIDTH = 26;
    private static final int TAB_Y = 29;
    private static final int PANEL_Y = TAB_Y + 28;
    private static final int GRID_Y = PANEL_Y + 18;
    private static final int CARD_HEIGHT = 22;
    private static final int CARD_MIN_WIDTH = 128;

    // 画面を開き直しても続きから見られるように、見ていた場所を覚えておく
    private static Target target = Target.GUN;
    private static Grouping grouping = Grouping.TYPE;
    private static final Map<Target, String> LAST_GROUP = new EnumMap<>(Target.class);

    private final EditorSession session;
    private String search = "";
    private double scroll;
    private int firstTab;
    private boolean draggingScrollbar;
    /** 開いたときに持っていたもの、または直前まで編集していたもの。枠を付けて、見える所まで動かす */
    @Nullable
    private GunEntry marked;
    private boolean scrollToMarked;
    private List<Group> groups = List.of();
    private Group group;
    private List<GunEntry> shown = List.of();
    private Button exportButton;
    private Button changesButton;

    public GunListScreen(List<GunEntry> entries) {
        super(Component.translatable("taczui.screen.title"));
        this.session = new EditorSession(entries);
        ItemStack held = Minecraft.getInstance().player == null ? ItemStack.EMPTY : Minecraft.getInstance().player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(held);
        IAttachment attachment = IAttachment.getIAttachmentOrNull(held);
        if (gun != null) {
            mark(Target.GUN, gun.getGunId(held));
        } else if (attachment != null) {
            mark(Target.ATTACHMENT, attachment.getAttachmentId(held));
        }
    }

    private void mark(Target heldTarget, ResourceLocation itemId) {
        session.entries.stream().filter(e -> e.dataId().target() == heldTarget && e.itemId().equals(itemId)).findFirst().ifPresent(e -> {
            target = heldTarget;
            LAST_GROUP.put(heldTarget, groupKey(e));
            marked = e;
            scrollToMarked = true;
        });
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

    // ---- まとめ方 ----

    private static String groupKey(GunEntry entry) {
        return grouping == Grouping.TYPE ? entry.type() : entry.itemId().getNamespace();
    }

    private static Component groupName(String key) {
        return grouping == Grouping.TYPE ? typeName(target, key) : packName(key);
    }

    static Component typeName(Target target, String type) {
        if (target == Target.RECIPE) {
            return RECIPE_TYPES.contains(type) ? Component.translatable("taczui.recipe_type." + type) : Component.literal(type);
        }
        String name = "tacz.type." + type + ".name";
        return I18n.exists(name) ? Component.translatable(name) : Component.literal(type);
    }

    static Component packName(String namespace) {
        PackInfo info = ClientAssetsManager.INSTANCE.getPackInfo(namespace);
        return info == null || info.getName() == null ? Component.literal(namespace) : Component.translatable(info.getName());
    }

    private static Comparator<String> groupOrder() {
        return grouping == Grouping.PACK ? Comparator.comparing(k -> packName(k).getString()) : typeOrder(target);
    }

    static Comparator<String> typeOrder(Target target) {
        List<String> order = switch (target) {
            case GUN -> GUN_TYPES;
            case ATTACHMENT -> GunSchema.ATTACHMENT_TYPES;
            case RECIPE -> RECIPE_TYPES;
        };
        // 一覧に無い、アドオンが作った種類は最後に並べる
        return Comparator.<String>comparingInt(k -> order.contains(k) ? order.indexOf(k) : order.size()).thenComparing(k -> k);
    }

    private void refresh() {
        List<GunEntry> all = session.entries.stream().filter(e -> e.dataId().target() == target)
                .sorted(Comparator.comparing(GunEntry::type, typeOrder(target))).toList();
        Map<String, List<GunEntry>> byKey = new TreeMap<>(groupOrder());
        all.forEach(e -> byKey.computeIfAbsent(groupKey(e), k -> new ArrayList<>()).add(e));
        groups = new ArrayList<>();
        groups.add(new Group("", Component.translatable("taczui.list.all"), new ItemStack(Items.COMPASS), all));
        byKey.forEach((key, list) -> groups.add(new Group(key, groupName(key), session.icon(list.get(0)), list)));
        String wanted = LAST_GROUP.getOrDefault(target, "");
        group = groups.stream().filter(g -> g.key.equals(wanted)).findFirst().orElse(groups.get(0));

        if (marked != null) marked = session.latest(marked);
        String query = search.trim().toLowerCase(Locale.ROOT);
        shown = group.entries.stream().filter(e -> EditorSession.name(e).getString().toLowerCase(Locale.ROOT).contains(query)
                || e.itemId().toString().contains(query)).toList();
        scroll = Mth.clamp(scroll, 0, maxScroll());
        if (changesButton != null) {
            boolean changed = session.entries.stream().anyMatch(session::changed);
            exportButton.active = changed;
            changesButton.active = changed;
        }
    }

    private void selectGroup(String key) {
        LAST_GROUP.put(target, key);
        scroll = 0;
        refresh();
    }

    // ---- 配置 ----

    private int panelWidth() {
        return width - MARGIN * 2;
    }

    private int gridBottom() {
        return height - 36;
    }

    private int gridHeight() {
        return gridBottom() - GRID_Y;
    }

    private int columns() {
        return Math.max(1, (panelWidth() - 22) / CARD_MIN_WIDTH);
    }

    private int cardWidth() {
        return (panelWidth() - 22) / columns();
    }

    private int maxScroll() {
        int rows = (shown.size() + columns() - 1) / columns();
        return Math.max(0, rows * CARD_HEIGHT - gridHeight());
    }

    /** 一度に見せられるタブの数。入りきらないときは左右の矢印の分を空ける */
    private int visibleTabs() {
        int fit = panelWidth() / (TAB_WIDTH + 1);
        return groups.size() <= fit ? groups.size() : (panelWidth() - 36) / (TAB_WIDTH + 1);
    }

    private boolean tabsOverflow() {
        return visibleTabs() < groups.size();
    }

    @Override
    protected void init() {
        refresh();
        for (Target t : Target.values()) {
            Button button = addRenderableWidget(UiButton.of(Component.translatable("taczui.target." + t.folder), b -> {
                target = t;
                search = "";
                scroll = 0;
                firstTab = 0;
                rebuildWidgets();
            }).style(UiButton.Style.TAB).bounds(MARGIN + t.ordinal() * 42, 4, 41, 18).build());
            button.active = t != target;
        }
        int groupingWidth = Math.min(120, width / 3);
        EditBox searchBox = new UiField(font, MARGIN + 131, 5, width - MARGIN * 2 - 131 - groupingWidth - 6, 16, Component.translatable("taczui.screen.search"));
        searchBox.setHint(Component.translatable("taczui.screen.search"));
        searchBox.setValue(search);
        searchBox.setResponder(text -> {
            // 探し始めたら、どのタブにあっても見つかるように「すべて」にする
            if (search.isEmpty() && !text.isEmpty()) LAST_GROUP.put(target, "");
            search = text;
            scroll = 0;
            refresh();
        });
        addRenderableWidget(searchBox);
        addRenderableWidget(UiButton.of(Component.translatable("taczui.list.grouping." + grouping.name().toLowerCase(Locale.ROOT)), b -> {
            grouping = grouping == Grouping.TYPE ? Grouping.PACK : Grouping.TYPE;
            LAST_GROUP.clear();
            scroll = 0;
            firstTab = 0;
            rebuildWidgets();
        }).bounds(width - MARGIN - groupingWidth, 4, groupingWidth, 18).tooltip(Tooltip.create(Component.translatable("taczui.list.grouping.tooltip"))).build());

        if (tabsOverflow()) {
            addRenderableWidget(UiButton.of(Component.literal("<"), b -> scrollTabs(-visibleTabs())).bounds(width - MARGIN - 34, TAB_Y + 6, 16, 18).build());
            addRenderableWidget(UiButton.of(Component.literal(">"), b -> scrollTabs(visibleTabs())).bounds(width - MARGIN - 17, TAB_Y + 6, 16, 18).build());
        }
        showTab();

        int quarter = Math.min(120, (panelWidth() - 9) / 4);
        int y = height - 26;
        exportButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.list.export"), b ->
                        TaczUiNetwork.CHANNEL.sendToServer(new TaczUiNetwork.RequestMessage(TaczUiNetwork.Request.EXPORT)))
                .icon(Ui.Icon.EXPORT).bounds(MARGIN, y, quarter, 20).tooltip(Tooltip.create(Component.translatable("taczui.screen.export.tooltip"))).build());
        addRenderableWidget(UiButton.of(Component.translatable("taczui.list.presets"), b -> {
            session.clearStatus();
            minecraft.setScreen(new PresetScreen(this));
        }).icon(Ui.Icon.PRESET).bounds(MARGIN + quarter + 3, y, quarter, 20).tooltip(Tooltip.create(Component.translatable("taczui.list.presets.tooltip"))).build());
        changesButton = addRenderableWidget(UiButton.of(Component.translatable("taczui.list.changes"), b -> {
            session.clearStatus();
            minecraft.setScreen(new ChangesScreen(this));
        }).icon(Ui.Icon.LIST).bounds(MARGIN + (quarter + 3) * 2, y, quarter, 20).tooltip(Tooltip.create(Component.translatable("taczui.list.changes.tooltip"))).build());
        addRenderableWidget(UiButton.of(Component.translatable("taczui.screen.close"), b -> onClose())
                .icon(Ui.Icon.CLOSE).bounds(width - MARGIN - quarter, y, quarter, 20).build());
        refresh();
        if (scrollToMarked) {
            scrollToMarked = false;
            int index = marked == null ? -1 : shown.indexOf(marked);
            if (index >= 0) {
                scroll = Mth.clamp((index / columns()) * CARD_HEIGHT - gridHeight() / 2.0 + CARD_HEIGHT / 2.0, 0, maxScroll());
            }
        }
    }

    private void scrollTabs(int amount) {
        firstTab = Mth.clamp(firstTab + amount, 0, Math.max(0, groups.size() - visibleTabs()));
    }

    /** 選んでいるタブが見える所まで動かす */
    private void showTab() {
        int index = groups.indexOf(group);
        if (index < firstTab) firstTab = index;
        if (index >= firstTab + visibleTabs()) firstTab = index - visibleTabs() + 1;
        scrollTabs(0);
    }

    // ---- 操作 ----

    @Nullable
    private Group tabAt(double mouseX, double mouseY) {
        if (mouseY < TAB_Y || mouseY >= PANEL_Y || mouseX < MARGIN) return null;
        int index = (int) (mouseX - MARGIN) / (TAB_WIDTH + 1);
        return index < visibleTabs() && firstTab + index < groups.size() ? groups.get(firstTab + index) : null;
    }

    @Nullable
    private GunEntry cardAt(double mouseX, double mouseY) {
        double x = mouseX - MARGIN - 6;
        if (mouseY < GRID_Y || mouseY >= gridBottom() || x < 0 || x >= cardWidth() * columns()) return null;
        int index = (int) ((mouseY - GRID_Y + scroll) / CARD_HEIGHT) * columns() + (int) x / cardWidth();
        return index < shown.size() ? shown.get(index) : null;
    }

    private void open(GunEntry entry) {
        marked = entry;
        minecraft.setScreen(session.editor(this, entry));
    }

    @Override
    public void returnFrom(GunEntry entry) {
        marked = session.latest(entry);
        session.clearStatus();
        minecraft.setScreen(this);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        setFocused(null);
        if (button != 0) return false;
        Group tab = tabAt(mouseX, mouseY);
        GunEntry card = cardAt(mouseX, mouseY);
        if (tab != null) {
            playClick();
            selectGroup(tab.key);
            return true;
        }
        if (card != null) {
            playClick();
            open(card);
            return true;
        }
        if (maxScroll() > 0 && mouseX >= scrollbarX() && mouseX < scrollbarX() + 6 && mouseY >= GRID_Y && mouseY < gridBottom()) {
            draggingScrollbar = true;
            dragTo(mouseY);
            return true;
        }
        return false;
    }

    private void playClick() {
        minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    private void dragTo(double mouseY) {
        int thumb = thumbHeight();
        scroll = Mth.clamp((mouseY - GRID_Y - thumb / 2.0) / (gridHeight() - thumb) * maxScroll(), 0, maxScroll());
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingScrollbar) {
            dragTo(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingScrollbar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseY >= TAB_Y && mouseY < PANEL_Y) {
            scrollTabs(delta > 0 ? -1 : 1);
        } else {
            scroll = Mth.clamp(scroll - delta * CARD_HEIGHT, 0, maxScroll());
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- 表示 ----

    private int scrollbarX() {
        return width - MARGIN - 11;
    }

    private int thumbHeight() {
        int content = gridHeight() + maxScroll();
        return Math.max(12, gridHeight() * gridHeight() / content);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        Ui.enableBlend();
        Ui.header(g, width);
        for (int i = 0; i < visibleTabs(); i++) {
            if (groups.get(firstTab + i) != group) renderTab(g, i);
        }
        Ui.mat(g, MARGIN, PANEL_Y, width - MARGIN, height - 30);
        // 選んでいるタブは、枠とつながって見えるように後から描く
        for (int i = 0; i < visibleTabs(); i++) {
            if (groups.get(firstTab + i) == group) renderTab(g, i);
        }
        super.render(g, mouseX, mouseY, partialTick);

        Component status = session.status();
        Component heading = Component.empty().append(group.name).append(" (" + shown.size() + ")");
        g.drawString(font, heading, MARGIN + 8, PANEL_Y + 6, Ui.HEADING);
        if (status != null) {
            int room = width - MARGIN * 2 - 32 - font.width(heading);
            Ui.text(g, font, status, width - MARGIN - 8 - Math.min(room, font.width(status)), PANEL_Y + 6, room, Ui.TEXT);
        }
        GunEntry hovered = cardAt(mouseX, mouseY);
        g.enableScissor(MARGIN, GRID_Y, width - MARGIN, gridBottom());
        int first = (int) scroll / CARD_HEIGHT * columns();
        int last = Math.min(shown.size(), first + (gridHeight() / CARD_HEIGHT + 2) * columns());
        for (int i = first; i < last; i++) {
            renderCard(g, shown.get(i), MARGIN + 6 + i % columns() * cardWidth(), GRID_Y + i / columns() * CARD_HEIGHT - (int) scroll, shown.get(i) == hovered);
        }
        g.disableScissor();
        if (shown.isEmpty()) {
            Component none = Component.translatable("taczui.screen.nothing");
            Ui.centered(g, font, none, width / 2, GRID_Y + gridHeight() / 2 - 4, panelWidth() - 20, Ui.SUB_TEXT);
        }
        if (maxScroll() > 0) {
            Ui.scrollbar(g, scrollbarX(), GRID_Y, gridBottom(), scroll / maxScroll(), thumbHeight());
        }
        Group tab = tabAt(mouseX, mouseY);
        if (tab != null) {
            g.renderTooltip(font, Component.empty().append(tab.name).append(" (" + tab.entries.size() + ")"), mouseX, mouseY);
        } else if (hovered != null) {
            List<Component> lines = new ArrayList<>();
            lines.add(EditorSession.name(hovered));
            lines.add(packName(hovered.itemId().getNamespace()).copy().withStyle(ChatFormatting.BLUE));
            if (session.edited(hovered)) lines.add(Component.translatable("taczui.list.unapplied").withStyle(ChatFormatting.YELLOW));
            else if (session.changed(hovered)) lines.add(Component.translatable("taczui.list.changed").withStyle(ChatFormatting.YELLOW));
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    private void renderTab(GuiGraphics g, int index) {
        Group tab = groups.get(firstTab + index);
        int x = MARGIN + index * (TAB_WIDTH + 1);
        Ui.listTab(g, x, TAB_Y, tab == group);
        g.renderItem(tab.icon, x + 5, TAB_Y + 9);
    }

    private void renderCard(GuiGraphics g, GunEntry entry, int x, int y, boolean hovered) {
        int right = x + cardWidth() - 2;
        int bottom = y + CARD_HEIGHT - 2;
        Ui.card(g, x, y, right, bottom, hovered, entry.equals(marked));
        Ui.slot(g, x + 1, y + 1);
        g.renderItem(session.icon(entry), x + 2, y + 2);
        Component name = session.edited(entry) ? Component.literal("* ").append(EditorSession.name(entry)) : EditorSession.name(entry);
        Ui.text(g, font, name, x + 22, y + 6, right - x - 26, session.changed(entry) ? Ui.CHANGED : Ui.TEXT);
    }
}
