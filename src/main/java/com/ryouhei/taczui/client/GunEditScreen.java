package com.ryouhei.taczui.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.ryouhei.taczui.AttachmentSchema;
import com.ryouhei.taczui.GunJson;
import com.ryouhei.taczui.GunSchema;
import com.ryouhei.taczui.Target;
import com.ryouhei.taczui.network.GunEntry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** 1 つの銃またはアタッチメントの編集画面。上に分類のタブ、中央に項目、下に説明 */
final class GunEditScreen extends DraftScreen {
    private enum Tab {
        DAMAGE(Target.GUN, "damage", "bullet.damage", "bullet.extra_damage", "bullet.explosion"),
        BULLET(Target.GUN, "bullet", "bullet.bullet_amount", "bullet.speed", "bullet.life", "bullet.gravity", "bullet.friction", "bullet.knockback", "bullet.pierce",
                "bullet.tracer_count_interval", "bullet.ignite", "bullet.ignite_entity_time"),
        FIRE(Target.GUN, "fire", "rpm", "fire_mode", "burst_data", "bolt", "bolt_action_time", "bolt_feed_time"),
        MODE(Target.GUN, "mode", "fire_mode_adjust", "charging"),
        RECOIL(Target.GUN, "recoil", "recoil", "crawl_recoil_multiplier", "recoil_push"),
        SPREAD(Target.GUN, "spread", "inaccuracy"),
        MAGAZINE(Target.GUN, "magazine", "ammo", "ammo_amount", "extended_mag_ammo_amount", "allow_ammo_unload", "reload.infinite", "reload.feed", "reload.cooldown",
                "reload.type", "script_param"),
        HANDLING(Target.GUN, "handling", "aim_time", "draw_time", "put_away_time", "sprint_time", "force_aim_exit_on_reload", "force_aim_exit_on_bolt",
                "weight", "movement_speed", "can_crawl", "can_slide"),
        MELEE(Target.GUN, "melee", "melee"),
        OTHER(Target.GUN, "other", "allow_attachment_types", "heat", "fire_sound", "hurt_bob_tweak_multiplier"),
        PART_DAMAGE(Target.ATTACHMENT, "damage", "damage", "effective_range", "head_shot", "armor_ignore", "explosion"),
        PART_BULLET(Target.ATTACHMENT, "bullet", "ammo_speed", "pierce", "knockback", "ignite"),
        PART_FIRE(Target.ATTACHMENT, "fire", "rpm", "recoil", "recoil_push"),
        PART_SPREAD(Target.ATTACHMENT, "spread", "inaccuracy", "sneak_inaccuracy", "lie_inaccuracy", "aim_inaccuracy"),
        PART_HANDLING(Target.ATTACHMENT, "handling", "ads", "weight", "weight_modifier", "movement_speed"),
        PART_MELEE(Target.ATTACHMENT, "melee", "melee"),
        PART_OTHER(Target.ATTACHMENT, "other", "extended_mag_level", "silence", "flash_hider", "smoke_hider", "smoke_speed_scale", "smoke_count_scale",
                "smoke_spread_angle", "smoke_directions"),
        PART_FORMULA(Target.ATTACHMENT, "formula", AttachmentSchema.MODIFIERS.stream().map(path -> path + ".function").toArray(String[]::new));

        private final Target target;
        private final String key;
        /** このタブにある項目。貼り付けるときに写す範囲 */
        private final List<String> paths;

        Tab(Target target, String key, String... paths) {
            this.target = target;
            this.key = key;
            this.paths = List.of(paths);
        }
    }

    private static final int TEXT = Ui.TEXT;
    private static final int SUB_TEXT = Ui.SUB_TEXT;
    private static final int CHANGED = Ui.CHANGED;
    private static final int ERROR = Ui.ERROR;
    private static final int TAB_Y = 30;
    private static final int COMPAT_WIDTH = 86;
    /** 項目の列の最大の幅。広げすぎると、名前と入力欄が離れて読みにくい */
    private static final int MAX_LIST_WIDTH = 400;
    private static final int HELP_LINES = 3;
    private static final int HELP_HEIGHT = HELP_LINES * 10 + 4;
    private static final int ROW_HEIGHT = 20;
    private static final int CELL = 50;
    private static final BigDecimal HUNDRED = new BigDecimal(100);
    /** 最後に見ていたタブ。別の銃を開いても、同じ分類を続けて見られるようにする */
    private static final Map<Target, Tab> LAST_TAB = new EnumMap<>(Map.of(Target.GUN, Tab.DAMAGE, Target.ATTACHMENT, Tab.PART_DAMAGE));

    /** コピーした性能。銃の性能は銃に、アタッチメントの性能はアタッチメントにだけ貼れる */
    private record Copied(Component from, JsonObject data) {
    }

    private static final Map<Target, Copied> CLIPBOARD = new EnumMap<>(Target.class);
    /** スクリプトが同じ銃どうしでないと、写すとリロードが動かなくなる項目 */
    private static final Set<String> SCRIPT_PATHS = Set.of("script_param", "reload.type");

    private FieldList fields;
    private Button pasteButton;
    private final Map<Tab, Button> tabs = new HashMap<>();
    /** 下に出す説明。マウスを乗せている行、なければ入力中の行のもの */
    @Nullable
    private Component help;

    GunEditScreen(EditorSession.Parent parent, GunEntry entry) {
        super(parent, entry);
    }

    @Override
    protected void init() {
        double scroll = fields == null ? 0 : fields.getScrollAmount();
        addRenderableWidget(UiButton.of(Component.translatable("taczui.screen.back"), b -> onClose()).icon(Ui.Icon.BACK).bounds(MARGIN, 4, 90, 18).build());
        Target other = target == Target.GUN ? Target.ATTACHMENT : Target.GUN;
        addRenderableWidget(UiButton.of(Component.translatable("taczui.compat.open." + other.folder), b -> {
            session.clearStatus();
            minecraft.setScreen(new CompatibilityScreen(this, session, entry));
        }).icon(Ui.Icon.LINK).bounds(width - MARGIN - COMPAT_WIDTH, 4, COMPAT_WIDTH, 18).build());
        addRenderableWidget(UiButton.of(Component.empty(), b -> copy()).icon(Ui.Icon.COPY)
                .bounds(width - MARGIN - COMPAT_WIDTH - 42, 4, 20, 18).tooltip(Tooltip.create(Component.translatable("taczui.stats.copy.tooltip"))).build());
        pasteButton = addRenderableWidget(UiButton.of(Component.empty(), b -> paste(hasShiftDown())).icon(Ui.Icon.PASTE)
                .bounds(width - MARGIN - COMPAT_WIDTH - 21, 4, 20, 18).build());

        tabs.clear();
        int tabWidth = width - MARGIN * 2;
        List<Tab> shown = Arrays.stream(Tab.values()).filter(t -> t.target == target).toList();
        // 狭い画面では 2 段にする
        int columns = tabWidth / shown.size() >= 40 ? shown.size() : (shown.size() + 1) / 2;
        for (Tab t : shown) {
            int index = shown.indexOf(t);
            int column = index % columns;
            int x = MARGIN + tabWidth * column / columns;
            int next = MARGIN + tabWidth * (column + 1) / columns;
            tabs.put(t, addRenderableWidget(UiButton.of(Component.translatable("taczui.tab." + t.key), b -> {
                LAST_TAB.put(target, t);
                rebuildFields(false);
            }).style(UiButton.Style.TAB).bounds(x, TAB_Y + index / columns * 18, next - x - 1, 17).build()));
        }
        int top = TAB_Y + (columns == shown.size() ? 1 : 2) * 18;
        fields = new FieldList(top + 6, helpY() - 8);
        addRenderableWidget(fields);

        addDraftButtons();
        rebuildFields(false);
        fields.setScrollAmount(scroll);
    }

    private int helpY() {
        return height - 30 - HELP_HEIGHT;
    }

    private int listWidth() {
        return Math.min(width - MARGIN * 2 - 14, MAX_LIST_WIDTH);
    }

    // ---- 操作 ----

    /** 性能を全部覚える */
    private void copy() {
        Draft draft = draft();
        if (draft == null) return;
        CLIPBOARD.put(target, new Copied(title, draft.working.deepCopy()));
        session.showStatus(Component.translatable("taczui.stats.copied", title).withStyle(ChatFormatting.GREEN));
        updatePaste();
    }

    /** 覚えた性能を、今のタブ（all なら全部のタブ）の項目に写す。適用するまではゲームに反映されない */
    private void paste(boolean all) {
        Draft draft = draft();
        Copied copied = CLIPBOARD.get(target);
        if (draft == null || copied == null) return;
        boolean sameScript = GunJson.same(GunJson.get(copied.data, "script"), GunJson.get(draft.working, "script"));
        boolean skipped = false;
        for (Tab tab : all ? Tab.values() : new Tab[]{LAST_TAB.get(target)}) {
            if (tab.target != target) continue;
            for (String path : tab.paths) {
                JsonElement value = GunJson.get(copied.data, path);
                if (GunJson.same(value, GunJson.get(draft.working, path))) continue;
                if (!sameScript && SCRIPT_PATHS.contains(path)) {
                    skipped = true;
                } else if (value == null) {
                    GunJson.remove(draft.working, path);
                } else {
                    GunJson.set(target, draft.working, path, value.deepCopy());
                }
            }
        }
        draft.bad.clear();
        session.showStatus(Component.translatable(skipped ? "taczui.stats.pasted_partly" : "taczui.stats.pasted", copied.from)
                .withStyle(skipped ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
        rebuildFields(true);
    }

    private void updatePaste() {
        Copied copied = CLIPBOARD.get(target);
        pasteButton.active = copied != null && draft() != null;
        pasteButton.setTooltip(Tooltip.create(copied == null ? Component.translatable("taczui.compat.paste.empty")
                : Component.translatable("taczui.stats.paste.tooltip", copied.from)));
    }

    @Override
    void rebuildFields(boolean keepScroll) {
        double scroll = keepScroll ? fields.getScrollAmount() : 0;
        Tab tab = LAST_TAB.get(target);
        tabs.forEach((t, button) -> button.active = t != tab);
        List<Row> rows = new ArrayList<>();
        if (draft() != null) {
            new RowBuilder(draft(), rows).build(tab);
        }
        fields.show(rows);
        fields.setScrollAmount(scroll);
        updateButtons(null);
        updatePaste();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean typing = getFocused() == fields && fields.getFocused() != null && fields.getFocused().getFocused() instanceof EditBox;
        // 入力欄にいるときの Ctrl+C / Ctrl+V は、文字のコピーと貼り付けのまま
        if (!typing && EditorSession.isShortcut(keyCode, modifiers, GLFW.GLFW_KEY_C, false)) {
            copy();
            return true;
        }
        if (!typing && (EditorSession.isShortcut(keyCode, modifiers, GLFW.GLFW_KEY_V, false) || EditorSession.isShortcut(keyCode, modifiers, GLFW.GLFW_KEY_V, true))) {
            paste((modifiers & GLFW.GLFW_MOD_SHIFT) != 0);
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && typing) {
            apply();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void tick() {
        fields.children().forEach(row -> row.cells.forEach(cell -> {
            if (cell instanceof EditBox box) box.tick();
        }));
    }

    // ---- 表示 ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        Ui.enableBlend();
        Ui.header(g, width);
        Ui.mat(g, MARGIN, fields.top() - 7, width - MARGIN, fields.bottom() + 6);
        Ui.tray(g, MARGIN, helpY(), width - MARGIN, helpY() + HELP_HEIGHT);
        help = null;
        super.render(g, mouseX, mouseY, partialTick);

        Ui.slot(g, MARGIN + 96, 4);
        g.renderItem(session.icon(entry), MARGIN + 97, 5);
        int nameX = MARGIN + 118;
        int right = width - MARGIN - COMPAT_WIDTH - 48;
        drawClipped(g, title, nameX, 10, right - nameX, session.changed(entry) ? CHANGED : TEXT);
        int idX = nameX + font.width(title) + 8;
        if (right - idX > 60) {
            drawClipped(g, Component.literal(entry.dataId().toString()), idX, 10, right - idX, SUB_TEXT);
        }
        if (help == null && fields.getFocused() != null) {
            help = fields.getFocused().tip;
        }
        Component text = help != null ? help : Component.translatable("taczui.screen.help").withStyle(ChatFormatting.GRAY);
        List<FormattedCharSequence> lines = new ArrayList<>();
        // 保存の結果などの知らせは、説明の上に出す
        if (session.status() != null) lines.addAll(font.split(session.status(), width - MARGIN * 2 - 8));
        lines.addAll(font.split(text, width - MARGIN * 2 - 8));
        for (int i = 0; i < Math.min(lines.size(), HELP_LINES); i++) {
            g.drawString(font, lines.get(i), MARGIN + 4, helpY() + 3 + i * 10, TEXT);
        }
    }

    private void drawClipped(GuiGraphics g, Component text, int x, int y, int maxWidth, int color) {
        Ui.text(g, font, text, x, y, maxWidth, color);
    }

    static String format(JsonElement value, boolean percent) {
        BigDecimal number = value.getAsBigDecimal();
        if (percent) number = number.multiply(HUNDRED);
        number = number.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        return number.toPlainString();
    }

    @Nullable
    private static BigDecimal parse(String text) {
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---- タブごとの項目 ----

    private final class RowBuilder {
        private final Draft draft;
        private final JsonObject data;
        private final List<Row> rows;

        private RowBuilder(Draft draft, List<Row> rows) {
            this.draft = draft;
            this.data = draft.working;
            this.rows = rows;
        }

        private void build(Tab tab) {
            switch (tab) {
                case DAMAGE -> damage();
                case BULLET -> {
                    add("bullet.bullet_amount", "bullet.speed", "bullet.life", "bullet.gravity", "bullet.friction",
                            "bullet.knockback", "bullet.pierce", "bullet.tracer_count_interval");
                    header("ignite");
                    add("bullet.ignite.entity", "bullet.ignite.block", "bullet.ignite_entity_time");
                }
                case FIRE -> {
                    add("rpm");
                    header("fire_mode", "fire_mode");
                    for (String mode : GunSchema.FIRE_MODES) {
                        member("fire_mode", mode, "taczui.mode." + mode, true);
                    }
                    header("burst");
                    add("burst_data.count", "burst_data.bpm", "burst_data.min_interval", "burst_data.continuous_shoot");
                    header("bolt");
                    add("bolt", "bolt_action_time", "bolt_feed_time");
                }
                case MODE -> mode();
                case RECOIL -> recoil();
                case SPREAD -> {
                    List<String> paths = List.of("inaccuracy.stand", "inaccuracy.move", "inaccuracy.sneak", "inaccuracy.lie", "inaccuracy.aim");
                    scale("inaccuracy", paths);
                    add(paths.toArray(String[]::new));
                }
                case MAGAZINE -> magazine();
                case HANDLING -> {
                    List<String> times = List.of("aim_time", "draw_time", "put_away_time", "sprint_time");
                    scale("handling", times);
                    add(times.toArray(String[]::new));
                    add("force_aim_exit_on_reload", "force_aim_exit_on_bolt");
                    header("movement");
                    add("weight", "movement_speed.base", "movement_speed.aim", "movement_speed.reload", "can_crawl", "can_slide");
                }
                case MELEE -> {
                    add("melee.distance", "melee.cooldown");
                    if (section("melee.default")) {
                        add("melee.default.damage", "melee.default.distance", "melee.default.range_angle", "melee.default.cooldown",
                                "melee.default.prep", "melee.default.knockback", "melee.default.animation_type");
                    }
                }
                case OTHER -> other();
                case PART_DAMAGE -> {
                    modifierHeader();
                    modifiers("damage", "effective_range", "head_shot", "armor_ignore");
                    header("explosion");
                    add("explosion.explode");
                    modifiers("explosion.damage", "explosion.radius", "explosion.delay");
                    add("explosion.knockback", "explosion.destroy_block");
                }
                case PART_BULLET -> {
                    modifierHeader();
                    modifiers("ammo_speed", "pierce", "knockback");
                    header("ignite");
                    add("ignite.entity", "ignite.block");
                }
                case PART_FIRE -> {
                    modifierHeader();
                    modifiers("rpm", "recoil.pitch", "recoil.yaw");
                    if (draft.target.supported("recoil_push") && section("recoil_push")) {
                        add("recoil_push.ground_strength", "recoil_push.air_strength", "recoil_push.sneak_strength", "recoil_push.crawl_strength",
                                "recoil_push.per_projectile", "recoil_push.projectile_multiplier");
                    }
                }
                case PART_SPREAD -> {
                    modifierHeader();
                    modifiers("inaccuracy", "sneak_inaccuracy", "lie_inaccuracy", "aim_inaccuracy");
                }
                case PART_HANDLING -> {
                    modifierHeader();
                    modifiers("ads");
                    // 重さは数値 1 つで書くのが普通。補正の組で書かれているときは、TaCZ はそちらだけを使う
                    if (GunJson.get(data, "weight_modifier") != null) {
                        modifiers("weight_modifier");
                    } else {
                        add("weight");
                    }
                    header("movement");
                    add("movement_speed.base", "movement_speed.aim", "movement_speed.reload");
                }
                case PART_MELEE -> {
                    if (section("melee")) {
                        add("melee.damage", "melee.distance", "melee.range_angle", "melee.cooldown", "melee.prep", "melee.knockback", "melee.effects");
                    }
                }
                case PART_OTHER -> {
                    add("extended_mag_level");
                    header("silence");
                    add("silence.use_silence_sound");
                    modifierHeader();
                    modifiers("silence.distance");
                    if (draft.target.supported("flash_hider")) {
                        header("muzzle_effects");
                        add("flash_hider", "smoke_hider", "smoke_speed_scale", "smoke_count_scale", "smoke_spread_angle", "smoke_directions");
                    }
                }
                case PART_FORMULA -> {
                    header("formula");
                    for (String path : AttachmentSchema.MODIFIERS) {
                        if (path.equals("weight_modifier") && GunJson.get(data, path) == null) continue;
                        row(label(path), tip("taczui.part.function"), List.of(text(draft.target.field(path + ".function"))), List.of(path + ".function"));
                    }
                }
            }
        }

        private void modifierHeader() {
            header("modifier");
        }

        /** 1 行に「足す・％・倍率」の 3 つ */
        private void modifiers(String... paths) {
            for (String path : paths) {
                List<AbstractWidget> cells = new ArrayList<>();
                List<String> parts = List.of(path + ".addend", path + ".percent", path + ".multiplier");
                for (String part : parts) {
                    GunSchema.Field field = draft.target.field(part);
                    cells.add(number(part, field.kind(), field.min(), field.max(), 40));
                }
                MutableComponent text = Component.empty();
                Component tip = tip(labelKey(path));
                if (tip != null) text.append(tip).append("\n");
                List<String> base = parts.stream().map(p -> format(draft.value(draft.base, p), p.endsWith(".percent"))).toList();
                text.append(Component.translatable("taczui.screen.base_modifier", base.get(0), base.get(1), base.get(2)));
                if (GunJson.get(data, path + ".function") != null) {
                    text.append("   ").append(Component.translatable("taczui.screen.has_formula"));
                }
                row(label(path), text, cells, parts);
            }
        }

        private void damage() {
            JsonElement stages = GunJson.get(data, GunSchema.STAGES);
            int count = stages != null && stages.isJsonArray() ? stages.getAsJsonArray().size() : 0;
            List<String> damages = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                damages.add(GunSchema.STAGES + "." + i + ".damage");
            }
            if (count == 0) damages.add("bullet.damage");
            scale("damage", damages);
            if (count == 0) {
                add("bullet.damage");
            } else {
                header("stages", GunSchema.STAGES);
                for (int i = 0; i < count; i++) {
                    int index = i;
                    String path = GunSchema.STAGES + "." + i;
                    row(Component.translatable("taczui.field.stage", i + 1), tip("taczui.field.stage"),
                            List.of(distance(path + ".distance"), number(path + ".damage", GunSchema.Kind.NUMBER, 0, GunSchema.MAX_DAMAGE, CELL),
                                    removeButton(count > 1, b -> edit(GunSchema.STAGES, () -> stages.getAsJsonArray().remove(index)))), List.of());
                }
            }
            row(Component.empty(), null, List.of(addButton("taczui.button.add_stage", b -> edit(GunSchema.STAGES, () -> addStage(count)))), List.of());
            header("damage_extra");
            add("bullet.extra_damage.head_shot_multiplier", "bullet.extra_damage.armor_ignore");
            header("explosion");
            add("bullet.explosion.explode", "bullet.explosion.damage", "bullet.explosion.radius", "bullet.explosion.delay",
                    "bullet.explosion.knockback", "bullet.explosion.destroy_block");
        }

        /** 一番遠い段の手前に、半端な距離の段を 1 つ増やす */
        private void addStage(int count) {
            if (count == 0) {
                JsonElement damage = draft.value(data, "bullet.damage");
                if (GunJson.get(data, "bullet.extra_damage") == null) {
                    GunJson.set(draft.target, data, "bullet.extra_damage.head_shot_multiplier", new JsonPrimitive(1));
                } else {
                    GunJson.set(draft.target, data, GunSchema.STAGES, GunSchema.singleStage(damage));
                }
                return;
            }
            JsonArray stages = GunJson.get(data, GunSchema.STAGES).getAsJsonArray();
            JsonObject last = stages.get(count - 1).getAsJsonObject();
            JsonObject added = last.deepCopy();
            JsonElement before = count > 1 ? stages.get(count - 2).getAsJsonObject().get("distance") : null;
            added.addProperty("distance", before != null && GsonHelper.isNumberValue(before) ? before.getAsInt() + 20 : 20);
            stages.add(last);
            stages.set(count - 1, added);
        }

        private void mode() {
            JsonElement enabled = GunJson.get(data, "fire_mode");
            for (String mode : GunSchema.FIRE_MODES) {
                if (enabled == null || !contains(enabled, mode)) continue;
                String adjust = "fire_mode_adjust." + mode + ".";
                header(Component.translatable("taczui.header.mode_adjust", Component.translatable("taczui.mode." + mode)), List.of());
                add(adjust + "damage", adjust + "rpm", adjust + "speed", adjust + "knockback", adjust + "armor_ignore",
                        adjust + "head_shot_multiplier", adjust + "aim_inaccuracy", adjust + "other_inaccuracy");
                String charge = "charging." + mode;
                if (GunSchema.supported(charge) && section(charge)) {
                    add(charge + ".type", charge + ".increase_per_tick", charge + ".decrease_per_tick", charge + ".decrease_on_fire",
                            charge + ".max_charge", charge + ".fire_threshold", charge + ".charge_during_cooldown");
                }
            }
        }

        private void recoil() {
            List<String> pitch = recoilValues("recoil.pitch");
            List<String> yaw = recoilValues("recoil.yaw");
            scale("recoil_pitch", pitch);
            scale("recoil_yaw", yaw);
            add("crawl_recoil_multiplier");
            recoilPoints("recoil.pitch", "recoil_pitch");
            recoilPoints("recoil.yaw", "recoil_yaw");
            if (GunSchema.supported("recoil_push") && section("recoil_push")) {
                add("recoil_push.ground_strength", "recoil_push.air_strength", "recoil_push.sneak_strength", "recoil_push.crawl_strength",
                        "recoil_push.per_projectile", "recoil_push.projectile_multiplier");
            }
        }

        private List<String> recoilValues(String path) {
            List<String> paths = new ArrayList<>();
            JsonElement points = GunJson.get(data, path);
            for (int i = 0; points != null && i < points.getAsJsonArray().size(); i++) {
                paths.add(path + "." + i + ".value.0");
                paths.add(path + "." + i + ".value.1");
            }
            return paths;
        }

        private void recoilPoints(String path, String headerKey) {
            header(headerKey, path);
            JsonElement points = GunJson.get(data, path);
            int count = points == null ? 0 : points.getAsJsonArray().size();
            for (int i = 0; i < count; i++) {
                int index = i;
                String p = path + "." + i;
                row(Component.translatable("taczui.field.recoil_point", i + 1), tip("taczui.field.recoil_point"),
                        List.of(number(p + ".time", GunSchema.Kind.NUMBER, 0, 600, 42), number(p + ".value.0", GunSchema.Kind.NUMBER, -1000, 1000, 42),
                                number(p + ".value.1", GunSchema.Kind.NUMBER, -1000, 1000, 42),
                                // 点は 2 個以上必要（1 個だと TaCZ の計算がエラーになる）
                                removeButton(count > 2, b -> edit(path, () -> points.getAsJsonArray().remove(index)))), List.of());
            }
            row(Component.empty(), null, List.of(addButton("taczui.button.add_point", b -> edit(path, () -> {
                JsonArray array = points == null ? new JsonArray() : points.getAsJsonArray();
                do {
                    JsonObject point = new JsonObject();
                    BigDecimal last = array.isEmpty() ? null : array.get(array.size() - 1).getAsJsonObject().get("time").getAsBigDecimal();
                    point.addProperty("time", last == null ? BigDecimal.ZERO : last.add(new BigDecimal("0.1")));
                    JsonArray value = new JsonArray();
                    value.add(0);
                    value.add(0);
                    point.add("value", value);
                    array.add(point);
                } while (array.size() < 2);
                GunJson.set(draft.target, data, path, array);
            }))), List.of());
        }

        private void magazine() {
            add("ammo", "ammo_amount");
            JsonElement mags = GunJson.get(data, "extended_mag_ammo_amount");
            if (mags != null && mags.isJsonArray() && mags.getAsJsonArray().size() >= 3) {
                List<AbstractWidget> cells = new ArrayList<>();
                for (int i = 0; i < 3; i++) {
                    cells.add(number("extended_mag_ammo_amount." + i, GunSchema.Kind.INTEGER, 1, 9999, 38));
                }
                row(label("extended_mag_ammo_amount"), tip("taczui.field.extended_mag_ammo_amount"), cells, List.of("extended_mag_ammo_amount"));
            } else {
                row(label("extended_mag_ammo_amount"), tip("taczui.field.extended_mag_ammo_amount"),
                        List.of(button(I18n.get("taczui.button.create"), CELL, true, b -> edit("extended_mag_ammo_amount", () -> {
                            JsonArray array = new JsonArray();
                            for (int i = 0; i < 3; i++) {
                                array.add(draft.value(data, "ammo_amount").getAsInt());
                            }
                            data.add("extended_mag_ammo_amount", array);
                        }))), List.of());
            }
            add("reload.infinite", "allow_ammo_unload");
            header("reload");
            List<String> times = new ArrayList<>(List.of("reload.feed.empty", "reload.feed.tactical", "reload.cooldown.empty", "reload.cooldown.tactical"));
            List<String> params = scriptParams();
            params.stream().filter(p -> p.matches(".*\\.(.*(feed|cooldown|time)|(intro|loop|ending|clip_load).*)")).forEach(times::add);
            scale("reload", times);
            add("reload.type", "reload.feed.empty", "reload.feed.tactical", "reload.cooldown.empty", "reload.cooldown.tactical");
            if (!params.isEmpty()) {
                header("script_param", "script_param");
                for (String path : params) {
                    JsonElement value = GunJson.get(data, path);
                    String name = path.substring("script_param.".length());
                    AbstractWidget cell = GsonHelper.isBooleanValue(value) ? bool(path)
                            : number(path, GunSchema.Kind.NUMBER, -MAX_PARAM, MAX_PARAM, CELL);
                    row(Component.literal(name), tip("taczui.field.script_param"), List.of(cell), List.of(path));
                }
            }
        }

        private static final double MAX_PARAM = 1_000_000;

        /** スクリプト用の値のうち、数値とオン・オフのもの */
        private List<String> scriptParams() {
            List<String> paths = new ArrayList<>();
            JsonElement params = GunJson.get(data, "script_param");
            if (params != null && params.isJsonObject()) {
                params.getAsJsonObject().entrySet().forEach(e -> {
                    if (!e.getKey().contains(".") && (GsonHelper.isNumberValue(e.getValue()) || GsonHelper.isBooleanValue(e.getValue()))) {
                        paths.add("script_param." + e.getKey());
                    }
                });
            }
            return paths;
        }

        private void other() {
            header("attachments", "allow_attachment_types");
            for (String type : GunSchema.ATTACHMENT_TYPES) {
                member("allow_attachment_types", type, "taczui.attachment." + type, false);
            }
            if (section("heat")) {
                add("heat.max", "heat.per_shot", "heat.cooling_multiplier", "heat.cooling_delay", "heat.over_heat_time",
                        "heat.inventory_cooling_per_tick", "heat.min_inaccuracy", "heat.max_inaccuracy", "heat.min_rpm_mod", "heat.max_rpm_mod");
            }
            header("effects");
            add("fire_sound.fire_multiplier", "fire_sound.silence_multiplier", "hurt_bob_tweak_multiplier");
            header("advanced");
            add("script", "builtin_attachments", "exclusive_attachments");
        }

        // ---- 行 ----

        private Row row(Component label, @Nullable Component tip, List<AbstractWidget> cells, List<String> resetPaths) {
            Row row = new Row(draft, label, tip, cells, resetPaths, false);
            rows.add(row);
            return row;
        }

        private void header(Component label, List<String> resetPaths) {
            rows.add(new Row(draft, label, null, List.of(), resetPaths, true));
        }

        private void header(String key, String... resetPaths) {
            header(Component.translatable("taczui.header." + key), List.of(resetPaths));
        }

        private void add(String... paths) {
            for (String path : paths) {
                if (!draft.target.supported(path)) continue;
                GunSchema.Field field = draft.target.field(path);
                AbstractWidget cell = switch (field.kind()) {
                    case NUMBER, INTEGER, PERCENT -> number(path, field.kind(), field.min(), field.max(), CELL);
                    case BOOL -> bool(path);
                    case CHOICE -> choice(field);
                    case ID, TEXT, JSON, LIST -> text(field);
                };
                Row row = row(label(path), fieldTip(field), List.of(cell), List.of(path));
                String base = baseText(field);
                if (base != null) row.was = Component.translatable("taczui.screen.was", base);
            }
        }

        /** 無くてもよいまとまりのオン・オフ。オンなら true */
        private boolean section(String path) {
            boolean on = GunJson.get(data, path) != null;
            String key = "taczui.section." + (draft.target == Target.GUN ? GunSchema.generic(path).replace(".*", "") : path);
            row(Component.translatable(key), tip(key), List.of(toggle(on, true, b -> edit(path, () -> {
                if (on) {
                    GunJson.remove(data, path);
                } else {
                    JsonElement old = GunJson.get(draft.base, path);
                    GunJson.set(draft.target, data, path, old != null ? old.deepCopy() : draft.target.newSection(data, path));
                }
            }))), List.of(path));
            return on;
        }

        /** 配列に名前が入っているかのオン・オフ */
        private void member(String path, String value, String labelKey, boolean keepOne) {
            JsonElement array = GunJson.get(data, path);
            boolean on = array != null && contains(array, value);
            boolean last = keepOne && on && array.getAsJsonArray().size() == 1;
            row(Component.translatable(labelKey), tip(labelKey), List.of(toggle(on, !last, b -> edit(path, () -> {
                JsonArray updated = array == null ? new JsonArray() : array.deepCopy().getAsJsonArray();
                if (on) {
                    updated.remove(new JsonPrimitive(value));
                } else {
                    updated.add(value);
                }
                data.add(path, updated);
            }))), List.of());
        }

        private static boolean contains(JsonElement array, String value) {
            return array.isJsonArray() && array.getAsJsonArray().contains(new JsonPrimitive(value));
        }

        /** いくつもの数値にまとめて倍率をかけるボタン */
        private void scale(String key, List<String> paths) {
            if (paths.isEmpty()) return;
            List<AbstractWidget> cells = new ArrayList<>();
            for (String[] button : new String[][]{{"×0", "0"}, {"×0.5", "0.5"}, {"-10%", "0.9"}, {"+10%", "1.1"}, {"×2", "2"}}) {
                cells.add(button(button[0], 32, true, b -> {
                    for (String path : paths) {
                        JsonElement value = draft.value(data, path);
                        if (value == null || draft.bad.containsKey(path)) continue;
                        BigDecimal scaled = value.getAsBigDecimal().multiply(new BigDecimal(button[1])).setScale(4, RoundingMode.HALF_UP);
                        BigDecimal limit = new BigDecimal(1_000_000);
                        GunJson.set(draft.target, data, path, new JsonPrimitive(scaled.min(limit).stripTrailingZeros()));
                    }
                    rebuildFields(true);
                }));
            }
            row(Component.translatable("taczui.scale." + key), tip("taczui.scale"), cells, List.of());
        }

        /** 行の増減を伴う変更。path の中の入力途中の文字は捨てる */
        private void edit(String path, Runnable change) {
            draft.bad.keySet().removeIf(p -> p.equals(path) || p.startsWith(path + "."));
            change.run();
            rebuildFields(true);
        }

        // ---- 入力欄 ----

        private Component label(String path) {
            return Component.translatable(labelKey(path));
        }

        private String labelKey(String path) {
            return ChangeText.labelKey(draft.target, path);
        }

        @Nullable
        private Component tip(String key) {
            return I18n.exists(key + ".tip") ? Component.translatable(key + ".tip") : null;
        }

        private Component fieldTip(GunSchema.Field field) {
            MutableComponent text = Component.empty();
            Component tip = tip(labelKey(field.path()));
            if (tip != null) text.append(tip).append("\n");
            boolean percent = field.kind() == GunSchema.Kind.PERCENT;
            String shown = baseText(field);
            if (shown != null) text.append(Component.translatable("taczui.screen.base_value", shown));
            if (field.max() > field.min()) {
                text.append("   ").append(Component.translatable("taczui.screen.range",
                        format(new JsonPrimitive(field.min()), percent), format(new JsonPrimitive(field.max()), percent)));
            }
            return text;
        }

        /** 変える前の値。長くて 1 行に出せないものは null */
        @Nullable
        private String baseText(GunSchema.Field field) {
            JsonElement base = draft.value(draft.base, field.path());
            return switch (field.kind()) {
                case NUMBER, INTEGER, PERCENT -> base == null ? "-" : format(base, field.kind() == GunSchema.Kind.PERCENT);
                case BOOL -> onOff(base != null && base.getAsBoolean());
                case CHOICE -> I18n.get("taczui.option." + base.getAsString());
                case ID, TEXT -> base == null ? "-" : base.getAsString();
                case JSON, LIST -> null;
            };
        }

        private static String onOff(boolean on) {
            return (on ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF).getString();
        }

        private Button toggle(boolean on, boolean active, Button.OnPress onPress) {
            Button button = UiButton.of(Component.literal(onOff(on)), onPress).toggle(on).size(CELL + 4, 16).build();
            button.active = active;
            return button;
        }

        /** 行を 1 つ消すボタン */
        private Button removeButton(boolean active, Button.OnPress onPress) {
            Button button = UiButton.of(Component.empty(), onPress).icon(Ui.Icon.CLOSE).style(UiButton.Style.RUST).size(16, 16).build();
            button.active = active;
            return button;
        }

        private Button addButton(String key, Button.OnPress onPress) {
            return UiButton.of(Component.translatable(key), onPress).icon(Ui.Icon.PLUS).size(124, 16).build();
        }

        private Button button(String text, int width, boolean active, Button.OnPress onPress) {
            Button button = UiButton.of(Component.literal(text), onPress).size(width, 16).build();
            button.active = active;
            return button;
        }

        private Button bool(String path) {
            JsonElement value = draft.value(data, path);
            boolean on = value != null && value.getAsBoolean();
            return toggle(on, true, b -> {
                GunJson.set(draft.target, data, path, new JsonPrimitive(!on));
                rebuildFields(true);
            });
        }

        private Button choice(GunSchema.Field field) {
            String value = draft.value(data, field.path()).getAsString();
            return button(I18n.get("taczui.option." + value), 90, true, b -> {
                int next = (field.options().indexOf(value) + (hasShiftDown() ? field.options().size() - 1 : 1)) % field.options().size();
                GunJson.set(draft.target, data, field.path(), new JsonPrimitive(field.options().get(next)));
                rebuildFields(true);
            });
        }

        private EditBox number(String path, GunSchema.Kind kind, double min, double max, int width) {
            boolean percent = kind == GunSchema.Kind.PERCENT;
            JsonElement value = draft.value(data, path);
            return box(path, width, 16, value == null ? "" : format(value, percent), text -> {
                // 既定値の無い項目は、空にすると「書かない」に戻る
                if (text.isEmpty() && draft.target.defaultValue(path) == null && GunJson.get(draft.base, path) == null) {
                    GunJson.remove(data, path);
                    return true;
                }
                BigDecimal number = parse(text);
                if (number == null) return false;
                if (percent) number = number.divide(HUNDRED);
                if (number.doubleValue() < min || number.doubleValue() > max) return false;
                if (kind == GunSchema.Kind.INTEGER && number.stripTrailingZeros().scale() > 0) return false;
                GunJson.set(draft.target, data, path, kind == GunSchema.Kind.INTEGER ? new JsonPrimitive(number.intValueExact()) : new JsonPrimitive(number));
                // アタッチメントは項目の組が多いので、何もしない値に戻したら「書かない」に戻す
                if (draft.target == Target.ATTACHMENT && GunJson.get(draft.base, path) == null
                        && GunJson.same(GunJson.get(data, path), draft.target.defaultValue(path))) {
                    GunJson.remove(data, path);
                }
                return true;
            });
        }

        /** この距離まで。∞（inf でもよい）なら限りなし */
        private EditBox distance(String path) {
            JsonElement value = GunJson.get(data, path);
            return box(path, CELL, 16, value != null && GsonHelper.isNumberValue(value) ? format(value, false) : "∞", text -> {
                if (text.equals("∞") || text.equalsIgnoreCase("inf") || text.equals(GunSchema.INFINITE)) {
                    GunJson.set(draft.target, data, path, new JsonPrimitive(GunSchema.INFINITE));
                    return true;
                }
                BigDecimal number = parse(text);
                if (number == null || number.signum() < 0 || number.doubleValue() > 1_000_000) return false;
                GunJson.set(draft.target, data, path, new JsonPrimitive(number));
                return true;
            });
        }

        private EditBox text(GunSchema.Field field) {
            JsonElement value = GunJson.get(data, field.path());
            String shown = value == null ? "" : value.isJsonPrimitive() ? value.getAsString() : value.toString();
            return box(field.path(), 130, 32_000, shown, text -> {
                if (text.isBlank()) {
                    // 弾は必ず要る。ほかは「書かない」にできる
                    if (field.path().equals("ammo")) return false;
                    GunJson.remove(data, field.path());
                    return true;
                }
                if (field.kind() == GunSchema.Kind.TEXT) {
                    GunJson.set(draft.target, data, field.path(), new JsonPrimitive(text));
                    return true;
                }
                if (field.kind() == GunSchema.Kind.ID) {
                    if (ResourceLocation.tryParse(text) == null) return false;
                    GunJson.set(draft.target, data, field.path(), new JsonPrimitive(text));
                    return true;
                }
                try {
                    JsonElement json = JsonParser.parseString(text);
                    if (field.kind() == GunSchema.Kind.LIST ? !json.isJsonArray() : !json.isJsonObject()) return false;
                    GunJson.set(draft.target, data, field.path(), json);
                    return true;
                } catch (JsonParseException e) {
                    return false;
                }
            });
        }

        private interface Input {
            /** 使える入力なら編集中のデータに書いて true */
            boolean accept(String text);
        }

        private EditBox box(String path, int width, int maxLength, String shown, Input input) {
            EditBox box = new UiField(font, 0, 0, width - 2, 14, Component.literal(path));
            box.setMaxLength(maxLength);
            box.setValue(draft.bad.getOrDefault(path, shown));
            box.moveCursorToStart();
            Consumer<String> color = p -> box.setTextColor(draft.bad.containsKey(p) ? ERROR : draft.changed(p) ? CHANGED : TEXT);
            color.accept(path);
            box.setResponder(text -> {
                if (input.accept(text)) {
                    draft.bad.remove(path);
                } else {
                    draft.bad.put(path, text);
                }
                color.accept(path);
                updateButtons(path);
            });
            return box;
        }
    }

    // ---- 右の項目の一覧 ----

    private final class FieldList extends ContainerObjectSelectionList<Row> {
        private FieldList(int top, int bottom) {
            super(GunEditScreen.this.minecraft, listWidth(), GunEditScreen.this.height, top, bottom, ROW_HEIGHT);
            setLeftPos((GunEditScreen.this.width - listWidth()) / 2);
            setRenderBackground(false);
            setRenderTopAndBottom(false);
        }

        /** バニラのスクロールバーの上に、専用のものを重ねる */
        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            super.render(g, mouseX, mouseY, partialTick);
            if (getMaxScroll() > 0) {
                int view = y1 - y0;
                int thumb = Mth.clamp(view * view / getMaxPosition(), 32, view - 8);
                Ui.scrollbar(g, getScrollbarPosition(), y0, y1, getScrollAmount() / getMaxScroll(), thumb);
            }
        }

        private int top() {
            return y0;
        }

        private int bottom() {
            return y1;
        }

        private void show(List<Row> rows) {
            setFocused(null);
            replaceEntries(rows);
        }

        @Override
        public int getRowWidth() {
            return width - 14;
        }

        @Override
        public int getRowLeft() {
            return x0 + 4;
        }

        @Override
        protected int getScrollbarPosition() {
            return x1 - 6;
        }
    }

    private final class Row extends ContainerObjectSelectionList.Entry<Row> {
        private static final int RESET_WIDTH = 16;
        private final Draft draft;
        private final Component label;
        @Nullable
        private final Component tip;
        private final List<AbstractWidget> cells;
        private final List<String> resetPaths;
        private final boolean header;
        private final Button reset;
        /** 「元 600」のような、変える前の値 */
        @Nullable
        private Component was;
        private final List<AbstractWidget> children = new ArrayList<>();

        private Row(Draft draft, Component label, @Nullable Component tip, List<AbstractWidget> cells, List<String> resetPaths, boolean header) {
            this.draft = draft;
            this.label = label;
            this.tip = tip;
            this.cells = cells;
            this.resetPaths = resetPaths;
            this.header = header;
            this.reset = UiButton.of(Component.empty(), b -> {
                resetPaths.forEach(draft::reset);
                rebuildFields(true);
            }).icon(Ui.Icon.RESET).size(RESET_WIDTH, 16).tooltip(Tooltip.create(Component.translatable("taczui.screen.reset_field"))).build();
            reset.visible = false;
            children.addAll(cells);
            children.add(reset);
        }

        @Override
        public void render(GuiGraphics g, int index, int top, int left, int rowWidth, int rowHeight,
                           int mouseX, int mouseY, boolean hovered, float partialTick) {
            if (hovered) {
                Ui.row(g, left - 2, top - 2, left + rowWidth + 1, top + rowHeight + 2, index, true);
            } else if (!header) {
                Ui.row(g, left - 2, top - 2, left + rowWidth + 1, top + rowHeight + 2, index, false);
            }
            boolean changed = resetPaths.stream().anyMatch(draft::changed);
            int x = left + rowWidth - RESET_WIDTH;
            reset.visible = changed;
            reset.setPosition(x, top);
            reset.render(g, mouseX, mouseY, partialTick);
            for (int i = cells.size() - 1; i >= 0; i--) {
                AbstractWidget cell = cells.get(i);
                int width = cell instanceof EditBox ? cell.getWidth() + 2 : cell.getWidth();
                x -= width + 2;
                // EditBox の枠は外側に 1 ドットはみ出す
                cell.setPosition(cell instanceof EditBox ? x + 1 : x, cell instanceof EditBox ? top + 1 : top);
                cell.render(g, mouseX, mouseY, partialTick);
            }
            int color = changed ? CHANGED : header ? Ui.HEADING : TEXT;
            if (header) {
                g.fill(left, top + 15, x - 2, top + 16, 0x60A3CBAA);
            }
            int room = x - left - 2;
            if (changed && was != null) {
                // 変えた項目には、入力欄の左に元の値も出す
                int width = font.width(was);
                if (font.width(label) + width + 12 <= room) {
                    g.drawString(font, was, x - width - 6, top + 4, SUB_TEXT);
                    room -= width + 8;
                }
            }
            drawClipped(g, label, left, top + 4, room, color);
            if (hovered && tip != null) {
                help = tip;
            }
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return children;
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return children;
        }
    }
}
