package com.ryouhei.taczui;

import net.minecraft.network.chat.Component;

/** 変更を受け付けられない理由。{@link #component()} をそのまま画面に出す */
public final class GunDataException extends Exception {
    private final transient Component component;

    public GunDataException(Component component) {
        super(component.getString());
        this.component = component;
    }

    static GunDataException invalidField(String path) {
        return new GunDataException(Component.translatable("taczui.message.invalid_field", path));
    }

    public Component component() {
        return component;
    }
}
