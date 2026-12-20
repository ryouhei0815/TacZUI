package com.ryouhei.taczui.mixin;

import com.ryouhei.taczui.Compatibility;
import com.tacz.guns.util.AllowAttachmentTagMatcher;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 「この銃にこの部品を付けられるか」の判定に、画面で変えた内容を割り込ませる */
@Mixin(value = AllowAttachmentTagMatcher.class, remap = false)
public abstract class AllowAttachmentTagMatcherMixin {
    @Inject(method = "match", at = @At("HEAD"), cancellable = true)
    private static void taczui$match(ResourceLocation gunId, ResourceLocation attachmentId, CallbackInfoReturnable<Boolean> cir) {
        Boolean override = Compatibility.verdict(gunId, attachmentId);
        if (override != null) {
            cir.setReturnValue(override);
        }
    }
}
