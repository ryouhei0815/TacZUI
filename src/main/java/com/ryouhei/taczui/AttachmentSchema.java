package com.ryouhei.taczui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.ryouhei.taczui.GunSchema.Field;
import com.ryouhei.taczui.GunSchema.Kind;
import com.tacz.guns.resource.pojo.data.attachment.AttachmentData;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TaCZ のアタッチメントのデータ（data/attachments/*.json）で変えられる項目の一覧。
 * 多くの項目は銃の値への補正で、(元の値 + addend) × (1 + percent) × multiplier を計算した後、function（Lua の式）を通す。
 */
public final class AttachmentSchema {
    /** 補正の組を持つ項目 */
    public static final List<String> MODIFIERS = List.of(
            "damage", "effective_range", "head_shot", "armor_ignore", "explosion.damage", "explosion.radius", "explosion.delay",
            "ammo_speed", "pierce", "knockback", "rpm", "recoil.pitch", "recoil.yaw",
            "inaccuracy", "aim_inaccuracy", "sneak_inaccuracy", "lie_inaccuracy", "ads", "weight_modifier", "silence.distance");
    private static final List<String> POSE_INACCURACY = List.of("aim_inaccuracy", "sneak_inaccuracy", "lie_inaccuracy");

    private static final Map<String, Field> FIELDS = new LinkedHashMap<>();

    static {
        for (String path : MODIFIERS) {
            boolean radius = path.equals("explosion.radius");
            double addend = radius ? 64 : path.equals("ammo_speed") ? 2000 : GunSchema.MAX_DAMAGE;
            double factor = radius || path.equals("ammo_speed") ? 10 : 1000;
            add(path + ".addend", Kind.NUMBER, -addend, addend);
            add(path + ".percent", Kind.PERCENT, -1, factor);
            add(path + ".multiplier", Kind.NUMBER, 0, factor);
            add(path + ".function", Kind.TEXT, 0, 0);
        }
        bool("explosion.explode", "explosion.knockback", "explosion.destroy_block", "ignite.entity", "ignite.block", "silence.use_silence_sound");
        add("extended_mag_level", Kind.INTEGER, 0, 3);
        add("weight", Kind.NUMBER, -1000, 1000);
        for (String state : List.of("base", "aim", "reload")) {
            add("movement_speed." + state, Kind.PERCENT, -1, 10);
        }
        for (String state : List.of("ground", "air", "sneak", "crawl")) {
            add("recoil_push." + state + "_strength", Kind.NUMBER, 0, 4);
        }
        bool("recoil_push.per_projectile");
        add("recoil_push.projectile_multiplier", Kind.NUMBER, 0, 100);
        add("melee.damage", Kind.NUMBER, 0, GunSchema.MAX_DAMAGE);
        add("melee.distance", Kind.NUMBER, 0, 64);
        add("melee.range_angle", Kind.NUMBER, 0, 360);
        add("melee.cooldown", Kind.NUMBER, 0, 600);
        add("melee.prep", Kind.NUMBER, 0, 60);
        add("melee.knockback", Kind.NUMBER, 0, 100);
        add("melee.effects", Kind.LIST, 0, 0);
        for (String path : List.of("flash_hider", "smoke_hider", "smoke_speed_scale", "smoke_count_scale")) {
            add(path, Kind.NUMBER, 0, 100);
        }
        add("smoke_spread_angle", Kind.NUMBER, 0, 360);
        add("smoke_directions", Kind.LIST, 0, 0);
    }

    private static final JsonObject DEFAULTS = JsonParser.parseString("""
            {"extended_mag_level": 0, "weight": 0, "movement_speed": {"base": 0, "aim": 0, "reload": 0},
             "explosion": {"explode": false, "knockback": false, "destroy_block": false}, "ignite": {"entity": false, "block": false},
             "silence": {"use_silence_sound": false},
             "recoil_push": {"ground_strength": 0, "air_strength": 0, "per_projectile": false, "projectile_multiplier": 1},
             "melee": {"distance": 1, "range_angle": 30, "cooldown": 0, "damage": 0, "knockback": 0, "prep": 0.1}}
            """).getAsJsonObject();

    private AttachmentSchema() {
    }

    private static void add(String path, Kind kind, double min, double max) {
        FIELDS.put(path, new Field(path, kind, min, max, List.of()));
    }

    private static void bool(String... paths) {
        for (String path : paths) {
            add(path, Kind.BOOL, 0, 0);
        }
    }

    public static Collection<Field> fields() {
        return FIELDS.values();
    }

    public static Field field(String path) {
        Field field = FIELDS.get(path);
        if (field == null) throw new IllegalArgumentException("Unknown attachment data field: " + path);
        return field;
    }

    @Nullable
    public static JsonElement defaultValue(String path) {
        if (path.endsWith(".addend") || path.endsWith(".percent")) return new JsonPrimitive(0);
        if (path.endsWith(".multiplier")) return new JsonPrimitive(1);
        return GunJson.get(DEFAULTS, path);
    }

    /** 今の TaCZ の版にある項目か（1.1.7 には無い項目がある） */
    public static boolean supported(String path) {
        if (path.startsWith("recoil_push")) return GunSchema.supported(path);
        String name = switch (path) {
            case "flash_hider" -> "flashHider";
            case "smoke_hider" -> "smokeHider";
            case "smoke_speed_scale" -> "smokeSpeedScale";
            case "smoke_count_scale" -> "smokeCountScale";
            case "smoke_spread_angle" -> "smokeSpreadAngle";
            case "smoke_directions" -> "smokeDirections";
            default -> null;
        };
        return name == null || Arrays.stream(AttachmentData.class.getDeclaredFields()).anyMatch(f -> f.getName().equals(name));
    }

    static JsonObject newSection(String path) {
        return path.equals("melee") || path.equals("recoil_push") ? defaultValue(path).getAsJsonObject().deepCopy() : new JsonObject();
    }

    /** 古い書き方（ads_addend など）を新しい書き方に直す。両方あるときは TaCZ と同じく新しいほうを使う */
    static void normalize(JsonObject data) {
        GunJson.normalizeIgnite(data, "ignite");
        rename(data, "ads_addend", "ads", "ads.addend");
        rename(data, "inaccuracy_addend", "inaccuracy", "inaccuracy.addend");
        rename(data, "silence.distance_addend", "silence.distance", "silence.distance.addend");
        JsonElement recoil = data.remove("recoil_modifier");
        if (recoil != null && recoil.isJsonObject() && !data.has("recoil")) {
            JsonObject old = recoil.getAsJsonObject();
            for (String axis : List.of("pitch", "yaw")) {
                GunJson.set(Target.ATTACHMENT, data, "recoil." + axis + ".percent", old.has(axis) ? old.get(axis) : new JsonPrimitive(0));
            }
        }
    }

    private static void rename(JsonObject data, String oldPath, String newSection, String newPath) {
        JsonElement value = GunJson.get(data, oldPath);
        if (value == null) return;
        GunJson.remove(data, oldPath);
        if (GunJson.get(data, newSection) == null) {
            GunJson.set(Target.ATTACHMENT, data, newPath, value);
        }
    }

    /** TaCZ は inaccuracy が無いと姿勢ごとのばらつきを読まないことがあるので、変えたときは何もしない補正を足しておく */
    static void complete(JsonObject base, JsonObject data) {
        if (data.has("inaccuracy")) return;
        for (String path : POSE_INACCURACY) {
            if (data.has(path) && !GunJson.same(base.get(path), data.get(path))) {
                GunJson.set(Target.ATTACHMENT, data, "inaccuracy.addend", new JsonPrimitive(0));
                return;
            }
        }
    }

    /** @return 最初に見つかった、使えない項目の場所。問題なければ null */
    @Nullable
    static String findInvalid(JsonObject base, JsonObject data) {
        for (Field field : FIELDS.values()) {
            // まとまりのはずの所に数値などが書かれていないか
            for (int dot = field.path().indexOf('.'); dot > 0; dot = field.path().indexOf('.', dot + 1)) {
                JsonElement parent = GunJson.get(data, field.path().substring(0, dot));
                if (parent != null && !parent.isJsonObject()) return field.path().substring(0, dot);
            }
        }
        return GunSchema.findInvalidField(FIELDS.values(), base, data);
    }
}
