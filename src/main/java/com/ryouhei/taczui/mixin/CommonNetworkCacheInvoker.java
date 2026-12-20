package com.ryouhei.taczui.mixin;

import com.tacz.guns.resource.network.CommonNetworkCache;
import com.tacz.guns.resource.network.DataType;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

@Mixin(value = CommonNetworkCache.class, remap = false)
public interface CommonNetworkCacheInvoker {
    @Invoker("fromNetwork")
    void taczui$fromNetwork(DataType type, Map<ResourceLocation, String> data);
}
