package com.ryouhei.taczui;

import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;

/** 銃やアタッチメントのデータを持つ TaCZ の CommonDataManager に、ミックスインで足した窓口 */
public interface GunDataHolder {
    /** 参加者に送る JSON */
    Map<ResourceLocation, String> taczui$getNetworkCache();

    void taczui$setNetworkCache(Map<ResourceLocation, String> cache);

    /** TaCZ が読み込むときと同じ方法で JSON をデータにする */
    Object taczui$parse(JsonElement json);
}
