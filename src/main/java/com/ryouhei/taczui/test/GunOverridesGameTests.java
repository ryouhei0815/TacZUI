package com.ryouhei.taczui.test;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.ryouhei.taczui.AttachmentSchema;
import com.ryouhei.taczui.Compatibility;
import com.ryouhei.taczui.DataKey;
import com.ryouhei.taczui.GunDataException;
import com.ryouhei.taczui.GunJson;
import com.ryouhei.taczui.GunOverrides;
import com.ryouhei.taczui.GunSchema;
import com.ryouhei.taczui.TaczUi;
import com.ryouhei.taczui.Target;
import com.ryouhei.taczui.network.UnmoddedClients;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.modifier.ParameterizedCachePair;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.index.CommonAttachmentIndex;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import com.tacz.guns.resource.modifier.custom.DamageModifier;
import com.tacz.guns.resource.modifier.custom.RpmModifier;
import com.tacz.guns.resource.network.CommonNetworkCache;
import com.tacz.guns.resource.network.DataType;
import com.tacz.guns.resource.pojo.data.attachment.AttachmentData;
import com.tacz.guns.resource.pojo.data.gun.ExtraDamage;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 開発用の自動テスト（./gradlew runGameTestServer）。
 * 通常のプレイでは forge.enabledGameTestNamespaces を指定しない限り実行されない。
 * 保存ファイルを共有するので、別々のバッチで 1 つずつ動かす。
 */
@GameTestHolder(TaczUi.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GunOverridesGameTests {
    private static final DataKey AK = DataKey.gun(new ResourceLocation("tacz", "ak47_data"));
    private static final ResourceLocation AK_GUN = new ResourceLocation("tacz", "ak47");
    private static final DataKey RPG = DataKey.gun(new ResourceLocation("tacz", "rpg7_data"));
    /** AK に付く銃口の部品 */
    private static final ResourceLocation PART_ITEM = new ResourceLocation("tacz", "muzzle_brake_cyclone_d2");
    private static final DataKey PART = DataKey.attachment(new ResourceLocation("tacz", "muzzle_brake_cyclone_d2_data"));
    private static final String PACK_FILE = "taczui_test.zip";
    /** TaCZ が読んだ結果を、項目の名前つきで見るため */
    private static final Gson DUMP = new GsonBuilder().serializeNulls().enableComplexMapKeySerialization()
            .registerTypeAdapter(ResourceLocation.class, new ResourceLocation.Serializer()).create();

    private GunOverridesGameTests() {
    }

    /** 一覧の全項目を 1 つずつ変え、TaCZ が実際にその値で読んでいることを確かめる */
    @GameTest(template = "empty", batch = "fields", timeoutTicks = 2400)
    public static void everyFieldReachesTacz(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        GunOverrides.resetAll(server);
        GunData live = CommonAssetsManager.getInstance().getGunData(AK.id());
        int count = 0;
        for (GunSchema.Field field : GunSchema.fields()) {
            if (!GunSchema.supported(field.path()) || field.kind() == GunSchema.Kind.JSON) continue;
            JsonElement value = otherValue(field, GunJson.get(GunOverrides.base(AK), field.path()));
            JsonObject data = GunOverrides.base(AK);
            GunJson.set(Target.GUN, data, field.path(), value);
            GunOverrides.set(server, AK, GunJson.diff(GunOverrides.base(AK), data));
            check(CommonAssetsManager.getInstance().getGunData(AK.id()) == live, "the GunData object was replaced");
            JsonElement read = read(live, field.path());
            check(read != null && sameValue(read, value), field.path() + ": expected " + value + ", TaCZ has " + read);
            count++;
        }
        check(count > 90, "only " + count + " fields were checked");
        GunOverrides.resetAll(server);
        check(GunJson.same(DUMP.toJsonTree(live.getRecoil()), DUMP.toJsonTree(CommonAssetsManager.getInstance().getGunData(AK.id()).getRecoil())), "reset");
        h.succeed();
    }

    /** 入っている全部の銃で、差分の計算と、何も変えないときの検査が通る */
    @GameTest(template = "empty", batch = "all_guns", timeoutTicks = 2400)
    public static void everyGunCanBeEdited(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        GunOverrides.resetAll(server);
        int count = 0;
        for (Map.Entry<ResourceLocation, CommonGunIndex> e : List.copyOf(TimelessAPI.getAllCommonGunIndex())) {
            DataKey id = DataKey.gun(e.getValue().getPojo().getData());
            JsonObject base = GunOverrides.base(id);
            check(GunJson.diff(base, base).size() == 0 && GunSchema.findInvalid(base, base) == null, id + " base");
            JsonObject data = base.deepCopy();
            GunJson.set(Target.GUN, data, "weight", new JsonPrimitive(9.5));
            GunJson.set(Target.GUN, data, "heat.max", new JsonPrimitive(50));
            GunJson.set(Target.GUN, data, "bullet.extra_damage.armor_ignore", new JsonPrimitive(0.5));
            GunJson.remove(data, "burst_data");
            JsonObject patch = GunJson.diff(base, data);
            check(GunJson.same(GunJson.merge(base, patch), data), id + " merge(diff)");
            GunOverrides.set(server, id, patch);
            GunData live = CommonAssetsManager.getInstance().getGunData(id.id());
            check(live.getWeight() == 9.5F && live.getHeatData().getHeatMax() == 50.0F
                    && live.getBulletData().getExtraDamage().getArmorIgnore() == 0.5F && live.getBurstData().getCount() == 3, id + " values");
            count++;
        }
        check(count >= 40, "only " + count + " guns");
        check(GunOverrides.resetAll(server) > 0 && GunOverrides.changedIds().isEmpty(), "reset all");
        h.succeed();
    }

    /** TaCZ を壊す値は受け付けず、前の状態が残る */
    @GameTest(template = "empty", batch = "invalid", timeoutTicks = 2400)
    public static void invalidValuesAreRejected(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        GunOverrides.resetAll(server);
        JsonObject good = json("{\"rpm\": 777}");
        GunOverrides.set(server, AK, good);
        for (String bad : List.of(
                "{\"rpm\": 0}", "{\"rpm\": 100.5}", "{\"rpm\": \"fast\"}", "{\"rpm\": NaN}", "{\"ammo_amount\": 0}",
                "{\"ammo\": \"tacz:no_such_ammo\"}", "{\"ammo\": null}", "{\"script\": \"tacz:no_such_script\"}",
                "{\"fire_mode\": []}", "{\"fire_mode\": null}", "{\"fire_mode\": [\"laser\"]}", "{\"bolt\": \"rubber\"}",
                "{\"extended_mag_ammo_amount\": [40]}", "{\"bullet\": {\"bullet_amount\": 100000}}", "{\"bullet\": 5}",
                "{\"bullet\": {\"extra_damage\": {\"damage_adjust\": [{\"distance\": \"far\", \"damage\": 1}]}}}",
                "{\"recoil\": {\"pitch\": [{\"time\": 0, \"value\": [1, 1]}]}}",
                "{\"recoil\": {\"pitch\": [{\"time\": 0, \"value\": [1, 1]}, {\"time\": 0, \"value\": [1, 1]}]}}",
                "{\"recoil\": {\"yaw\": [{\"time\": 0, \"value\": [2, 1]}, {\"time\": 1, \"value\": [0, 0]}]}}",
                "{\"rpm\": 10, \"heat\": {\"max\": 10, \"min_rpm_mod\": 0.05, \"max_rpm_mod\": 1}}",
                "{\"exclusive_attachments\": {\"tacz:scope_standard_8x\": {\"weight\": \"heavy\"}}}")) {
            boolean rejected = false;
            try {
                GunOverrides.set(server, AK, json(bad));
            } catch (GunDataException e) {
                rejected = true;
            }
            check(rejected, "accepted " + bad);
            check(GunJson.same(GunOverrides.patch(AK), good), "patch changed by " + bad);
            check(CommonAssetsManager.getInstance().getGunData(AK.id()).getRoundsPerMinute() == 777, "live data changed by " + bad);
        }
        GunOverrides.resetAll(server);
        h.succeed();
    }

    private static AttachmentData partData() {
        return CommonAssetsManager.getInstance().getAttachmentData(PART.id());
    }

    /** アタッチメントの全項目を 1 つずつ変え、銃に付けたときの性能（または TaCZ が読んだ値）が変わることを確かめる */
    @GameTest(template = "empty", batch = "attachment_fields", timeoutTicks = 2400)
    public static void everyAttachmentFieldReachesTacz(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        GunOverrides.resetAll(server);
        LivingEntity zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, 1, 2, 1);
        ItemStack gun = GunItemBuilder.create().setId(AK_GUN).putAttachment(AttachmentType.MUZZLE, PART_ITEM).build();
        zombie.setItemInHand(InteractionHand.MAIN_HAND, gun);
        check(IGun.getIGunOrNull(gun).getAttachmentId(gun, AttachmentType.MUZZLE).equals(PART_ITEM), "the part is not attached");
        AttachmentPropertyManager.postChangeEvent(zombie, gun);
        AttachmentData live = partData();

        for (String path : AttachmentSchema.MODIFIERS) {
            for (String part : List.of("addend", "percent", "multiplier", "function")) {
                // 元の値が 0 でも割合や倍率の違いが見えるように、先に 1 を足しておく。爆発の補正は爆発する弾にだけ効く
                JsonObject data = GunOverrides.base(PART);
                GunJson.remove(data, path);
                GunJson.set(Target.ATTACHMENT, data, "explosion.explode", new JsonPrimitive(true));
                GunJson.set(Target.ATTACHMENT, data, path + ".addend", new JsonPrimitive(1));
                GunOverrides.set(server, PART, GunJson.diff(GunOverrides.base(PART), data));
                String before = heldProperties(zombie);
                GunJson.set(Target.ATTACHMENT, data, path + "." + part, part.equals("function") ? new JsonPrimitive("y = x + 7") : new JsonPrimitive(4));
                GunOverrides.set(server, PART, GunJson.diff(GunOverrides.base(PART), data));
                check(!heldProperties(zombie).equals(before), path + "." + part + " has no effect");
            }
        }
        GunOverrides.resetAll(server);
        for (GunSchema.Field field : AttachmentSchema.fields()) {
            if (!AttachmentSchema.supported(field.path()) || AttachmentSchema.MODIFIERS.stream().anyMatch(m -> field.path().startsWith(m + "."))) continue;
            JsonElement value = field.kind() == GunSchema.Kind.LIST
                    ? JsonParser.parseString(field.path().equals("melee.effects") ? "[{\"id\": \"minecraft:poison\", \"time\": 5}]" : "[{\"plane_angle\": 5, \"out_angle\": 50}]")
                    : field.path().equals("extended_mag_level") ? new JsonPrimitive(2)
                    : otherValue(field, AttachmentSchema.defaultValue(field.path()));
            String before = heldProperties(zombie) + describe(live);
            JsonObject data = GunOverrides.base(PART);
            GunJson.set(Target.ATTACHMENT, data, field.path(), value);
            GunOverrides.set(server, PART, GunJson.diff(GunOverrides.base(PART), data));
            check(partData() == live, "the AttachmentData object was replaced");
            check(!(heldProperties(zombie) + describe(live)).equals(before), field.path() + " has no effect");
            GunOverrides.resetAll(server);
            check((heldProperties(zombie) + describe(live)).equals(before), field.path() + " was not reset");
        }

        // 計算の順番：(元 + 足す) × 割合 × 倍率 → 式
        float damage = heldDamages(zombie).getFirst().getDamage();
        GunOverrides.set(server, PART, json("{\"damage\": {\"addend\": 1, \"percent\": 0.5, \"multiplier\": 2, \"function\": \"y = x + 3\"}}"));
        check(Math.abs(heldDamages(zombie).getFirst().getDamage() - ((damage + 1) * 1.5F * 2 + 3)) < 0.01F,
                "damage " + damage + " -> " + heldDamages(zombie).getFirst().getDamage());
        GunOverrides.resetAll(server);
        h.succeed();
    }

    /** 古い書き方のものも含めて、入っている全部のアタッチメントで、編集しても変えていない性能が変わらない */
    @GameTest(template = "empty", batch = "all_attachments", timeoutTicks = 2400)
    public static void everyAttachmentKeepsItsOtherStats(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        GunOverrides.resetAll(server);
        int count = 0;
        for (Map.Entry<ResourceLocation, CommonAttachmentIndex> e : List.copyOf(TimelessAPI.getAllCommonAttachmentIndex())) {
            DataKey id = DataKey.attachment(e.getValue().getPojo().getData());
            // 同じデータを使う部品がいくつもある
            if (GunOverrides.isChanged(id)) continue;
            JsonObject base = GunOverrides.base(id);
            check(GunJson.diff(base, base).size() == 0, id + " base");
            AttachmentData live = e.getValue().getData();
            String before = describe(live);
            GunOverrides.set(server, id, json("{\"extended_mag_level\": " + (live.getExtendedMagLevel() + 1) % 4 + "}"));
            GunOverrides.set(server, id, json("{\"silence\": {\"use_silence_sound\": true}}"));
            check(describe(live).contains("true"), id + " was not changed");
            GunOverrides.set(server, id, json("{\"movement_speed\": {\"aim\": 0}}"));
            String after = describe(live).replace("movement_speed=" + DUMP.toJson(new com.tacz.guns.resource.pojo.data.gun.MoveSpeed()) + "\n", "");
            check(rounded(after).equals(rounded(before)), id + "\n" + before + "\n->\n" + after);
            count++;
        }
        check(count >= 60, "only " + count + " attachments");
        GunOverrides.resetAll(server);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "invalid_attachments", timeoutTicks = 2400)
    public static void invalidAttachmentValuesAreRejected(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        GunOverrides.resetAll(server);
        JsonObject good = json("{\"weight\": 3}");
        GunOverrides.set(server, PART, good);
        List<String> bads = new ArrayList<>(List.of(
                "{\"damage\": 5}", "{\"damage\": {\"multiplier\": -1}}", "{\"damage\": {\"addend\": \"many\"}}", "{\"recoil\": {\"pitch\": 1}}",
                "{\"extended_mag_level\": 4}", "{\"extended_mag_level\": 1.5}", "{\"melee\": {\"effects\": {\"id\": \"minecraft:poison\"}}}", "{\"melee\": {\"effects\": [3]}}",
                "{\"explosion\": {\"radius\": {\"multiplier\": 500}}}", "{\"rpm\": {\"function\": 3}}", "{\"weight\": \"heavy\"}"));
        // 式の間違いを調べられるのは 1.2.0 以降
        if (AttachmentSchema.supported("flash_hider")) bads.add("{\"rpm\": {\"function\": \"y = = 3\"}}");
        for (String bad : bads) {
            boolean rejected = false;
            try {
                GunOverrides.set(server, PART, json(bad));
            } catch (GunDataException e) {
                rejected = true;
            }
            check(rejected, "accepted " + bad);
            check(GunJson.same(GunOverrides.patch(PART), good) && partData().getWeight() == 3.0F, "changed by " + bad);
        }
        GunOverrides.resetAll(server);
        h.succeed();
    }

    /** 古い書き方の値は TaCZ が float で読むので、0.015 が 0.01499999… になる。その差は無視する */
    private static String rounded(String text) {
        return java.util.regex.Pattern.compile("-?\\d+\\.\\d+").matcher(text).replaceAll(m -> String.format(java.util.Locale.ROOT, "%.4f", Double.parseDouble(m.group())));
    }

    /** 構えている銃の、アタッチメント込みの性能 */
    private static String heldProperties(LivingEntity holder) {
        StringBuilder text = new StringBuilder();
        for (String id : new java.util.TreeSet<>(AttachmentPropertyManager.getModifiers().keySet())) {
            Object value = IGunOperator.fromLivingEntity(holder).getCacheProperty().getCache(id);
            if (value instanceof ParameterizedCachePair<?, ?> pair) {
                value = pair.left().eval(1.0) + " " + pair.right().eval(1.0);
            }
            text.append(id).append('=').append(DUMP.toJson(value)).append('\n');
        }
        return text.toString();
    }

    /** TaCZ が読んだアタッチメントのデータ。補正の部分は項目名の順に並べる */
    private static String describe(AttachmentData data) {
        StringBuilder text = new StringBuilder();
        new TreeMap<>(data.getModifier()).forEach((id, p) -> text.append(id).append('=').append(DUMP.toJson(p.getValue())).append('\n'));
        for (java.lang.reflect.Field f : AttachmentData.class.getDeclaredFields()) {
            if (f.getName().equals("modifier") || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            try {
                text.append(f.getName()).append('=').append(DUMP.toJson(f.get(data))).append('\n');
            } catch (IllegalAccessException e) {
                throw new GameTestAssertException(e.toString());
            }
        }
        return text.toString();
    }

    private static final DataKey AK_RECIPE = DataKey.recipe(new ResourceLocation("tacz", "gun/ak47"));
    private static final DataKey AMMO_RECIPE = DataKey.recipe(new ResourceLocation("tacz", "ammo/9mm"));
    private static final DataKey RPG_RECIPE = DataKey.recipe(new ResourceLocation("tacz", "gun/rpg7"));

    @org.jetbrains.annotations.Nullable
    private static com.tacz.guns.crafting.GunSmithTableRecipe recipe(MinecraftServer server, DataKey key) {
        return (com.tacz.guns.crafting.GunSmithTableRecipe) server.getRecipeManager().byKey(key.id()).orElse(null);
    }

    /** 作業台のレシピ：反映、使えない値の拒否、/reload、データパックへの書き出し */
    @GameTest(template = "empty", batch = "recipes", timeoutTicks = 2400)
    public static void recipesCanBeChanged(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        Path installed = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK_FILE);
        GunOverrides.resetAll(server);
        int total = server.getRecipeManager().getRecipes().size();
        check(GunOverrides.ids(Target.RECIPE).size() > 100, "recipes were not found");
        check(GunOverrides.ids(Target.RECIPE).stream().allMatch(k -> recipe(server, k) != null), "a listed recipe is not loaded");
        int inputs = recipe(server, AK_RECIPE).getInputs().size();
        int made = recipe(server, AMMO_RECIPE).getOutput().getCount();

        GunOverrides.set(server, AK_RECIPE, json("{\"materials\": [{\"item\": {\"item\": \"minecraft:dirt\"}, \"count\": 3}, "
                + "{\"item\": {\"type\": \"forge:partial_nbt\", \"item\": \"tacz:modern_kinetic_gun\", \"nbt\": {\"GunId\": \"tacz:m4a1\"}}}]}"));
        GunOverrides.set(server, AMMO_RECIPE, json("{\"result\": {\"count\": 7}}"));
        GunOverrides.set(server, RPG_RECIPE, json("{\"disabled\": true}"));
        Runnable changed = () -> {
            com.tacz.guns.crafting.GunSmithTableRecipe ak = recipe(server, AK_RECIPE);
            check(ak.getInputs().size() == 2 && ak.getInputs().get(0).getCount() == 3
                    && ak.getInputs().get(0).getIngredient().test(new ItemStack(net.minecraft.world.item.Items.DIRT)), "ak47 materials");
            net.minecraft.world.item.crafting.Ingredient gun = ak.getInputs().get(1).getIngredient();
            check(gun.test(GunItemBuilder.create().setId(new ResourceLocation("tacz", "m4a1")).build())
                    && !gun.test(GunItemBuilder.create().setId(new ResourceLocation("tacz", "glock_17")).build()), "a gun as a material");
            check(IGun.getIGunOrNull(ak.getOutput()).getGunId(ak.getOutput()).equals(AK_GUN), "ak47 result");
            check(recipe(server, AMMO_RECIPE).getOutput().getCount() == 7, "ammo count");
            check(recipe(server, RPG_RECIPE) == null, "the disabled recipe is still there");
            check(server.getRecipeManager().getRecipes().size() == total - 1, "other recipes changed");
        };
        Runnable original = () -> {
            check(recipe(server, AK_RECIPE).getInputs().size() == inputs && recipe(server, AMMO_RECIPE).getOutput().getCount() == made
                    && recipe(server, RPG_RECIPE) != null && server.getRecipeManager().getRecipes().size() == total, "not the original recipes");
        };
        changed.run();
        for (String bad : List.of("{\"materials\": []}", "{\"materials\": null}", "{\"materials\": [{\"count\": 1}]}",
                "{\"materials\": [{\"item\": {\"item\": \"minecraft:no_such_item\"}}]}", "{\"materials\": [{\"item\": {\"item\": \"minecraft:dirt\"}, \"count\": 0}]}",
                "{\"result\": {\"count\": 1000}}", "{\"disabled\": \"yes\"}")) {
            boolean rejected = false;
            try {
                GunOverrides.set(server, AK_RECIPE, json(bad));
            } catch (GunDataException e) {
                rejected = true;
            }
            check(rejected, "accepted " + bad);
        }
        changed.run();
        Path exported = GunOverrides.exportDatapack();
        h.startSequence()
                .thenExecute(() -> reload(server, false))
                .thenWaitUntil(() -> check(!reloading, "still reloading"))
                .thenExecute(() -> {
                    changed.run();
                    run(() -> {
                        GunOverrides.resetAll(server);
                        Files.copy(exported, installed, StandardCopyOption.REPLACE_EXISTING);
                        Files.delete(exported);
                    });
                    original.run();
                    reload(server, true);
                })
                .thenWaitUntil(() -> check(!reloading, "still reloading"))
                .thenExecute(() -> {
                    check(GunOverrides.changedIds().isEmpty(), "the record should be empty");
                    changed.run();
                    reload(server, false);
                })
                .thenWaitUntil(() -> check(!reloading, "still reloading"))
                .thenExecute(() -> {
                    original.run();
                    installed.toFile().deleteOnExit();
                })
                .thenSucceed();
    }

    /** プリセット：保存、切り替え、読み込む前の設定の控え、使えない名前、壊れたファイル、削除 */
    @GameTest(template = "empty", batch = "presets", timeoutTicks = 2400)
    public static void presetsReplaceEverything(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        GunOverrides.resetAll(server);
        String first = "テスト 用";
        GunOverrides.set(server, AK, json("{\"rpm\": 111}"));
        GunOverrides.set(server, AK_RECIPE, json("{\"result\": {\"count\": 2}}"));
        GunOverrides.setAllowed(server, Target.GUN, AK_GUN, Map.of(PART_ITEM, false));
        GunOverrides.savePreset(first);

        GunOverrides.resetAll(server);
        GunOverrides.set(server, RPG, json("{\"rpm\": 222}"));
        check(GunOverrides.loadPreset(server, first) == 3, "preset size");
        GunData ak = CommonAssetsManager.getInstance().getGunData(AK.id());
        GunData rpg = CommonAssetsManager.getInstance().getGunData(RPG.id());
        check(ak.getRoundsPerMinute() == 111 && rpg.getRoundsPerMinute() != 222 && recipe(server, AK_RECIPE).getOutput().getCount() == 2
                && !Compatibility.allowed(AK_GUN, PART_ITEM), "the preset was not applied");
        // 読み込む前の設定に戻れる
        GunOverrides.loadPreset(server, GunOverrides.AUTO_BACKUP);
        check(ak.getRoundsPerMinute() != 111 && rpg.getRoundsPerMinute() == 222 && recipe(server, AK_RECIPE).getOutput().getCount() == 1
                && Compatibility.allowed(AK_GUN, PART_ITEM), "could not go back");

        for (String bad : List.of("", " ", "../evil", "a/b", "a\\b", "c:x", "CON", "nul.txt", ".hidden", "dot.", " space", "x".repeat(41))) {
            boolean rejected = false;
            try {
                GunOverrides.savePreset(bad);
            } catch (GunDataException e) {
                rejected = true;
            }
            check(rejected, "accepted the name '" + bad + "'");
        }
        Path broken = GunOverrides.presetDir().resolve("broken.json");
        Files.writeString(broken, "{ broken");
        boolean failed = false;
        try {
            GunOverrides.loadPreset(server, "broken");
        } catch (JsonParseException e) {
            failed = true;
        }
        check(failed && rpg.getRoundsPerMinute() == 222, "a broken preset changed something");
        Map<String, Integer> sizes = new TreeMap<>();
        GunOverrides.presets().forEach(p -> sizes.put(p.name(), p.size()));
        check(sizes.get(first) == 3 && sizes.get("broken") == -1 && sizes.containsKey(GunOverrides.AUTO_BACKUP), "preset list " + sizes);
        for (String name : List.copyOf(sizes.keySet())) {
            GunOverrides.deletePreset(name);
        }
        check(GunOverrides.presets().isEmpty(), "presets were not deleted");
        GunOverrides.resetAll(server);
        h.succeed();
    }

    private static ItemStack attachment(ResourceLocation id) {
        return com.tacz.guns.api.item.builder.AttachmentItemBuilder.create().setId(id).build();
    }

    /** TaCZ の改造と同じ判定：種類の枠があり、その部品が許されているか */
    private static boolean canAttach(ItemStack gun, ResourceLocation id) {
        IGun iGun = IGun.getIGunOrNull(gun);
        return iGun.allowAttachment(gun, attachment(id)) && iGun.allowAttachmentType(gun, TimelessAPI.getCommonAttachmentIndex(id).orElseThrow().getType());
    }

    /** 付けられる相手の追加と削除：反映、保存、/reload、データパックへの書き出し、後始末 */
    @GameTest(template = "empty", batch = "compatibility", timeoutTicks = 2400)
    public static void compatibilityCanBeChanged(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        Path installed = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK_FILE);
        GunOverrides.resetAll(server);
        ItemStack gun = GunItemBuilder.create().setId(AK_GUN).build();
        List<ResourceLocation> all = TimelessAPI.getAllCommonAttachmentIndex().stream().map(Map.Entry::getKey).sorted().toList();
        List<ResourceLocation> original = all.stream().filter(id -> canAttach(gun, id)).toList();
        for (ResourceLocation id : all) {
            check(Compatibility.allowed(AK_GUN, id) == original.contains(id), "the list shown for " + id + " differs from TaCZ");
        }
        // 銃に元は無い種類の枠も要るものを選ぶ
        ResourceLocation added = all.stream().filter(id -> !IGun.getIGunOrNull(gun).allowAttachmentType(gun, TimelessAPI.getCommonAttachmentIndex(id).orElseThrow().getType()))
                .findFirst().orElseThrow();
        ResourceLocation removed = PART_ITEM;
        check(original.contains(removed), "the part is not usable at first");

        GunOverrides.setAllowed(server, Target.GUN, AK_GUN, Map.of(added, true));
        GunOverrides.setAllowed(server, Target.GUN, AK_GUN, Map.of(removed, false));
        Runnable changed = () -> {
            for (ResourceLocation id : all) {
                check(canAttach(gun, id) == (id.equals(added) || original.contains(id) && !id.equals(removed)), "wrong result for " + id);
            }
        };
        changed.run();
        ItemStack equipped = gun.copy();
        IGun.getIGunOrNull(equipped).installAttachment(equipped, attachment(added));
        check(IGun.getIGunOrNull(equipped).getAttachmentId(equipped, TimelessAPI.getCommonAttachmentIndex(added).orElseThrow().getType()).equals(added), "could not be attached");
        check(Compatibility.isChanged(Target.GUN, AK_GUN) && Compatibility.isChanged(Target.ATTACHMENT, added), "not marked as changed");

        // 元と同じにすれば記録は残らない。部品の側からも戻せる
        GunOverrides.setAllowed(server, Target.GUN, AK_GUN, Map.of(added, false));
        GunOverrides.setAllowed(server, Target.ATTACHMENT, removed, Map.of(AK_GUN, true));
        check(Compatibility.changes().isEmpty() && canAttach(gun, removed) && !canAttach(gun, added), "not back to the original");
        // まとめて全部外して、まとめて元に戻す
        GunOverrides.setAllowed(server, Target.GUN, AK_GUN, all.stream().collect(java.util.stream.Collectors.toMap(id -> id, id -> false)));
        check(all.stream().noneMatch(id -> canAttach(gun, id)), "remove all");
        GunOverrides.setAllowed(server, Target.GUN, AK_GUN, all.stream().collect(java.util.stream.Collectors.toMap(id -> id, original::contains)));
        check(Compatibility.changes().isEmpty() && all.stream().filter(id -> canAttach(gun, id)).toList().equals(original), "restore all");
        boolean rejected = false;
        try {
            GunOverrides.setAllowed(server, Target.GUN, AK_GUN, Map.of(new ResourceLocation("tacz", "no_such_part"), true));
        } catch (GunDataException e) {
            rejected = true;
        }
        check(rejected, "an unknown part was accepted");
        GunOverrides.setAllowed(server, Target.GUN, AK_GUN, Map.of(added, true));
        GunOverrides.setAllowed(server, Target.GUN, AK_GUN, Map.of(removed, false));
        GunOverrides.reloadFile(server);
        changed.run();
        Path exported = GunOverrides.exportDatapack();

        h.startSequence()
                .thenExecute(() -> reload(server, false))
                .thenWaitUntil(() -> check(!reloading, "still reloading"))
                .thenExecute(() -> {
                    changed.run();
                    run(() -> {
                        GunOverrides.resetAll(server);
                        Files.copy(exported, installed, StandardCopyOption.REPLACE_EXISTING);
                        Files.delete(exported);
                    });
                    check(all.stream().filter(id -> canAttach(gun, id)).toList().equals(original), "reset all");
                    reload(server, true);
                })
                .thenWaitUntil(() -> check(!reloading, "still reloading"))
                .thenExecute(() -> {
                    // 記録は空なので、データパックだけで同じ結果になっている
                    check(Compatibility.changes().isEmpty(), "the record should be empty");
                    changed.run();
                    reload(server, false);
                })
                .thenWaitUntil(() -> check(!reloading, "still reloading"))
                .thenExecute(() -> {
                    check(all.stream().filter(id -> canAttach(gun, id)).toList().equals(original), "cleanup");
                    installed.toFile().deleteOnExit();
                })
                .thenSucceed();
    }

    /** 変更 → その場で反映 → 保存 → /reload 後も維持 → 書き出したデータパックだけで同じ値 → 後始末 */
    @GameTest(template = "empty", batch = "unmodded", timeoutTicks = 2400)
    public static void unmoddedClientsGetTheChanges(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        GunOverrides.resetAll(server);
        var cache = CommonAssetsManager.getInstance().getNetworkCache();
        check(UnmoddedClients.withCompatibility(cache) == cache, "nothing to change");
        List<ResourceLocation> all = TimelessAPI.getAllCommonAttachmentIndex().stream().map(Map.Entry::getKey).sorted().toList();
        int slots = 0;
        for (Map.Entry<ResourceLocation, CommonGunIndex> gun : List.copyOf(TimelessAPI.getAllCommonGunIndex())) {
            ResourceLocation gunId = gun.getKey();
            ResourceLocation added = all.stream().filter(id -> !Compatibility.original(gunId, id)).findFirst().orElse(null);
            if (added == null) continue;
            GunOverrides.setAllowed(server, Target.GUN, gunId, Map.of(added, true));
            slots += checkUnmodded(gunId, all);
            ResourceLocation removed = all.stream().filter(id -> Compatibility.original(gunId, id)).findFirst().orElse(null);
            if (removed != null) {
                GunOverrides.setAllowed(server, Target.GUN, gunId, Map.of(removed, false));
                checkUnmodded(gunId, all);
            }
            GunOverrides.resetAll(server);
        }
        check(slots > 0, "no gun got a new slot");
        JsonObject patch = JsonParser.parseString("{\"rpm\": 321}").getAsJsonObject();
        GunOverrides.set(server, AK, patch);
        check(CommonAssetsManager.getInstance().getNetworkCache().get(DataType.GUN_DATA).get(AK.id()).contains("321"), "the stats are not in the sync data");
        check(!UnmoddedClients.createMessages(CommonAssetsManager.getInstance().getNetworkCache()).isEmpty(), "no packets");
        GunOverrides.resetAll(server);
        h.succeed();
    }

    /** TaCZ だけのクライアントが受信したときと同じ読み方をして、付けられる部品が一致することを確かめる。@return 枠が増えたら 1 */
    private static int checkUnmodded(ResourceLocation gunId, List<ResourceLocation> all) {
        var before = CommonAssetsManager.getInstance().getNetworkCache();
        CommonNetworkCache client = CommonNetworkCache.INSTANCE;
        client.fromNetwork(UnmoddedClients.withCompatibility(before));
        GunData data = client.getGunData(TimelessAPI.getCommonGunIndex(gunId).orElseThrow().getPojo().getData());
        List<String> expanded = new ArrayList<>();
        LinkedList<String> open = new LinkedList<>(client.getAllowAttachmentTags(gunId));
        while (!open.isEmpty()) {
            String entry = open.poll();
            if (entry.startsWith("#")) {
                var content = client.getAttachmentTags(new ResourceLocation(entry.substring(1)));
                if (content != null) open.addAll(content);
            } else {
                expanded.add(entry);
            }
        }
        var tags = CommonAssetsManager.get().getAllowAttachmentTags(gunId);
        if (tags != null) {
            check(tags.stream().filter(tag -> tag.contains(":adapter/")).allMatch(client.getAllowAttachmentTags(gunId)::contains), gunId + " lost its adapters");
        }
        ItemStack stack = GunItemBuilder.create().setId(gunId).build();
        for (ResourceLocation id : all) {
            check(canAttach(stack, id) == Compatibility.allowed(gunId, id), gunId + " and " + id + ": TaCZ on the server disagrees");
            AttachmentType type = TimelessAPI.getCommonAttachmentIndex(id).orElseThrow().getType();
            boolean seen = expanded.contains(id.toString()) && data.getAllowAttachments() != null && data.getAllowAttachments().contains(type);
            check(seen == Compatibility.allowed(gunId, id), gunId + " and " + id + ": an unmodded client sees " + seen);
        }
        List<AttachmentType> original = TimelessAPI.getCommonGunIndex(gunId).orElseThrow().getGunData().getAllowAttachments();
        int grown = data.getAllowAttachments().size() - (original == null ? 0 : original.size());
        client.fromNetwork(Map.of());
        return grown > 0 ? 1 : 0;
    }

    @GameTest(template = "empty", batch = "files", timeoutTicks = 2400)
    public static void editSaveReloadExport(GameTestHelper h) throws Exception {
        MinecraftServer server = h.getLevel().getServer();
        Path installed = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK_FILE);
        GunOverrides.resetAll(server);

        LivingEntity zombie = h.spawnWithNoFreeWill(EntityType.ZOMBIE, 1, 2, 1);
        zombie.setItemInHand(InteractionHand.MAIN_HAND, GunItemBuilder.create().setId(AK_GUN).setFireMode(FireMode.AUTO).build());
        AttachmentPropertyManager.postChangeEvent(zombie, zombie.getMainHandItem());
        float before = heldDamages(zombie).getFirst().getDamage();

        JsonObject ak = json("{\"rpm\": 432, \"ammo_amount\": 77, \"fire_mode\": [\"semi\"], \"bullet\": {\"ignite\": {\"entity\": true}, "
                + "\"extra_damage\": {\"damage_adjust\": [{\"distance\": 10, \"damage\": 50}, {\"distance\": \"infinite\", \"damage\": 3}]}}}");
        JsonObject rpg = json("{\"bullet\": {\"explosion\": {\"damage\": 7}, \"damage\": 1}}");
        GunOverrides.set(server, AK, ak);
        GunOverrides.set(server, RPG, rpg);
        GunOverrides.set(server, PART, json("{\"weight\": 12.5}"));

        // 持ったままの銃にすぐ効く。使えなくなった射撃モードは切り替わる
        check(heldDamages(zombie).size() == 2 && heldDamages(zombie).getFirst().getDamage() == 50.0F && before != 50.0F, "held gun damage");
        check(IGunOperator.fromLivingEntity(zombie).getCacheProperty().<Integer>getCache(RpmModifier.ID) == 432, "held gun rpm");
        check(IGun.getMainHandFireMode(zombie) == FireMode.SEMI, "held gun fire mode");
        checkChanged(true);
        check(Files.readString(GunOverrides.saveFile()).contains("tacz:ak47_data"), "not saved");

        // 手で書き換えたファイル。使えない値の銃だけ元の性能になり、書いた内容は残る
        Files.writeString(GunOverrides.saveFile(), "{\"guns\":{\"tacz:ak47_data\":{\"rpm\":-1},\"tacz:rpg7_data\":{\"weight\":1}}}");
        boolean failed = false;
        try {
            GunOverrides.reloadFile(server);
        } catch (GunDataException e) {
            failed = true;
        }
        check(failed && index().getGunData().getRoundsPerMinute() == GunOverrides.base(AK).get("rpm").getAsInt(), "bad entry was used");
        check(CommonAssetsManager.getInstance().getGunData(RPG.id()).getWeight() == 1.0F, "good entry was not used");
        check(GunOverrides.patch(AK).get("rpm").getAsInt() == -1, "the bad entry was lost");

        // 壊れたファイルは読まず、次の保存の前に控えを取る
        Path broken = GunOverrides.saveFile().resolveSibling("guns.broken.json");
        Files.writeString(GunOverrides.saveFile(), "{ broken");
        failed = false;
        try {
            GunOverrides.reloadFile(server);
        } catch (JsonParseException e) {
            failed = true;
        }
        check(failed, "a broken file was accepted");
        GunOverrides.set(server, AK, ak);
        GunOverrides.set(server, RPG, rpg);
        GunOverrides.set(server, PART, json("{\"weight\": 12.5}"));
        check(Files.readString(broken).equals("{ broken"), "no backup of the broken file");
        Files.delete(broken);

        Path exported = GunOverrides.exportDatapack();
        check(exported != null, "nothing exported");
        h.startSequence()
                .thenExecute(() -> reload(server, false))
                .thenWaitUntil(() -> check(!reloading, "still reloading"))
                .thenExecute(() -> {
                    checkChanged(true);
                    run(() -> {
                        GunOverrides.resetAll(server);
                        Files.copy(exported, installed, StandardCopyOption.REPLACE_EXISTING);
                        Files.delete(exported);
                    });
                    checkChanged(false);
                    reload(server, true);
                })
                .thenWaitUntil(() -> check(!reloading, "still reloading"))
                .thenExecute(() -> {
                    // 保存ファイルは空なので、値はデータパックから来ている
                    check(GunOverrides.changedIds().isEmpty(), "the save file should be empty");
                    checkChanged(true);
                    reload(server, false);
                })
                .thenWaitUntil(() -> check(!reloading, "still reloading"))
                .thenExecute(() -> {
                    checkChanged(false);
                    // Windows ではパックを開いている間は消せないことがある。残っても次回の実行で上書きする
                    installed.toFile().deleteOnExit();
                })
                .thenSucceed();
    }

    private static CommonGunIndex index() {
        return TimelessAPI.getCommonGunIndex(AK_GUN).orElseThrow();
    }

    /** 計算に使う値と、参加者に送る JSON の両方を確かめる */
    private static void checkChanged(boolean changed) {
        GunData ak = index().getGunData();
        check((ak.getRoundsPerMinute() == 432 && ak.getAmmoAmount() == 77 && ak.getFireModeSet().equals(List.of(FireMode.SEMI))
                && ak.getBulletData().getIgnite().isIgniteEntity() && !ak.getBulletData().getIgnite().isIgniteBlock()
                && ak.getBulletData().getExtraDamage().getDamageAdjust().size() == 2) == changed, "ak47 changed != " + changed);
        GunData rpg = CommonAssetsManager.getInstance().getGunData(RPG.id());
        check((rpg.getBulletData().getExplosionData().getDamage() == 7.0F && rpg.getBulletData().getDamageAmount() == 1.0F) == changed, "rpg7 changed != " + changed);
        check((partData().getWeight() == 12.5F) == changed, "attachment changed != " + changed);
        JsonElement weight = json(CommonAssetsManager.getInstance().getNetworkCache().get(DataType.ATTACHMENT_DATA).get(PART.id())).get("weight");
        check((weight != null && weight.getAsFloat() == 12.5F) == changed, "synced attachment " + weight);
        JsonObject synced = json(CommonAssetsManager.getInstance().getNetworkCache().get(DataType.GUN_DATA).get(AK.id()));
        check((synced.get("rpm").getAsInt() == 432) == changed, "synced rpm " + synced.get("rpm"));
    }

    private static volatile boolean reloading;

    private static void reload(MinecraftServer server, boolean withTestPack) {
        PackRepository packs = server.getPackRepository();
        packs.reload();
        List<String> ids = new ArrayList<>(packs.getSelectedIds());
        ids.remove("file/" + PACK_FILE);
        if (withTestPack) {
            check(packs.isAvailable("file/" + PACK_FILE), "the exported pack is not recognized");
            ids.add("file/" + PACK_FILE);
        }
        reloading = true;
        server.reloadResources(ids).whenComplete((v, e) -> reloading = false);
    }

    /** 範囲の中で、元と違う値 */
    private static JsonElement otherValue(GunSchema.Field field, JsonElement old) {
        JsonElement current = old == null ? GunSchema.defaultValue(field.path()) : old;
        return switch (field.kind()) {
            case BOOL -> new JsonPrimitive(current == null || !current.getAsBoolean());
            case CHOICE -> new JsonPrimitive(field.options().stream().filter(o -> !o.equals(current.getAsString())).findFirst().orElseThrow());
            case ID -> new JsonPrimitive(field.path().equals("ammo") ? "tacz:9mm" : "tacz:m870_gun_logic");
            case INTEGER -> new JsonPrimitive((int) Math.min(field.max(), Math.max(field.min(), 1) + 6));
            default -> new JsonPrimitive(Math.min(field.max(), Math.max(field.min(), 0) + 0.625));
        };
    }

    private static JsonElement read(GunData live, String path) {
        // アタッチメントの性能などは書き出せないので、見たい部分だけを JSON にする
        String top = path.split("\\.")[0];
        for (java.lang.reflect.Field f : GunData.class.getDeclaredFields()) {
            com.google.gson.annotations.SerializedName name = f.getAnnotation(com.google.gson.annotations.SerializedName.class);
            if (name == null || !name.value().equals(top)) continue;
            f.setAccessible(true);
            try {
                JsonObject o = new JsonObject();
                o.add(top, DUMP.toJsonTree(f.get(live), f.getGenericType()));
                return GunJson.get(o, path);
            } catch (IllegalAccessException e) {
                throw new GameTestAssertException(e.toString());
            }
        }
        return null;
    }

    private static boolean sameValue(JsonElement a, JsonElement b) {
        if (b.getAsJsonPrimitive().isNumber()) return Math.abs(a.getAsDouble() - b.getAsDouble()) < 1.0E-4;
        return a.equals(b);
    }

    private static LinkedList<ExtraDamage.DistanceDamagePair> heldDamages(LivingEntity holder) {
        return IGunOperator.fromLivingEntity(holder).getCacheProperty().getCache(DamageModifier.ID);
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private interface IoAction {
        void run() throws IOException, GunDataException;
    }

    private static void run(IoAction action) {
        try {
            action.run();
        } catch (IOException | GunDataException e) {
            throw new GameTestAssertException(e.toString());
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new GameTestAssertException(message);
    }
}
