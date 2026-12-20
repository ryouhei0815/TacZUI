package com.ryouhei.taczui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.ryouhei.taczui.network.TaczUiNetwork;
import com.ryouhei.taczui.network.UnmoddedClients;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.crafting.GunSmithTableRecipe;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 変更した銃とアタッチメントの性能、作業台のレシピの管理（サーバー側）：読み込み時の差し込み、その場での反映、ファイルへの保存と書き出し。
 * 変更は、TaCZ のデータと同じ構造の差分（{@link GunJson}）で持つ。
 */
public final class GunOverrides {
    /** 差分の null は「項目を消す」の意味なので、省かずに書く */
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create();

    /** ガンパックに書かれた、変更前のデータ */
    private static final Map<DataKey, JsonObject> BASE = new HashMap<>();
    /** 保存ファイルの中身。今は入っていないガンパックの分も消さずに残す */
    private static final Map<DataKey, JsonObject> SAVED = new TreeMap<>();
    /** 保存ファイルに使えない値が書かれていて、元の性能で動いているもの */
    private static final Set<DataKey> REJECTED = new HashSet<>();
    /** 保存ファイルが読めなかった。次に保存するとき、手で書いた内容を消さないよう控えを取る */
    private static boolean fileBroken;
    /** 保存ファイルの中で、銃とアタッチメントの組の変更を書く所 */
    private static final String ALLOW_ATTACHMENTS = "allow_attachments";
    private static final Map<Target, GunDataHolder> HOLDERS = new EnumMap<>(Target.class);

    private GunOverrides() {
    }

    public static Path saveFile() {
        return FMLPaths.CONFIGDIR.get().resolve("taczui").resolve("guns.json");
    }

    public static Path exportDir() {
        return FMLPaths.GAMEDIR.get().resolve("taczui_exports");
    }

    // ---- 読み込み ----

    /** ワールドの読み込み時と /reload 時に、作業台のレシピをバニラが読む直前に呼ばれる */
    public static void onRecipesLoading(Map<ResourceLocation, JsonElement> objects, Predicate<JsonObject> enabled) {
        Map<ResourceLocation, JsonElement> recipes = new HashMap<>();
        objects.forEach((id, json) -> {
            if (RecipeSchema.isSmithTable(json) && enabled.test(json.getAsJsonObject())) {
                recipes.put(id, json);
            }
        });
        onDataLoading(Target.RECIPE, null, recipes);
        recipes.forEach((id, json) -> {
            if (RecipeSchema.isDisabled(json.getAsJsonObject())) objects.remove(id);
        });
    }

    /**
     * ワールドの読み込み時と /reload 時に、TaCZ がデータを読む直前に、種類ごとに呼ばれる
     *
     * @param holder レシピのときは null
     */
    public static void onDataLoading(Target target, @Nullable GunDataHolder holder, Map<ResourceLocation, JsonElement> objects) {
        if (holder != null) {
            HOLDERS.put(target, holder);
        }
        try {
            loadFile();
        } catch (IOException | JsonParseException e) {
            TaczUi.LOGGER.error("Failed to read {}; keeping the previous changes", saveFile(), e);
        }
        BASE.keySet().removeIf(key -> key.target() == target);
        REJECTED.removeIf(key -> key.target() == target);
        objects.forEach((location, element) -> {
            if (!element.isJsonObject()) return;
            JsonObject data = element.getAsJsonObject();
            DataKey id = new DataKey(target, location);
            JsonObject base = data.deepCopy();
            target.normalize(base);
            BASE.put(id, base);
            JsonObject patch = SAVED.get(id);
            if (patch == null) return;
            JsonObject patched = target.apply(base, patch);
            String invalid = target.findInvalid(base, patched);
            if (invalid == null) {
                try {
                    parse(id, holder, patched);
                } catch (RuntimeException e) {
                    invalid = e.toString();
                }
            }
            if (invalid != null) {
                REJECTED.add(id);
                TaczUi.LOGGER.error("Ignored the changes of {} in {}: invalid value at {}", id, saveFile(), invalid);
                return;
            }
            // Map が書き換えられない場合もあるので、オブジェクトの中身のほうを入れ替える
            List.copyOf(data.keySet()).forEach(data::remove);
            patched.entrySet().forEach(e -> data.add(e.getKey(), e.getValue()));
        });
    }

    /** TaCZ が読み込むときと同じ方法で読む。使えない内容なら例外が出る */
    private static Object parse(DataKey key, @Nullable GunDataHolder holder, JsonObject data) {
        return key.target() == Target.RECIPE ? RecipeSchema.parse(key.id(), data) : Objects.requireNonNull(holder).taczui$parse(data);
    }

    /** 保存ファイル 1 つの中身 */
    private record Contents(Map<DataKey, JsonObject> data, Map<ResourceLocation, Compatibility.Change> compatibility) {
        private int size() {
            return data.size() + compatibility.values().stream().mapToInt(c -> c.add().size() + c.remove().size()).sum();
        }
    }

    private static void loadFile() throws IOException {
        Path file = saveFile();
        Contents loaded = new Contents(Map.of(), Map.of());
        if (Files.exists(file)) {
            fileBroken = true;
            loaded = read(file);
        }
        fileBroken = false;
        Compatibility.replace(loaded.compatibility);
        SAVED.clear();
        SAVED.putAll(loaded.data);
    }

    private static Contents read(Path file) throws IOException {
        Map<DataKey, JsonObject> data = new HashMap<>();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = GsonHelper.fromJson(GSON, reader, JsonObject.class);
            for (Target target : Target.values()) {
                for (Map.Entry<String, JsonElement> e : GsonHelper.getAsJsonObject(root, target.folder, new JsonObject()).entrySet()) {
                    ResourceLocation id = ResourceLocation.tryParse(e.getKey());
                    if (id == null) throw new JsonParseException("Invalid data id: " + e.getKey());
                    data.put(new DataKey(target, id), GsonHelper.convertToJsonObject(e.getValue(), e.getKey()));
                }
            }
            return new Contents(data, Compatibility.fromJson(GsonHelper.getAsJsonObject(root, ALLOW_ATTACHMENTS, new JsonObject())));
        }
    }

    // ---- 参照 ----

    /** 変更してあるデータ（今読み込まれているものだけ） */
    public static Collection<DataKey> changedIds() {
        return SAVED.keySet().stream().filter(BASE::containsKey).toList();
    }

    /** 編集できるデータ */
    public static Collection<DataKey> ids(Target target) {
        return BASE.keySet().stream().filter(key -> key.target() == target).sorted().toList();
    }

    public static boolean has(DataKey dataId) {
        return BASE.containsKey(dataId);
    }

    public static boolean isChanged(DataKey dataId) {
        return SAVED.containsKey(dataId);
    }

    /** 変更前のデータ */
    public static JsonObject base(DataKey dataId) {
        return BASE.get(dataId).deepCopy();
    }

    /** 変更した所だけ。変更がなければ空 */
    public static JsonObject patch(DataKey dataId) {
        JsonObject patch = SAVED.get(dataId);
        return patch == null ? new JsonObject() : patch.deepCopy();
    }

    /** 変更後のデータ */
    public static JsonObject current(DataKey dataId) {
        return dataId.target().apply(BASE.get(dataId), patch(dataId));
    }

    // ---- 変更 ----

    /**
     * 性能を変えてすぐに反映し、保存する。patch は元のデータからの差分で、空なら元に戻す。
     * 例外が出たときは何も変わっていない。
     */
    public static void set(MinecraftServer server, DataKey dataId, JsonObject patch) throws IOException, GunDataException {
        JsonObject before = patch(dataId);
        JsonObject minimal = GunJson.diff(BASE.get(dataId), GunJson.merge(BASE.get(dataId), patch));
        load(dataId, minimal);
        try {
            writeFile();
        } catch (IOException e) {
            load(dataId, before);
            throw e;
        }
        publish(server, List.of(dataId));
    }

    /** @return 元に戻したデータの数 */
    public static int resetAll(MinecraftServer server) throws IOException, GunDataException {
        Collection<DataKey> ids = changedIds();
        for (DataKey id : ids) {
            load(id, new JsonObject());
        }
        // 書けなかったときは、今の性能は元に戻り、次の読み込みでファイルの内容に戻る
        publish(server, ids);
        int pairs = Compatibility.changes().values().stream().mapToInt(c -> c.add().size() + c.remove().size()).sum();
        Compatibility.replace(Map.of());
        publishCompatibility(server);
        writeFile();
        return ids.size() + pairs;
    }

    /**
     * 1 つの銃またはアタッチメントについて、付けられる相手をまとめて変える。すぐに反映して保存する。
     *
     * @param changes 相手のアイテムの ID → 付けられるようにするか
     */
    public static void setAllowed(MinecraftServer server, Target target, ResourceLocation itemId, Map<ResourceLocation, Boolean> changes)
            throws IOException, GunDataException {
        Map<ResourceLocation, Compatibility.Change> updated = Compatibility.changes();
        for (Map.Entry<ResourceLocation, Boolean> e : changes.entrySet()) {
            ResourceLocation gunId = target == Target.GUN ? itemId : e.getKey();
            ResourceLocation attachmentId = target == Target.GUN ? e.getKey() : itemId;
            if (TimelessAPI.getCommonGunIndex(gunId).isEmpty()) {
                throw new GunDataException(Component.translatable("taczui.message.unknown_gun", gunId.toString()));
            }
            if (TimelessAPI.getCommonAttachmentIndex(attachmentId).isEmpty()) {
                throw new GunDataException(Component.translatable("taczui.message.unknown_gun", attachmentId.toString()));
            }
            updated = Compatibility.with(updated, gunId, attachmentId, e.getValue());
        }
        replaceCompatibility(server, updated);
    }

    private static void replaceCompatibility(MinecraftServer server, Map<ResourceLocation, Compatibility.Change> updated) throws IOException {
        Map<ResourceLocation, Compatibility.Change> before = Compatibility.changes();
        Compatibility.replace(updated);
        try {
            writeFile();
        } catch (IOException e) {
            Compatibility.replace(before);
            throw e;
        }
        publishCompatibility(server);
    }

    private static void publishCompatibility(MinecraftServer server) {
        // 枠が開いたり閉じたりすると、付いている部品の効き目も変わる
        refreshHolders(server);
        TaczUiNetwork.syncCompatibility(server);
    }

    /**
     * 手で書き換えた保存ファイルを読み直して反映する。1 つでも使えない値があれば、それだけ元の性能にして、最後に例外を出す。
     *
     * @return 変更してあるデータの数
     */
    public static int reloadFile(MinecraftServer server) throws IOException, GunDataException {
        TreeSet<DataKey> ids = new TreeSet<>(changedIds());
        loadFile();
        ids.addAll(changedIds());
        GunDataException failure = null;
        for (DataKey id : ids) {
            JsonObject patch = patch(id);
            try {
                load(id, patch);
            } catch (GunDataException e) {
                load(id, new JsonObject());
                // 手で直せるように、書かれていた内容は残す
                SAVED.put(id, patch);
                REJECTED.add(id);
                failure = new GunDataException(Component.literal(id + ": ").append(e.component()));
                TaczUi.LOGGER.error("Ignored the changes of {} in {}: {}", id, saveFile(), e.getMessage());
            }
        }
        publish(server, ids);
        publishCompatibility(server);
        if (failure != null) throw failure;
        return changedIds().size();
    }

    /** 差分を検査し、サーバーの TaCZ が使っているデータに反映して SAVED に入れる。例外が出たら何も変わらない */
    private static void load(DataKey dataId, JsonObject patch) throws GunDataException {
        if (dataId.target() == Target.RECIPE) {
            loadRecipe(dataId, patch);
            return;
        }
        CommonAssetsManager assets = CommonAssetsManager.getInstance();
        JsonObject base = BASE.get(dataId);
        Target target = dataId.target();
        GunDataHolder holder = HOLDERS.get(target);
        Object live = assets == null ? null : target.live(assets, dataId.id());
        if (holder == null || base == null || live == null) {
            throw new GunDataException(Component.translatable("taczui.message.unknown_gun", dataId.toString()));
        }
        JsonObject data = target.apply(base, patch);
        String invalid = target.findInvalid(base, data);
        if (invalid != null) throw GunDataException.invalidField(invalid);
        if (target == Target.GUN) {
            checkReference(base, data, "ammo", id -> TimelessAPI.getCommonAmmoIndex(id).isPresent());
            checkReference(base, data, "script", id -> assets.getScript(id) != null);
        } else {
            checkFunctions(base, data);
        }

        Object backup = target.newData();
        target.copyData(live, backup);
        List<Map.Entry<ResourceLocation, CommonGunIndex>> indexes = target != Target.GUN ? List.of() : assets.getAllGuns().stream()
                .filter(e -> dataId.id().equals(e.getValue().getPojo().getData())).toList();
        List<CommonGunIndex> rebuilt = new ArrayList<>();
        try {
            target.copyData(holder.taczui$parse(data), live);
            for (Map.Entry<ResourceLocation, CommonGunIndex> e : indexes) {
                // TaCZ 自身の検査と、スクリプト用の値の準備はこの中で行われる
                rebuilt.add(CommonGunIndex.getInstance(e.getValue().getPojo()));
            }
        } catch (RuntimeException e) {
            target.copyData(backup, live);
            throw new GunDataException(Component.translatable("taczui.message.rejected", String.valueOf(e.getMessage())));
        }
        for (int i = 0; i < rebuilt.size(); i++) {
            indexes.get(i).setValue(rebuilt.get(i));
        }
        accept(dataId, patch);
    }

    private static void accept(DataKey dataId, JsonObject patch) {
        REJECTED.remove(dataId);
        if (patch.size() == 0) {
            SAVED.remove(dataId);
        } else {
            SAVED.put(dataId, patch);
        }
    }

    /** レシピは読めるかどうかだけを調べる。ゲームへの反映は {@link #publish} でまとめて行う */
    private static void loadRecipe(DataKey dataId, JsonObject patch) throws GunDataException {
        JsonObject base = BASE.get(dataId);
        if (base == null) {
            throw new GunDataException(Component.translatable("taczui.message.unknown_gun", dataId.toString()));
        }
        JsonObject data = dataId.target().apply(base, patch);
        String invalid = dataId.target().findInvalid(base, data);
        if (invalid != null) throw GunDataException.invalidField(invalid);
        try {
            RecipeSchema.parse(dataId.id(), data);
        } catch (RuntimeException e) {
            throw new GunDataException(Component.translatable("taczui.message.rejected", String.valueOf(e.getMessage())));
        }
        accept(dataId, patch);
    }

    private interface Exists {
        boolean test(ResourceLocation id);
    }

    private static void checkReference(JsonObject base, JsonObject data, String path, Exists exists) throws GunDataException {
        JsonElement value = GunJson.get(data, path);
        if (value != null && !GunJson.same(value, GunJson.get(base, path)) && !exists.test(new ResourceLocation(value.getAsString()))) {
            throw new GunDataException(Component.translatable("taczui.message.not_found", path, value.getAsString()));
        }
    }

    /** 補正の式が Lua として読めるか。TaCZ は読めない式を黙って無視するので、ここで知らせる。1.1.7 には調べる手段が無い */
    private static void checkFunctions(JsonObject base, JsonObject data) throws GunDataException {
        Method compile;
        try {
            compile = Class.forName("com.tacz.guns.resource.manager.AttachmentScriptManager").getMethod("compile", String.class);
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            return;
        }
        for (String modifier : AttachmentSchema.MODIFIERS) {
            String path = modifier + ".function";
            JsonElement function = GunJson.get(data, path);
            if (function == null || function.getAsString().isEmpty() || GunJson.same(function, GunJson.get(base, path))) continue;
            try {
                if (compile.invoke(null, function.getAsString()) == null) throw GunDataException.invalidField(path);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static String currentText() {
        JsonObject root = new JsonObject();
        for (Target target : Target.values()) {
            root.add(target.folder, new JsonObject());
        }
        SAVED.forEach((key, o) -> root.getAsJsonObject(key.target().folder).add(key.id().toString(), o));
        root.add(ALLOW_ATTACHMENTS, Compatibility.toJson());
        return GSON.toJson(root);
    }

    private static void writeFile() throws IOException {
        Path file = saveFile();
        if (fileBroken) {
            Files.copy(file, file.resolveSibling("guns.broken.json"), StandardCopyOption.REPLACE_EXISTING);
        }
        write(file, currentText());
        fileBroken = false;
    }

    /** 書き込み中に落ちても元のファイルが壊れないように、別名で書いてから置き換える */
    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, text, StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    // ---- プリセット：保存ファイル一式に名前を付けて取っておく ----

    /** 別のプリセットを読み込む直前の内容を、自動で取っておく所 */
    public static final String AUTO_BACKUP = "_before_load";
    private static final Pattern PRESET_NAME = Pattern.compile("[^\\\\/:*?\"<>|\\p{Cntrl}]{1,40}");
    private static final Pattern RESERVED_NAME = Pattern.compile("(?i)(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?");

    /** @param size 変えてあるものの数。読めないファイルなら -1 */
    public record Preset(String name, int size) {
    }

    public static Path presetDir() {
        return saveFile().resolveSibling("presets");
    }

    private static Path presetFile(String name) throws GunDataException {
        if (!PRESET_NAME.matcher(name).matches() || !name.equals(name.trim()) || name.startsWith(".") || name.endsWith(".")
                || RESERVED_NAME.matcher(name).matches()) {
            throw new GunDataException(Component.translatable("taczui.preset.bad_name"));
        }
        return presetDir().resolve(name + ".json");
    }

    public static List<Preset> presets() throws IOException {
        if (!Files.isDirectory(presetDir())) return List.of();
        List<Preset> presets = new ArrayList<>();
        try (Stream<Path> files = Files.list(presetDir())) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".json")).sorted().toList()) {
                String name = file.getFileName().toString();
                int size;
                try {
                    size = read(file).size();
                } catch (IOException | JsonParseException e) {
                    size = -1;
                }
                presets.add(new Preset(name.substring(0, name.length() - ".json".length()), size));
            }
        }
        return presets;
    }

    /** 今の設定を保存する。同じ名前があれば上書きする */
    public static void savePreset(String name) throws IOException, GunDataException {
        write(presetFile(name), currentText());
    }

    public static void deletePreset(String name) throws IOException, GunDataException {
        if (!Files.deleteIfExists(presetFile(name))) {
            throw new GunDataException(Component.translatable("taczui.preset.missing", name));
        }
    }

    /**
     * 今の設定をプリセットの内容に入れ替える。今の設定は {@link #AUTO_BACKUP} に残す。
     *
     * @return 変えてあるものの数
     */
    public static int loadPreset(MinecraftServer server, String name) throws IOException, GunDataException {
        Path file = presetFile(name);
        if (!Files.exists(file)) {
            throw new GunDataException(Component.translatable("taczui.preset.missing", name));
        }
        // 壊れたファイルなら、ここで例外が出て何も変わらない
        int size = read(file).size();
        String text = Files.readString(file, StandardCharsets.UTF_8);
        write(presetFile(AUTO_BACKUP), currentText());
        write(saveFile(), text);
        reloadFile(server);
        return size;
    }

    /** 反映済みの変更を、持っている銃と全プレイヤーに行き渡らせる */
    private static void publish(MinecraftServer server, Collection<DataKey> ids) {
        CommonAssetsManager assets = CommonAssetsManager.getInstance();
        if (assets == null || ids.isEmpty()) return;
        List<DataKey> recipes = ids.stream().filter(id -> id.target() == Target.RECIPE).toList();
        if (!recipes.isEmpty()) {
            publishRecipes(server, recipes);
        }
        Map<DataKey, String> changed = new TreeMap<>();
        ids.stream().filter(id -> id.target() != Target.RECIPE).forEach(id -> changed.put(id, liveJson(id).toString()));
        if (changed.isEmpty()) return;
        // 後から入ってくるプレイヤーには、TaCZ 自身の同期で新しい値が届く
        HOLDERS.forEach((target, holder) -> {
            Map<ResourceLocation, String> cache = new HashMap<>(holder.taczui$getNetworkCache());
            changed.forEach((key, json) -> {
                if (key.target() == target) cache.put(key.id(), json);
            });
            holder.taczui$setNetworkCache(cache);
        });
        rebuildSyncMessages(assets);
        refreshHolders(server);
        changed.forEach((key, json) -> TaczUiNetwork.syncData(server, key, json));
    }

    /** 変わったレシピだけを入れ替えて、全員に送り直す */
    private static void publishRecipes(MinecraftServer server, List<DataKey> ids) {
        Map<ResourceLocation, Recipe<?>> recipes = new LinkedHashMap<>();
        server.getRecipeManager().getRecipes().forEach(recipe -> recipes.put(recipe.getId(), recipe));
        for (DataKey key : ids) {
            JsonObject data = liveJson(key);
            if (RecipeSchema.isDisabled(data)) {
                recipes.remove(key.id());
            } else {
                GunSmithTableRecipe recipe = RecipeSchema.parse(key.id(), data);
                recipe.init();
                recipes.put(key.id(), recipe);
            }
        }
        server.getRecipeManager().replaceRecipes(recipes.values());
        server.getPlayerList().broadcastAll(new ClientboundUpdateRecipesPacket(server.getRecipeManager().getRecipes()));
        ids.forEach(key -> TaczUiNetwork.syncData(server, key, ""));
    }

    private static void refreshHolders(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            List<LivingEntity> holders = new ArrayList<>();
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof LivingEntity living && IGun.mainHandHoldGun(living)) {
                    holders.add(living);
                }
            }
            holders.forEach(GunOverrides::fixFireMode);
            holders.forEach(GunOverrides::refreshHeldGun);
        }
    }

    /** 実際に使われている値 */
    private static JsonObject liveJson(DataKey dataId) {
        return REJECTED.contains(dataId) ? base(dataId) : current(dataId);
    }

    /** 持っている銃の射撃モードが使えなくなっていたら、使えるモードに変える */
    private static void fixFireMode(LivingEntity entity) {
        ItemStack stack = entity.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return;
        TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).ifPresent(index -> {
            List<FireMode> modes = index.getGunData().getFireModeSet();
            if (!modes.contains(gun.getFireMode(stack))) {
                gun.setFireMode(stack, modes.get(0));
            }
        });
    }

    /** 両サイド共用：構えている銃の計算済みの値を作り直す（これをしないと持ち替えるまで古い性能のまま） */
    public static void refreshHeldGun(LivingEntity entity) {
        if (IGun.mainHandHoldGun(entity) && IGunOperator.fromLivingEntity(entity).getCacheProperty() != null) {
            AttachmentPropertyManager.postChangeEvent(entity, entity.getMainHandItem());
        }
    }

    /** TaCZ 1.2.0 は参加時に送るパケットを読み込み時に作り置きするので作り直す。1.1.7 は毎回作るので不要 */
    private static void rebuildSyncMessages(CommonAssetsManager assets) {
        Field field;
        try {
            field = CommonAssetsManager.class.getDeclaredField("networkSyncMessages");
        } catch (NoSuchFieldException e) {
            return;
        }
        try {
            field.setAccessible(true);
            field.set(assets, UnmoddedClients.createMessages(assets.getNetworkCache()));
        } catch (ReflectiveOperationException e) {
            TaczUi.LOGGER.error("Failed to rebuild the TaCZ sync packets; players joining later see the old data until /reload", e);
        }
    }

    // ---- 書き出し ----

    /**
     * 変更したものだけを入れたデータパック（zip）を作る。このMODが無い環境でも使える。
     *
     * @return 作ったファイル。変更が無ければ null
     */
    @Nullable
    public static Path exportDatapack() throws IOException {
        Map<DataKey, JsonObject> files = new TreeMap<>();
        JsonArray hidden = new JsonArray();
        for (DataKey id : changedIds()) {
            JsonObject data = liveJson(id);
            if (id.target() == Target.RECIPE && RecipeSchema.isDisabled(data)) {
                // レシピを消すには、元のファイルを隠すしかない
                hidden.add(filterBlock(id.id(), id.target().packPath(id.id())));
            } else {
                files.put(id, data);
            }
        }
        Map<ResourceLocation, JsonArray> allowLists = new TreeMap<>();
        Compatibility.changes().forEach((gunId, change) -> exportCompatibility(gunId, change, files, allowLists, hidden));
        if (files.isEmpty() && allowLists.isEmpty() && hidden.isEmpty()) return null;
        Files.createDirectories(exportDir());
        String name = "guns_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        Path file = exportDir().resolve(name + ".zip");
        for (int i = 2; Files.exists(file); i++) {
            file = exportDir().resolve(name + "_" + i + ".zip");
        }
        JsonObject pack = new JsonObject();
        pack.addProperty("pack_format", 15);
        pack.addProperty("description", "TaCZ gun, attachment and recipe data (made with TaCZ UI)");
        JsonObject meta = new JsonObject();
        meta.add("pack", pack);
        if (!hidden.isEmpty()) {
            JsonObject filter = new JsonObject();
            filter.add("block", hidden);
            meta.add("filter", filter);
        }
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            writeEntry(zip, "pack.mcmeta", meta);
            for (Map.Entry<DataKey, JsonObject> e : files.entrySet()) {
                DataKey id = e.getKey();
                writeEntry(zip, "data/" + id.id().getNamespace() + "/" + id.target().packPath(id.id()), e.getValue());
            }
            for (Map.Entry<ResourceLocation, JsonArray> e : allowLists.entrySet()) {
                writeEntry(zip, "data/" + e.getKey().getNamespace() + "/" + allowListPath(e.getKey()), e.getValue());
            }
        }
        return file;
    }

    /** pack.mcmeta の filter の 1 件。これより下のパックにある、この場所のファイルを無いことにする */
    private static JsonObject filterBlock(ResourceLocation id, String path) {
        JsonObject block = new JsonObject();
        block.addProperty("namespace", Pattern.quote(id.getNamespace()));
        block.addProperty("path", Pattern.quote(path));
        return block;
    }

    private static String allowListPath(ResourceLocation gunId) {
        return "tacz_tags/attachments/allow_attachments/" + gunId.getPath() + ".json";
    }

    /**
     * 1 つの銃の許可リストを書き出す。TaCZ は同じ名前のリストを全部のパックから集めて足し合わせるので、
     * 増やすだけなら足す分だけを書く。減らすときなどは、pack.mcmeta の filter で元のリストを隠して、残す分を全部書く。
     */
    private static void exportCompatibility(ResourceLocation gunId, Compatibility.Change change, Map<DataKey, JsonObject> files,
                                            Map<ResourceLocation, JsonArray> allowLists, JsonArray hidden) {
        Optional<CommonGunIndex> index = TimelessAPI.getCommonGunIndex(gunId);
        if (index.isEmpty()) return;
        if (!Compatibility.needsFullList(gunId, change)) {
            allowLists.put(gunId, Compatibility.toJson(change.add()));
        } else {
            allowLists.put(gunId, Compatibility.fullList(gunId));
            hidden.add(filterBlock(gunId, allowListPath(gunId)));
        }
        // 元は無い種類の枠を開けたときは、銃のデータにも種類を足す
        DataKey key = DataKey.gun(index.get().getPojo().getData());
        for (ResourceLocation id : change.add()) {
            AttachmentType type = Compatibility.typeOf(id);
            if (type == null || Compatibility.hasSlot(gunId, type) || !has(key)) continue;
            JsonObject data = files.computeIfAbsent(key, GunOverrides::liveJson);
            JsonArray types = GsonHelper.getAsJsonArray(data, "allow_attachment_types", new JsonArray()).deepCopy();
            JsonPrimitive name = new JsonPrimitive(type.name().toLowerCase(Locale.ROOT));
            if (!types.contains(name)) types.add(name);
            data.add("allow_attachment_types", types);
        }
    }

    private static void writeEntry(ZipOutputStream zip, String path, JsonElement json) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(GSON.toJson(json).getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
