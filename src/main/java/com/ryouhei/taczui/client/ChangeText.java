package com.ryouhei.taczui.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ryouhei.taczui.AttachmentSchema;
import com.ryouhei.taczui.GunJson;
import com.ryouhei.taczui.GunSchema;
import com.ryouhei.taczui.RecipeSchema;
import com.ryouhei.taczui.Target;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.GsonHelper;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** 元のデータと変更後のデータの違いを、「連射速度: 600 → 900」のような行にする */
final class ChangeText {
    private static final String MODE_PATH = "(charging|fire_mode_adjust)\\.(auto|semi|burst)\\..*";

    private final Target target;
    private final JsonObject base;
    private final JsonObject saved;
    private final List<Component> lines = new ArrayList<>();

    private ChangeText(Target target, JsonObject base, JsonObject saved) {
        this.target = target;
        this.base = base;
        this.saved = saved;
    }

    static List<Component> describe(Target target, JsonObject base, JsonObject saved) {
        ChangeText text = new ChangeText(target, base, saved);
        text.build();
        return text.lines;
    }

    /** 項目の名前の翻訳キー */
    static String labelKey(Target target, String path) {
        return switch (target) {
            case GUN -> "taczui.field." + GunSchema.generic(path).replace(".*", "");
            case ATTACHMENT -> "taczui.part." + path;
            case RECIPE -> "taczui.recipe." + path;
        };
    }

    private void build() {
        for (GunSchema.Field field : target.fields()) {
            line(label(field.path()), field.path(), value -> value(field, value));
        }
        switch (target) {
            case GUN -> {
                line(Component.translatable("taczui.header.stages"), GunSchema.STAGES, ChangeText::stages);
                line(Component.translatable("taczui.scale.recoil_pitch"), "recoil.pitch", ChangeText::points);
                line(Component.translatable("taczui.scale.recoil_yaw"), "recoil.yaw", ChangeText::points);
                line(Component.translatable("taczui.field.extended_mag_ammo_amount"), "extended_mag_ammo_amount", v -> join(v, e -> Component.literal(number(e, false))));
                line(Component.translatable("taczui.header.fire_mode"), "fire_mode", v -> join(v, e -> Component.translatable("taczui.mode." + e.getAsString())));
                line(Component.translatable("taczui.header.attachments"), "allow_attachment_types", v -> join(v, e -> Component.translatable("taczui.attachment." + e.getAsString())));
                Set<String> params = new LinkedHashSet<>();
                for (JsonObject data : List.of(base, saved)) {
                    JsonElement section = data.get("script_param");
                    if (section != null && section.isJsonObject()) params.addAll(section.getAsJsonObject().keySet());
                }
                params.forEach(key -> line(Component.literal(key), "script_param." + key, v -> Component.literal(v.isJsonPrimitive() ? v.getAsString() : "…")));
            }
            case RECIPE -> line(Component.translatable("taczui.recipe.materials_short"), RecipeSchema.MATERIALS, ChangeText::materials);
            default -> {
            }
        }
    }

    private Component label(String path) {
        if (path.matches(MODE_PATH)) {
            // 射撃モードごとの項目は、どのモードのものかも書く
            return Component.empty().append(Component.translatable("taczui.mode." + path.split("\\.")[1])).append(" ").append(Component.translatable(labelKey(target, path)));
        }
        int dot = path.lastIndexOf('.');
        if (target == Target.ATTACHMENT && dot > 0 && AttachmentSchema.MODIFIERS.contains(path.substring(0, dot))) {
            return Component.empty().append(Component.translatable(labelKey(target, path.substring(0, dot)))).append(" ")
                    .append(Component.translatable("taczui.change." + path.substring(dot + 1)));
        }
        return Component.translatable(labelKey(target, path));
    }

    private void line(Component label, String path, Function<JsonElement, Component> format) {
        JsonElement before = value(base, path);
        JsonElement after = value(saved, path);
        if (GunJson.same(before, after)) return;
        lines.add(Component.empty().append(label).append(": ").append(show(before, format)).append(" → ").append(show(after, format)));
    }

    @Nullable
    private JsonElement value(JsonObject data, String path) {
        JsonElement value = GunJson.get(data, path);
        return value != null ? value : target.defaultValue(path);
    }

    private static Component show(@Nullable JsonElement value, Function<JsonElement, Component> format) {
        if (value == null) return Component.translatable("taczui.change.none");
        try {
            return format.apply(value);
        } catch (RuntimeException e) {
            // ガンパックの書き方が想定と違っても、一覧は出せるようにする
            return Component.literal(value.toString());
        }
    }

    private static Component value(GunSchema.Field field, JsonElement value) {
        return switch (field.kind()) {
            case NUMBER, INTEGER -> Component.literal(number(value, false));
            case PERCENT -> Component.literal(number(value, true) + "%");
            case BOOL -> value.getAsBoolean() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF;
            case CHOICE -> Component.literal(I18n.get("taczui.option." + value.getAsString()));
            case ID, TEXT -> Component.literal(value.getAsString());
            case JSON, LIST -> Component.literal("…");
        };
    }

    private static String number(JsonElement value, boolean percent) {
        return GunEditScreen.format(value, percent);
    }

    private static Component join(JsonElement array, Function<JsonElement, Component> format) {
        MutableComponent text = Component.empty();
        for (JsonElement e : array.getAsJsonArray()) {
            if (!text.getSiblings().isEmpty()) text.append(", ");
            text.append(format.apply(e));
        }
        return text;
    }

    private static Component stages(JsonElement stages) {
        return join(stages, e -> {
            JsonElement distance = e.getAsJsonObject().get("distance");
            return Component.literal((GsonHelper.isNumberValue(distance) ? number(distance, false) + "m" : "∞") + "=" + number(e.getAsJsonObject().get("damage"), false));
        });
    }

    /** 反動の曲線。時刻ごとの最小～最大 */
    private static Component points(JsonElement points) {
        return join(points, e -> {
            JsonElement value = e.getAsJsonObject().get("value");
            String min = number(value.getAsJsonArray().get(0), false);
            String max = number(value.getAsJsonArray().get(1), false);
            return Component.literal(min.equals(max) ? min : min + "~" + max);
        });
    }

    private static Component materials(JsonElement materials) {
        return join(materials, e -> Component.empty().append(RecipeScreen.name(e.getAsJsonObject().get("item")))
                .append("×" + GsonHelper.getAsInt(e.getAsJsonObject(), "count", 1)));
    }
}
