package com.ryouhei.taczui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.resource.pojo.data.gun.GunHeatData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TaCZ の銃データ（data/guns/*.json）で変えられる項目の一覧：型、範囲、書かれていないときの値。
 * 範囲は、TaCZ がエラーや停止を起こす値と、サーバーが重くなりすぎる値を防ぐためのもの。
 */
public final class GunSchema {
    public enum Kind {NUMBER, INTEGER, PERCENT, BOOL, CHOICE, ID, TEXT, JSON, LIST}

    /** @param options CHOICE の選択肢 */
    public record Field(String path, Kind kind, double min, double max, List<String> options) {
    }

    public static final List<String> FIRE_MODES = List.of("auto", "semi", "burst");
    public static final List<String> ATTACHMENT_TYPES = List.of("scope", "muzzle", "stock", "grip", "laser", "extended_mag");
    public static final String STAGES = "bullet.extra_damage.damage_adjust";
    public static final String INFINITE = "infinite";
    public static final double MAX_DAMAGE = 1_000_000;

    private static final Map<String, Field> FIELDS = new LinkedHashMap<>();

    static {
        // 威力
        number("bullet.damage", 0, MAX_DAMAGE);
        number("bullet.extra_damage.head_shot_multiplier", 0, 1000);
        percent("bullet.extra_damage.armor_ignore", 0, 1);
        bool("bullet.explosion.explode", "bullet.explosion.knockback", "bullet.explosion.destroy_block");
        number("bullet.explosion.damage", 0, MAX_DAMAGE);
        number("bullet.explosion.radius", 0, 64);
        number("bullet.explosion.delay", 0, 600);
        // 弾
        integer("bullet.bullet_amount", 1, 200);
        number("bullet.speed", 0, 2000);
        number("bullet.life", 0.05, 600);
        number("bullet.gravity", 0, 10);
        number("bullet.friction", 0, 1);
        number("bullet.knockback", 0, 100);
        integer("bullet.pierce", 0, 100);
        bool("bullet.ignite.entity", "bullet.ignite.block");
        integer("bullet.ignite_entity_time", 0, 3600);
        integer("bullet.tracer_count_interval", -1, 100);
        // 射撃
        integer("rpm", 1, 1200);
        choice("bolt", "open_bolt", "closed_bolt", "manual_action");
        number("bolt_action_time", 0, 60);
        number("bolt_feed_time", -1, 60);
        integer("burst_data.count", 1, 100);
        integer("burst_data.bpm", 1, 6000);
        number("burst_data.min_interval", 0, 60);
        bool("burst_data.continuous_shoot");
        for (String mode : FIRE_MODES) {
            String adjust = "fire_mode_adjust." + mode + ".";
            number(adjust + "damage", -MAX_DAMAGE, MAX_DAMAGE);
            integer(adjust + "rpm", -1200, 1200);
            number(adjust + "speed", -2000, 2000);
            number(adjust + "knockback", -100, 100);
            percent(adjust + "armor_ignore", -1, 1);
            number(adjust + "head_shot_multiplier", -1000, 1000);
            number(adjust + "aim_inaccuracy", -100, 100);
            number(adjust + "other_inaccuracy", -100, 100);
            String charge = "charging." + mode + ".";
            choice(charge + "type", "auto", "hold", "delay");
            number(charge + "increase_per_tick", 0, 1000);
            number(charge + "decrease_per_tick", 0, 1000);
            number(charge + "decrease_on_fire", 0, 1000);
            number(charge + "max_charge", 0.001, 1000);
            number(charge + "fire_threshold", 0, 1000);
            bool(charge + "charge_during_cooldown");
        }
        // 反動
        number("crawl_recoil_multiplier", 0, 100);
        number("recoil_push.ground_strength", 0, 4);
        number("recoil_push.air_strength", 0, 4);
        number("recoil_push.sneak_strength", 0, 4);
        number("recoil_push.crawl_strength", 0, 4);
        bool("recoil_push.per_projectile");
        number("recoil_push.projectile_multiplier", 0, 100);
        // 精度
        for (String pose : List.of("stand", "move", "sneak", "lie", "aim")) {
            number("inaccuracy." + pose, 0, 100);
        }
        // 弾倉
        add("ammo", Kind.ID, 0, 0);
        integer("ammo_amount", 1, 9999);
        choice("reload.type", "magazine", "manual", "fuel", "inventory");
        bool("reload.infinite", "allow_ammo_unload");
        for (String time : List.of("reload.feed.empty", "reload.feed.tactical", "reload.cooldown.empty", "reload.cooldown.tactical")) {
            number(time, 0, 600);
        }
        // 動作・移動
        for (String time : List.of("aim_time", "draw_time", "put_away_time", "sprint_time")) {
            number(time, 0, 60);
        }
        bool("force_aim_exit_on_reload", "force_aim_exit_on_bolt", "can_crawl", "can_slide");
        number("weight", 0, 1000);
        percent("movement_speed.base", -1, 10);
        percent("movement_speed.aim", -1, 10);
        percent("movement_speed.reload", -1, 10);
        // 近接
        number("melee.distance", 0, 64);
        number("melee.cooldown", 0, 600);
        choice("melee.default.animation_type", "melee_push", "melee_stock");
        number("melee.default.damage", 0, MAX_DAMAGE);
        number("melee.default.distance", 0, 64);
        number("melee.default.range_angle", 0, 360);
        number("melee.default.cooldown", 0, 600);
        number("melee.default.knockback", 0, 100);
        number("melee.default.prep", 0, 60);
        // その他
        number("heat.max", 0.1, MAX_DAMAGE);
        number("heat.per_shot", 0, MAX_DAMAGE);
        number("heat.cooling_multiplier", 0, MAX_DAMAGE);
        integer("heat.cooling_delay", 0, 600_000);
        integer("heat.over_heat_time", 0, 600_000);
        number("heat.inventory_cooling_per_tick", 0, MAX_DAMAGE);
        number("heat.min_inaccuracy", 0, 100);
        number("heat.max_inaccuracy", 0, 100);
        number("heat.min_rpm_mod", 0.01, 100);
        number("heat.max_rpm_mod", 0.01, 100);
        number("fire_sound.fire_multiplier", 0, 100);
        number("fire_sound.silence_multiplier", 0, 100);
        number("hurt_bob_tweak_multiplier", 0, 100);
        add("script", Kind.ID, 0, 0);
        add("builtin_attachments", Kind.JSON, 0, 0);
        add("exclusive_attachments", Kind.JSON, 0, 0);
    }

    /** 項目が書かれていないときに TaCZ が使う値 */
    private static final JsonObject DEFAULTS = JsonParser.parseString("""
            {"ammo_amount": 30, "can_crawl": true, "can_slide": true, "bolt": "open_bolt", "rpm": 300,
             "bullet": {"life": 10, "bullet_amount": 1, "damage": 5, "speed": 5, "gravity": 0, "knockback": 0, "friction": 0.01,
               "pierce": 1, "ignite": {"entity": false, "block": false}, "ignite_entity_time": 2, "tracer_count_interval": -1,
               "extra_damage": {"armor_ignore": 0, "head_shot_multiplier": 1},
               "explosion": {"explode": false, "radius": 0.5, "damage": 2, "knockback": false, "delay": 30, "destroy_block": false}},
             "draw_time": 0.4, "put_away_time": 0.4, "sprint_time": 0.2, "aim_time": 0.2,
             "force_aim_exit_on_reload": false, "force_aim_exit_on_bolt": false, "bolt_action_time": 0, "bolt_feed_time": -1,
             "fire_sound": {"fire_multiplier": 1, "silence_multiplier": 1},
             "reload": {"type": "magazine", "infinite": false, "feed": {"empty": 2.5, "tactical": 2}, "cooldown": {"empty": 2.5, "tactical": 2}},
             "burst_data": {"continuous_shoot": false, "count": 3, "bpm": 200, "min_interval": 1},
             "crawl_recoil_multiplier": 0.5, "hurt_bob_tweak_multiplier": 0.05,
             "inaccuracy": {"stand": 5, "move": 5.75, "sneak": 3.5, "lie": 2.5, "aim": 0.15},
             "movement_speed": {"base": 0, "aim": 0, "reload": 0}, "weight": 0, "allow_ammo_unload": false,
             "melee": {"distance": 1, "cooldown": 1, "default": {"animation_type": "melee_push", "distance": 1, "range_angle": 30,
               "cooldown": 0, "damage": 0, "knockback": 0.2, "prep": 0.1}},
             "heat": {"max": 100, "per_shot": 3, "cooling_multiplier": 1, "cooling_delay": 1000, "over_heat_time": 3000,
               "inventory_cooling_per_tick": 0, "min_inaccuracy": 1, "max_inaccuracy": 1, "min_rpm_mod": 1, "max_rpm_mod": 1},
             "recoil_push": {"ground_strength": 0, "air_strength": 0, "per_projectile": false, "projectile_multiplier": 1},
             "charging": {"*": {"type": "auto", "increase_per_tick": 0.2, "decrease_per_tick": 0.5, "decrease_on_fire": 0,
               "max_charge": 1, "fire_threshold": 0.6, "charge_during_cooldown": true}},
             "fire_mode_adjust": {"*": {"damage": 0, "rpm": 0, "speed": 0, "knockback": 0, "armor_ignore": 0,
               "head_shot_multiplier": 0, "aim_inaccuracy": 0, "other_inaccuracy": 0}}}
            """).getAsJsonObject();

    private GunSchema() {
    }

    private static void add(String path, Kind kind, double min, double max, String... options) {
        FIELDS.put(path, new Field(path, kind, min, max, List.of(options)));
    }

    private static void number(String path, double min, double max) {
        add(path, Kind.NUMBER, min, max);
    }

    private static void integer(String path, double min, double max) {
        add(path, Kind.INTEGER, min, max);
    }

    private static void percent(String path, double min, double max) {
        add(path, Kind.PERCENT, min, max);
    }

    private static void bool(String... paths) {
        for (String path : paths) {
            add(path, Kind.BOOL, 0, 0);
        }
    }

    private static void choice(String path, String... options) {
        add(path, Kind.CHOICE, 0, 0, options);
    }

    public static Collection<Field> fields() {
        return FIELDS.values();
    }

    public static Field field(String path) {
        Field field = FIELDS.get(path);
        if (field == null) throw new IllegalArgumentException("Unknown gun data field: " + path);
        return field;
    }

    /** 射撃モードごとの項目は、どのモードでも同じ名前・同じ既定値 */
    public static String generic(String path) {
        return path.replaceFirst("^(charging|fire_mode_adjust)\\.(auto|semi|burst)", "$1.*");
    }

    @Nullable
    public static JsonElement defaultValue(String path) {
        return GunJson.get(DEFAULTS, generic(path));
    }

    /** 今の TaCZ の版にある項目か（1.1.7 には無い項目がある） */
    public static boolean supported(String path) {
        if (path.startsWith("recoil_push")) return hasField(GunData.class, "recoilPushData");
        if (path.startsWith("charging")) return hasField(GunData.class, "chargeData");
        if (path.equals("force_aim_exit_on_reload")) return hasField(GunData.class, "forceAimExitOnReload");
        if (path.equals("force_aim_exit_on_bolt")) return hasField(GunData.class, "forceAimExitOnBolt");
        if (path.equals("allow_ammo_unload")) return hasField(GunData.class, "allowAmmoUnload");
        if (path.equals("heat.inventory_cooling_per_tick")) return hasField(GunHeatData.class, "inventoryCoolingPerTick");
        return true;
    }

    private static boolean hasField(Class<?> type, String name) {
        return Arrays.stream(type.getDeclaredFields()).anyMatch(f -> f.getName().equals(name));
    }

    /** データに無かったまとまりを新しく作るときの中身。TaCZ が途中の項目だけでは正しく動かないものは全部書く */
    public static JsonObject newSection(JsonObject root, String path) {
        if (path.equals("bullet.extra_damage")) {
            JsonObject extra = new JsonObject();
            JsonElement damage = GunJson.get(root, "bullet.damage");
            extra.add("damage_adjust", singleStage(damage == null ? defaultValue("bullet.damage") : damage));
            return extra;
        }
        if (path.equals("bullet.explosion") || path.equals("bullet.ignite") || path.equals("melee.default") || path.equals("heat")
                || path.equals("recoil_push") || path.matches("charging\\.\\w+")) {
            return defaultValue(path).getAsJsonObject().deepCopy();
        }
        return new JsonObject();
    }

    /** どの距離でも同じ威力の表 */
    public static JsonArray singleStage(JsonElement damage) {
        JsonObject stage = new JsonObject();
        stage.addProperty("distance", INFINITE);
        stage.add("damage", damage.deepCopy());
        JsonArray stages = new JsonArray();
        stages.add(stage);
        return stages;
    }

    // ---- 検査 ----

    /**
     * 変えた項目の値が使えるかを調べる。ガンパックに元からある値は調べない。
     *
     * @return 最初に見つかった、使えない項目の場所。問題なければ null
     */
    @Nullable
    public static String findInvalid(JsonObject base, JsonObject data) {
        String invalid = findInvalidField(FIELDS.values(), base, data);
        if (invalid != null) return invalid;
        if (changed(base, data, STAGES) && !validStages(GunJson.get(data, STAGES))) return STAGES;
        for (String path : List.of("recoil.pitch", "recoil.yaw")) {
            if (changed(base, data, path) && !validRecoil(GunJson.get(data, path))) return path;
        }
        if (changed(base, data, "extended_mag_ammo_amount")) {
            JsonElement mags = GunJson.get(data, "extended_mag_ammo_amount");
            if (mags != null && (!mags.isJsonArray() || mags.getAsJsonArray().size() < 3
                    || !all(mags, e -> isInteger(e) && inRange(e, 1, 9999)))) return "extended_mag_ammo_amount";
        }
        if (changed(base, data, "fire_mode")) {
            JsonElement modes = GunJson.get(data, "fire_mode");
            if (modes == null || !oneOf(modes, FIRE_MODES) || modes.getAsJsonArray().isEmpty()) return "fire_mode";
        }
        if (changed(base, data, "allow_attachment_types")) {
            JsonElement types = GunJson.get(data, "allow_attachment_types");
            if (types != null && !oneOf(types, ATTACHMENT_TYPES)) return "allow_attachment_types";
        }
        if (changed(base, data, "script_param")) {
            JsonElement params = GunJson.get(data, "script_param");
            if (params != null && !params.isJsonObject()) return "script_param";
        }
        return slowestRpm(data) < 1 ? "heat.min_rpm_mod" : null;
    }

    @Nullable
    static String findInvalidField(Collection<Field> fields, JsonObject base, JsonObject data) {
        for (Field field : fields) {
            JsonElement value = GunJson.get(data, field.path);
            if (value != null && !GunJson.same(value, GunJson.get(base, field.path)) && !valid(field, value)) {
                return field.path;
            }
        }
        return null;
    }

    /** 過熱の補正をかけた発射速度が 1 未満になると、TaCZ は 0 で割って止まる */
    private static double slowestRpm(JsonObject data) {
        if (GunJson.get(data, "heat") == null) return 1;
        double slowest = number(data, "rpm");
        for (String mode : FIRE_MODES) {
            double rpm = number(data, "rpm") + number(data, "fire_mode_adjust." + mode + ".rpm");
            slowest = Math.min(slowest, rpm <= 0 ? 300 : rpm);
        }
        return slowest * Math.min(number(data, "heat.min_rpm_mod"), number(data, "heat.max_rpm_mod"));
    }

    private static double number(JsonObject data, String path) {
        JsonElement value = GunJson.get(data, path);
        return (value != null && GsonHelper.isNumberValue(value) ? value : defaultValue(path)).getAsDouble();
    }

    private static boolean changed(JsonObject base, JsonObject data, String path) {
        return !GunJson.same(GunJson.get(base, path), GunJson.get(data, path));
    }

    private static boolean valid(Field field, JsonElement value) {
        return switch (field.kind) {
            case NUMBER, PERCENT -> inRange(value, field.min, field.max);
            case INTEGER -> isInteger(value) && inRange(value, field.min, field.max);
            case BOOL -> GsonHelper.isBooleanValue(value);
            case CHOICE -> GsonHelper.isStringValue(value) && field.options.contains(value.getAsString());
            case ID -> GsonHelper.isStringValue(value) && ResourceLocation.tryParse(value.getAsString()) != null;
            case TEXT -> GsonHelper.isStringValue(value);
            case JSON -> value.isJsonObject();
            case LIST -> value.isJsonArray() && all(value, JsonElement::isJsonObject);
        };
    }

    private static boolean inRange(@Nullable JsonElement value, double min, double max) {
        if (value == null || !GsonHelper.isNumberValue(value)) return false;
        double d = value.getAsDouble();
        // NaN はどの比較でも false になるので弾かれる
        return d >= min && d <= max;
    }

    private static boolean isInteger(JsonElement value) {
        return GsonHelper.isNumberValue(value) && value.getAsDouble() == Math.rint(value.getAsDouble());
    }

    private interface Check {
        boolean test(JsonElement element);
    }

    private static boolean all(JsonElement array, Check check) {
        for (JsonElement e : array.getAsJsonArray()) {
            if (!check.test(e)) return false;
        }
        return true;
    }

    private static boolean oneOf(JsonElement array, List<String> options) {
        return array.isJsonArray() && all(array, e -> GsonHelper.isStringValue(e) && options.contains(e.getAsString()));
    }

    private static boolean validStages(@Nullable JsonElement stages) {
        return stages == null || stages.isJsonArray() && all(stages, e -> {
            if (!e.isJsonObject()) return false;
            JsonElement distance = e.getAsJsonObject().get("distance");
            boolean infinite = distance != null && GsonHelper.isStringValue(distance) && distance.getAsString().equals(INFINITE);
            return (infinite || inRange(distance, 0, 1_000_000)) && inRange(e.getAsJsonObject().get("damage"), 0, MAX_DAMAGE);
        });
    }

    /** 点が 1 個だけのときと、同じ時刻の点があるときは、TaCZ の曲線の計算がエラーになる */
    private static boolean validRecoil(@Nullable JsonElement points) {
        if (points == null) return true;
        if (!points.isJsonArray() || points.getAsJsonArray().size() == 1) return false;
        double previous = -1;
        for (JsonElement e : points.getAsJsonArray()) {
            if (!e.isJsonObject()) return false;
            JsonElement time = e.getAsJsonObject().get("time");
            JsonElement value = e.getAsJsonObject().get("value");
            if (!inRange(time, 0, 600) || time.getAsDouble() <= previous) return false;
            previous = time.getAsDouble();
            if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() != 2 || !all(value, v -> inRange(v, -1000, 1000))
                    || value.getAsJsonArray().get(0).getAsDouble() > value.getAsJsonArray().get(1).getAsDouble()) return false;
        }
        return true;
    }
}
