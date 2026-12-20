package com.ryouhei.taczui.mixin;

import com.google.gson.JsonElement;
import com.tacz.guns.resource.manager.JsonDataManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = JsonDataManager.class, remap = false)
public interface JsonDataManagerInvoker {
    @Invoker("parseJson")
    Object taczui$parseJson(JsonElement element);
}
