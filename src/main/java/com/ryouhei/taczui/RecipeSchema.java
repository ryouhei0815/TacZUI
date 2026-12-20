package com.ryouhei.taczui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.ryouhei.taczui.GunSchema.Field;
import com.ryouhei.taczui.GunSchema.Kind;
import com.tacz.guns.crafting.GunSmithTableRecipe;
import com.tacz.guns.crafting.GunSmithTableSerializer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;

/** 作業台（gun smith table）のレシピで変えられるもの：材料、出来上がる数、作れるかどうか */
public final class RecipeSchema {
    public static final String TYPE = "tacz:gun_smith_table_crafting";
    public static final String MATERIALS = "materials";
    public static final String RESULT_COUNT = "result.count";
    /** このMODだけの印。付いているレシピは読み込ませない */
    public static final String DISABLED = "disabled";
    /** TaCZ の作業台の画面が表示できる材料の数 */
    public static final int MAX_MATERIALS = 12;
    public static final int MAX_COUNT = 9999;
    /** 1.1.7 は出来上がるアイテムの数を 1 バイトで送る */
    public static final int MAX_RESULT = 127;

    private static final List<Field> FIELDS = List.of(
            new Field(RESULT_COUNT, Kind.INTEGER, 1, MAX_RESULT, List.of()),
            new Field(DISABLED, Kind.BOOL, 0, 0, List.of()));

    private RecipeSchema() {
    }

    static boolean isSmithTable(JsonElement json) {
        return json.isJsonObject() && TYPE.equals(GsonHelper.getAsString(json.getAsJsonObject(), "type", ""));
    }

    static Collection<Field> fields() {
        return FIELDS;
    }

    static Field field(String path) {
        return FIELDS.stream().filter(f -> f.path().equals(path)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown recipe field: " + path));
    }

    @Nullable
    static JsonElement defaultValue(String path) {
        if (path.equals(DISABLED)) return new JsonPrimitive(false);
        return path.endsWith("count") ? new JsonPrimitive(1) : null;
    }

    public static boolean isDisabled(JsonObject data) {
        JsonElement disabled = data.get(DISABLED);
        return disabled != null && GsonHelper.isBooleanValue(disabled) && disabled.getAsBoolean();
    }

    @Nullable
    static String findInvalid(JsonObject base, JsonObject data) {
        String invalid = GunSchema.findInvalidField(FIELDS, base, data);
        if (invalid != null) return invalid;
        JsonElement materials = data.get(MATERIALS);
        if (GunJson.same(base.get(MATERIALS), materials)) return null;
        if (materials == null || !materials.isJsonArray() || materials.getAsJsonArray().isEmpty() || materials.getAsJsonArray().size() > MAX_MATERIALS) {
            return MATERIALS;
        }
        for (JsonElement e : materials.getAsJsonArray()) {
            if (!e.isJsonObject() || !e.getAsJsonObject().has("item")) return MATERIALS;
            JsonElement count = e.getAsJsonObject().get("count");
            if (count != null && !(GsonHelper.isNumberValue(count) && count.getAsDouble() == Math.rint(count.getAsDouble())
                    && count.getAsDouble() >= 1 && count.getAsDouble() <= MAX_COUNT)) return MATERIALS;
        }
        return null;
    }

    /** TaCZ が読み込むときと同じ方法でレシピにする。出来上がるアイテムは {@link GunSmithTableRecipe#init()} の後で決まる */
    public static GunSmithTableRecipe parse(ResourceLocation id, JsonObject data) {
        GunSmithTableRecipe recipe = new GunSmithTableSerializer().fromJson(id, data);
        if (recipe == null || recipe.getResult() == null || recipe.getInputs() == null) {
            throw new JsonParseException("Incomplete recipe");
        }
        return recipe;
    }
}
