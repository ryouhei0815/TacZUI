package com.ryouhei.taczui.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** 専用テクスチャのボタン。役割を色で見分けられるようにする */
class UiButton extends Button {
    enum Style {
        /** 普通の操作：鋼 */
        STEEL,
        /** その画面の主役（保存など）：真鍮 */
        BRASS,
        /** 外す・削除：赤サビ */
        RUST,
        /** 並んだ中から 1 つを選ぶもの。選んでいる間は active = false */
        TAB,
        /** オン・オフのレバー */
        SWITCH
    }

    private static final int DARK_TEXT = 0x2B1D08;

    private final Style style;
    @Nullable
    private final Ui.Icon icon;
    private final boolean on;

    UiButton(Builder builder) {
        super(builder.x, builder.y, builder.width, builder.height, builder.message, builder.onPress, DEFAULT_NARRATION);
        this.style = builder.style;
        this.icon = builder.icon;
        this.on = builder.on;
        setTooltip(builder.tooltip);
    }

    static Builder of(Component message, OnPress onPress) {
        return new Builder(message, onPress);
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Ui.enableBlend();
        boolean lit = isHoveredOrFocused();
        Font font = Minecraft.getInstance().font;
        if (style == Style.SWITCH) {
            Ui.toggle(g, getX() + getWidth() - 24, getY() + (getHeight() - 12) / 2, on);
            int color = !active ? 0x7C8272 : lit ? 0xFFFFFF : on ? Ui.CHANGED : Ui.SUB_TEXT;
            int space = getWidth() - 28;
            Ui.text(g, font, getMessage(), getX() + Math.max(0, space - font.width(getMessage())), getY() + (getHeight() - 8) / 2, space, color);
            return;
        }
        if (style == Style.TAB) {
            g.blitNineSliced(Ui.ATLAS, getX(), getY(), getWidth(), getHeight(), 4, 16, 16, 144 + (!active ? 32 : lit ? 16 : 0), 48);
        } else {
            g.blitNineSliced(Ui.ATLAS, getX(), getY(), getWidth(), getHeight(), 4, 16, 16, style.ordinal() * 48 + (!active ? 32 : lit ? 16 : 0), 48);
        }
        renderString(g, font, textColor());
    }

    private int textColor() {
        if (style == Style.TAB) return active ? (isHoveredOrFocused() ? 0xFFFFFF : Ui.SUB_TEXT) : Ui.TEXT;
        if (!active) return 0x8B8F80;
        return style == Style.BRASS ? DARK_TEXT : Ui.TEXT;
    }

    @Override
    public void renderString(GuiGraphics g, Font font, int color) {
        boolean shadow = style != Style.BRASS || !active;
        int y = getY() + (getHeight() - 8) / 2;
        int textWidth = font.width(getMessage());
        int room = getWidth() - (style == Style.TAB ? 2 : 6);
        // 絵と文字の両方が入らないほど狭ければ、文字を優先する
        boolean withIcon = icon != null && (textWidth == 0 || textWidth + Ui.Icon.SIZE + 3 <= room);
        int total = Math.min(textWidth, room) + (withIcon ? Ui.Icon.SIZE + (textWidth > 0 ? 3 : 0) : 0);
        int x = getX() + (getWidth() - total) / 2;
        if (withIcon) {
            icon.draw(g, x, getY() + (getHeight() - Ui.Icon.SIZE) / 2, color);
            x += Ui.Icon.SIZE + 3;
        }
        Ui.text(g, font, getMessage(), x, y, room, color, shadow);
    }

    static final class Builder {
        private final Component message;
        private final OnPress onPress;
        private int x;
        private int y;
        private int width = 100;
        private int height = 18;
        private Style style = Style.STEEL;
        @Nullable
        private Ui.Icon icon;
        @Nullable
        private Tooltip tooltip;
        private boolean on;

        private Builder(Component message, OnPress onPress) {
            this.message = message;
            this.onPress = onPress;
        }

        Builder bounds(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            return size(width, height);
        }

        Builder size(int width, int height) {
            this.width = width;
            this.height = height;
            return this;
        }

        Builder style(Style style) {
            this.style = style;
            return this;
        }

        Builder toggle(boolean on) {
            this.on = on;
            return style(Style.SWITCH);
        }

        Builder icon(Ui.Icon icon) {
            this.icon = icon;
            return this;
        }

        Builder tooltip(Tooltip tooltip) {
            this.tooltip = tooltip;
            return this;
        }

        UiButton build() {
            return new UiButton(this);
        }
    }
}
