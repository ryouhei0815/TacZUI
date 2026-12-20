package com.ryouhei.taczui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.network.DataType;
import com.tacz.guns.resource.pojo.data.attachment.AttachmentData;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collection;

/** 編集できるデータの種類。銃・アタッチメント・作業台のレシピの違いはここにまとめる */
public enum Target {
    GUN("guns", DataType.GUN_DATA, GunData.class),
    ATTACHMENT("attachments", DataType.ATTACHMENT_DATA, AttachmentData.class),
    RECIPE("recipes", null, null);

    /** 保存ファイルでの見出し。パックのフォルダー名とも同じ */
    public final String folder;
    /** TaCZ が参加者に送るときの種類。レシピはバニラの仕組みで送られるので null */
    @Nullable
    public final DataType dataType;
    @Nullable
    private final Class<?> dataClass;

    Target(String folder, @Nullable DataType dataType, @Nullable Class<?> dataClass) {
        this.folder = folder;
        this.dataType = dataType;
        this.dataClass = dataClass;
    }

    @Nullable
    public static Target of(DataType type) {
        for (Target target : values()) {
            if (target.dataType == type) return target;
        }
        return null;
    }

    public Collection<GunSchema.Field> fields() {
        return switch (this) {
            case GUN -> GunSchema.fields();
            case ATTACHMENT -> AttachmentSchema.fields();
            case RECIPE -> RecipeSchema.fields();
        };
    }

    public GunSchema.Field field(String path) {
        return switch (this) {
            case GUN -> GunSchema.field(path);
            case ATTACHMENT -> AttachmentSchema.field(path);
            case RECIPE -> RecipeSchema.field(path);
        };
    }

    /** 今の TaCZ の版にある項目か */
    public boolean supported(String path) {
        return switch (this) {
            case GUN -> GunSchema.supported(path);
            case ATTACHMENT -> AttachmentSchema.supported(path);
            case RECIPE -> true;
        };
    }

    /** 項目が書かれていないときに TaCZ が使う値 */
    @Nullable
    public JsonElement defaultValue(String path) {
        return switch (this) {
            case GUN -> GunSchema.defaultValue(path);
            case ATTACHMENT -> AttachmentSchema.defaultValue(path);
            case RECIPE -> RecipeSchema.defaultValue(path);
        };
    }

    public JsonObject newSection(JsonObject root, String path) {
        return switch (this) {
            case GUN -> GunSchema.newSection(root, path);
            case ATTACHMENT -> AttachmentSchema.newSection(path);
            case RECIPE -> new JsonObject();
        };
    }

    /** 書き方が何通りかある項目を、編集しやすい 1 つの書き方にそろえる。意味は変わらない */
    void normalize(JsonObject data) {
        if (this == GUN) {
            GunJson.normalizeIgnite(data, "bullet.ignite");
        } else if (this == ATTACHMENT) {
            AttachmentSchema.normalize(data);
        }
    }

    @Nullable
    public String findInvalid(JsonObject base, JsonObject data) {
        return switch (this) {
            case GUN -> GunSchema.findInvalid(base, data);
            case ATTACHMENT -> AttachmentSchema.findInvalid(base, data);
            case RECIPE -> RecipeSchema.findInvalid(base, data);
        };
    }

    /** 変更後のデータ全体。patch は base からの差分 */
    JsonObject apply(JsonObject base, JsonObject patch) {
        JsonObject data = GunJson.merge(base, patch);
        if (this == ATTACHMENT) {
            AttachmentSchema.complete(base, data);
        }
        return data;
    }

    /** データパックの中での場所（data/名前空間/ の後ろ） */
    String packPath(ResourceLocation id) {
        return (this == RECIPE ? "" : "data/") + folder + "/" + id.getPath() + ".json";
    }

    /** サーバーの TaCZ が今使っているデータ。レシピには使わない */
    @Nullable
    Object live(CommonAssetsManager assets, ResourceLocation dataId) {
        return this == GUN ? assets.getGunData(dataId) : assets.getAttachmentData(dataId);
    }

    Object newData() {
        return this == GUN ? new GunData() : new AttachmentData();
    }

    /**
     * 中身だけを写す。TaCZ のあちこちが同じデータを持ち続けているので、オブジェクトは入れ替えない。
     */
    public void copyData(Object from, Object to) {
        try {
            for (Field field : dataClass.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                field.set(to, field.get(from));
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
