package com.ryouhei.taczui.network;

import com.ryouhei.taczui.DataKey;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * 編集画面の一覧の 1 行。複数の銃やアタッチメントが同じデータ（dataId）を使うことがある。
 *
 * @param itemId 銃とアタッチメントではアイテムの ID、レシピではレシピの ID
 * @param type   種類（rifle、scope など。レシピでは出来上がるものの種類）
 * @param result レシピで出来上がるもの。ほかでは空
 */
public record GunEntry(ResourceLocation itemId, DataKey dataId, String nameKey, String type, ItemStack result, boolean changed) {
    public GunEntry withChanged(boolean value) {
        return new GunEntry(itemId, dataId, nameKey, type, result, value);
    }

    void write(FriendlyByteBuf buf) {
        buf.writeResourceLocation(itemId);
        dataId.write(buf);
        buf.writeUtf(nameKey);
        buf.writeUtf(type);
        buf.writeItem(result);
        buf.writeBoolean(changed);
    }

    static GunEntry read(FriendlyByteBuf buf) {
        return new GunEntry(buf.readResourceLocation(), DataKey.read(buf), buf.readUtf(), buf.readUtf(), buf.readItem(), buf.readBoolean());
    }
}
