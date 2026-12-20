package com.ryouhei.taczui.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.ryouhei.taczui.GunJson;
import com.ryouhei.taczui.RecipeSchema;
import com.ryouhei.taczui.network.GunEntry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 作業台のレシピの編集画面。上に材料と出来上がるもの、下に材料を足すための持ち物 */
final class RecipeScreen extends DraftScreen {
    private static final int SLOT = Ui.SLOT;
    private static final int PANEL_Y = 27;
    private static final int LIST_Y = PANEL_Y + 16;
    private static final int COLUMNS = 3;
    private static final int INVENTORY_HEIGHT = SLOT * 4 + 4;
    private static final int RESULT_WIDTH = 104;
    /** 同じアイテムでも中身で種類が分かれる、TaCZ の銃・部品・弾の目印 */
    private static final List<String> TACZ_IDS = List.of("GunId", "AttachmentId", "AmmoId");

    private final Map<String, ItemStack[]> itemCache = new HashMap<>();
    private String idText = "";
    private EditBox idBox;

    RecipeScreen(EditorSession.Parent parent, GunEntry entry) {
        super(parent, entry);
    }

    // ---- 配置 ----

    private int panelWidth() {
        return Math.min(width - MARGIN * 2, 386);
    }

    private int panelX() {
        return (width - panelWidth()) / 2;
    }

    private int panelBottom() {
        return height - 28;
    }

    private int listX() {
        return panelX() + 7;
    }

    private int cellWidth() {
        return (panelWidth() - 14 - RESULT_WIDTH - 8) / COLUMNS;
    }

    private int resultX() {
        return panelX() + panelWidth() - 8 - RESULT_WIDTH;
    }

    private int inventoryY() {
        return panelBottom() - 7 - INVENTORY_HEIGHT;
    }

    private int toolsX() {
        return listX() + SLOT * 9 + 12;
    }

    private int toolsWidth() {
        return panelX() + panelWidth() - 10 - toolsX();
    }

    @Override
    protected void init() {
        addRenderableWidget(UiButton.of(Component.translatable("taczui.screen.back"), b -> onClose()).icon(Ui.Icon.BACK).bounds(MARGIN, 4, 90, 18).build());
        addDraftButtons();
        Draft draft = draft();
        if (draft != null) {
            JsonArray materials = materials();
            for (int i = 0; i < materials.size(); i++) {
                int index = i;
                int x = listX() + i % COLUMNS * cellWidth();
                int y = LIST_Y + i / COLUMNS * SLOT;
                addCountBox("materials." + i + ".count", x + SLOT + 2, y + 2, cellWidth() - SLOT - 22, RecipeSchema.MAX_COUNT);
                addRenderableWidget(UiButton.of(Component.empty(), b -> {
                    materials.remove(index);
                    draft.bad.keySet().removeIf(p -> p.startsWith(RecipeSchema.MATERIALS));
                    rebuildFields(true);
                }).icon(Ui.Icon.CLOSE).style(UiButton.Style.RUST).bounds(x + cellWidth() - 17, y + 1, 15, 16).build());
            }
            addCountBox(RecipeSchema.RESULT_COUNT, resultX() + 46, LIST_Y + 2, 40, RecipeSchema.MAX_RESULT);
            boolean disabled = RecipeSchema.isDisabled(draft.working);
            addRenderableWidget(UiButton.of(Component.translatable("taczui.recipe.craftable"), b -> {
                if (disabled) {
                    draft.working.remove(RecipeSchema.DISABLED);
                } else {
                    draft.working.addProperty(RecipeSchema.DISABLED, true);
                }
                rebuildFields(true);
            }).toggle(!disabled).bounds(resultX(), LIST_Y + 24, RESULT_WIDTH - 4, 18).tooltip(Tooltip.create(Component.translatable("taczui.recipe.craftable.tooltip"))).build());
        }
        idBox = new UiField(font, toolsX() + 1, inventoryY() + 1, toolsWidth() - 55, 16, Component.translatable("taczui.recipe.by_id"));
        idBox.setMaxLength(200);
        idBox.setHint(Component.literal("#forge:ingots/iron"));
        idBox.setValue(idText);
        idBox.setResponder(text -> idText = text);
        addRenderableWidget(idBox);
        addRenderableWidget(UiButton.of(Component.translatable("taczui.recipe.add"), b -> addById())
                .icon(Ui.Icon.PLUS).bounds(toolsX() + toolsWidth() - 50, inventoryY(), 48, 18).build());
        updateButtons(null);
    }

    private void addCountBox(String path, int x, int y, int boxWidth, int max) {
        Draft draft = draft();
        EditBox box = new UiField(font, x, y, boxWidth, 14, Component.literal(path));
        box.setMaxLength(5);
        box.setValue(draft.bad.getOrDefault(path, draft.value(draft.working, path).getAsString()));
        Runnable color = () -> box.setTextColor(draft.bad.containsKey(path) ? Ui.ERROR
                : draft.changed(path) ? Ui.CHANGED : Ui.TEXT);
        color.run();
        box.setResponder(text -> {
            int count = text.matches("\\d{1,5}") ? Integer.parseInt(text) : 0;
            if (count >= 1 && count <= max) {
                GunJson.set(target, draft.working, path, new JsonPrimitive(count));
                draft.bad.remove(path);
            } else {
                draft.bad.put(path, text);
            }
            color.run();
            updateButtons(path);
        });
        addRenderableWidget(box);
    }

    @Override
    void rebuildFields(boolean keepScroll) {
        rebuildWidgets();
    }

    @Override
    public void tick() {
        children().forEach(c -> {
            if (c instanceof EditBox box) box.tick();
        });
    }

    // ---- 材料 ----

    private JsonArray materials() {
        JsonObject data = draft().working;
        if (!data.has(RecipeSchema.MATERIALS) || !data.get(RecipeSchema.MATERIALS).isJsonArray()) {
            data.add(RecipeSchema.MATERIALS, new JsonArray());
        }
        return data.getAsJsonArray(RecipeSchema.MATERIALS);
    }

    /** 同じ材料がもうあれば個数を足し、無ければ新しく並べる */
    private void add(JsonObject item, int count) {
        JsonArray materials = materials();
        for (JsonElement e : materials) {
            JsonObject material = e.getAsJsonObject();
            if (GunJson.same(material.get("item"), item)) {
                int now = GsonHelper.getAsInt(material, "count", 1);
                material.addProperty("count", Math.min(now + count, RecipeSchema.MAX_COUNT));
                rebuildFields(true);
                return;
            }
        }
        if (materials.size() >= RecipeSchema.MAX_MATERIALS) {
            error(Component.translatable("taczui.recipe.too_many", RecipeSchema.MAX_MATERIALS));
            return;
        }
        JsonObject material = new JsonObject();
        material.add("item", item);
        material.addProperty("count", count);
        materials.add(material);
        rebuildFields(true);
    }

    private void error(Component text) {
        session.showStatus(text.copy().withStyle(ChatFormatting.RED));
    }

    private static JsonObject ingredient(ItemStack stack) {
        JsonObject item = new JsonObject();
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        CompoundTag tag = stack.getTag();
        for (String key : TACZ_IDS) {
            if (tag != null && tag.contains(key, CompoundTag.TAG_STRING)) {
                // TaCZ の銃はどれも同じアイテムなので、ID まで見ないと「どの銃でもよい」になってしまう
                JsonObject nbt = new JsonObject();
                nbt.addProperty(key, tag.getString(key));
                item.addProperty("type", "forge:partial_nbt");
                item.addProperty("item", id);
                item.add("nbt", nbt);
                return item;
            }
        }
        item.addProperty("item", id);
        return item;
    }

    private void addById() {
        String text = idText.trim();
        boolean isTag = text.startsWith("#");
        ResourceLocation id = ResourceLocation.tryParse(isTag ? text.substring(1) : text);
        boolean exists = id != null && !text.isEmpty() && (isTag
                ? BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, id)).map(set -> set.size() > 0).orElse(false)
                : BuiltInRegistries.ITEM.containsKey(id));
        if (draft() == null || !exists) {
            error(Component.translatable("taczui.recipe.unknown_id", text));
            return;
        }
        idText = "";
        JsonObject item = new JsonObject();
        item.addProperty(isTag ? "tag" : "item", id.toString());
        add(item, 1);
    }

    private ItemStack[] items(JsonElement item) {
        return itemCache.computeIfAbsent(String.valueOf(item), k -> {
            try {
                return Ingredient.fromJson(item).getItems();
            } catch (RuntimeException e) {
                return new ItemStack[0];
            }
        });
    }

    /** タグの材料は、当てはまるものを 1 秒ごとに切り替えて見せる */
    private ItemStack shownItem(JsonElement item) {
        ItemStack[] items = items(item);
        return items.length == 0 ? ItemStack.EMPTY : items[(int) (System.currentTimeMillis() / 1000 % items.length)];
    }

    // ---- 操作 ----

    private int inventorySlotAt(double mouseX, double mouseY) {
        double x = mouseX - listX();
        double y = mouseY - inventoryY();
        if (x < 0 || x >= SLOT * 9 || y < 0) return -1;
        int column = (int) x / SLOT;
        if (y < SLOT * 3) return 9 + (int) y / SLOT * 9 + column;
        return y >= SLOT * 3 + 4 && y < INVENTORY_HEIGHT ? column : -1;
    }

    private ItemStack inventoryStack(int slot) {
        return minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getInventory().items.get(slot);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        setFocused(null);
        int slot = inventorySlotAt(mouseX, mouseY);
        if (button == 0 && slot >= 0 && draft() != null && !inventoryStack(slot).isEmpty()) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            ItemStack stack = inventoryStack(slot);
            // Shift を押しながらなら 1 個だけ足す
            add(ingredient(stack), hasShiftDown() ? 1 : stack.getCount());
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && getFocused() instanceof EditBox box) {
            if (box == idBox) {
                addById();
            } else {
                apply();
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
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
        Component status = session.status();
        Component head = status != null ? status : Component.empty().append(title).append(" ").append(
                Component.literal(entry.itemId().toString()).withStyle(ChatFormatting.GRAY));
        Ui.text(g, font, head, MARGIN + 118, 10, width - MARGIN * 2 - 118,
                status == null && entry.changed() ? Ui.CHANGED : Ui.TEXT);
        g.drawString(font, Component.translatable("container.inventory"), listX(), inventoryY() - 10, Ui.HEADING);
        g.drawString(font, Component.translatable("taczui.recipe.by_id"), toolsX(), inventoryY() - 10, Ui.HEADING);
        List<FormattedCharSequence> help = font.split(Component.translatable("taczui.recipe.help"), toolsWidth() - 4);
        for (int i = 0; i < Math.min(help.size(), 5); i++) {
            g.drawString(font, help.get(i), toolsX(), inventoryY() + 24 + i * 10, Ui.SUB_TEXT);
        }

        int hovered = inventorySlotAt(mouseX, mouseY);
        for (int slot = 0; slot < 36; slot++) {
            int x = listX() + slot % 9 * SLOT;
            int y = inventoryY() + (slot < 9 ? SLOT * 3 + 4 : (slot / 9 - 1) * SLOT);
            Ui.slot(g, x, y);
            ItemStack stack = inventoryStack(slot);
            if (stack.isEmpty()) continue;
            g.renderItem(stack, x + 1, y + 1);
            g.renderItemDecorations(font, stack, x + 1, y + 1);
            if (slot == hovered) Ui.overlay(g, x, y, Ui.HOVER);
        }
        List<Component> tooltip = new ArrayList<>();
        if (hovered >= 0 && !inventoryStack(hovered).isEmpty()) {
            tooltip.add(inventoryStack(hovered).getHoverName());
            tooltip.add(Component.translatable("taczui.recipe.click_add").withStyle(ChatFormatting.YELLOW));
        }
        if (draft() != null) {
            renderRecipe(g, mouseX, mouseY, tooltip);
        }
        if (!tooltip.isEmpty()) {
            g.renderComponentTooltip(font, tooltip, mouseX, mouseY);
        }
    }

    private void renderRecipe(GuiGraphics g, int mouseX, int mouseY, List<Component> tooltip) {
        JsonArray materials = materials();
        g.drawString(font, Component.translatable("taczui.recipe.materials", materials.size(), RecipeSchema.MAX_MATERIALS), listX(), PANEL_Y + 6, Ui.HEADING);
        g.drawString(font, Component.translatable("taczui.recipe.result"), resultX(), PANEL_Y + 6, Ui.HEADING);
        for (int i = 0; i < materials.size(); i++) {
            int x = listX() + i % COLUMNS * cellWidth();
            int y = LIST_Y + i / COLUMNS * SLOT;
            JsonElement item = materials.get(i).getAsJsonObject().get("item");
            ItemStack shown = shownItem(item);
            Ui.slot(g, x, y);
            g.renderItem(shown, x + 1, y + 1);
            if (inSlot(mouseX, mouseY, x, y)) {
                tooltip.addAll(describe(item));
            }
        }
        int x = resultX() + 20;
        g.drawString(font, "→", resultX() + 4, LIST_Y + 5, Ui.HEADING);
        Ui.slot(g, x, LIST_Y, RecipeSchema.isDisabled(draft().working) ? Ui.SlotState.REMOVED : Ui.SlotState.NORMAL);
        g.renderItem(session.icon(entry), x + 1, LIST_Y + 1);
        if (inSlot(mouseX, mouseY, x, LIST_Y)) {
            tooltip.add(title);
        }
    }

    private static boolean inSlot(double mouseX, double mouseY, int x, int y) {
        return mouseX >= x && mouseX < x + SLOT && mouseY >= y && mouseY < y + SLOT;
    }

    private List<Component> describe(@Nullable JsonElement item) {
        List<Component> lines = new ArrayList<>();
        lines.add(name(item));
        if (item != null && item.isJsonObject() && item.getAsJsonObject().has("tag")) {
            lines.add(Component.translatable("taczui.recipe.any_of", items(item).length).withStyle(ChatFormatting.GRAY));
        }
        return lines;
    }

    /** 材料の名前。タグなら #名前 */
    static Component name(@Nullable JsonElement item) {
        if (item != null && item.isJsonObject() && item.getAsJsonObject().has("tag")) {
            return Component.literal("#" + GsonHelper.getAsString(item.getAsJsonObject(), "tag", "?"));
        }
        try {
            ItemStack[] items = Ingredient.fromJson(item).getItems();
            return items.length == 0 ? Component.literal("?") : items[0].getHoverName();
        } catch (RuntimeException e) {
            return Component.literal("?");
        }
    }
}
