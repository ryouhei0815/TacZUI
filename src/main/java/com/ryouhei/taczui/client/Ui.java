package com.ryouhei.taczui.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.ryouhei.taczui.TaczUi;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;

/**
 * 全画面で共通の見た目。「銃の整備台」がテーマで、緑の整備マットに物を並べ、見出しは木の帯、主役のボタンは真鍮にする。
 * テクスチャの中の置き場所は tools/make_textures.py と対になっている。
 */
final class Ui {
    static final ResourceLocation ATLAS = new ResourceLocation(TaczUi.MOD_ID, "textures/gui/bench.png");

    static final int TEXT = 0xEAE3CE;
    static final int SUB_TEXT = 0xB3B79F;
    /** 項目のまとまりの見出し */
    static final int HEADING = 0xC9E2BC;
    static final int CHANGED = 0xF2C261;
    static final int ERROR = 0xFF8468;

    static final int SLOT = 18;
    /** 上の見出しの帯の高さ */
    static final int HEADER = 26;
    static final int SCROLLBAR = 6;

    enum Icon {
        // 並び順はテクスチャと同じ
        BACK, UNDO, REDO, COPY, PASTE, LINK, CHECK, RESET, EXPORT, PRESET, LIST, CLOSE, PLUS, TRASH, SEARCH;

        static final int SIZE = 10;

        void draw(GuiGraphics g, int x, int y, int color) {
            g.setColor((color >> 16 & 255) / 255.0F, (color >> 8 & 255) / 255.0F, (color & 255) / 255.0F, 1.0F);
            g.blit(ATLAS, x, y, ordinal() % 16 * 12, 128 + ordinal() / 16 * 12, SIZE, SIZE);
            g.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    enum SlotState {NORMAL, ADDED, REMOVED}

    private Ui() {
    }

    // ---- 下地 ----

    /** 方眼の入った整備マット */
    static void mat(GuiGraphics g, int left, int top, int right, int bottom) {
        g.blitNineSliced(ATLAS, left, top, right - left, bottom - top, 8, 48, 48, 0, 0);
    }

    /** 説明などを置く、模様の無いくぼみ */
    static void tray(GuiGraphics g, int left, int top, int right, int bottom) {
        g.blitNineSliced(ATLAS, left, top, right - left, bottom - top, 4, 48, 48, 48, 0);
    }

    /** 画面の上いっぱいの木の帯 */
    static void header(GuiGraphics g, int width) {
        g.blitNineSliced(ATLAS, 0, 0, width, HEADER, 8, 4, 64, 26, 96, 0);
    }

    /** 一覧の 1 行の下地。1 行おきに濃さを変え、マウスを乗せた行は明るくする */
    static void row(GuiGraphics g, int left, int top, int right, int bottom, int index, boolean hovered) {
        if (hovered) {
            g.fill(left, top, right, bottom, 0x38EAE3CE);
        } else if (index % 2 == 0) {
            g.fill(left, top, right, bottom, 0x38000000);
        }
    }

    // ---- 部品 ----

    static void card(GuiGraphics g, int left, int top, int right, int bottom, boolean hovered, boolean marked) {
        g.blitNineSliced(ATLAS, left, top, right - left, bottom - top, 3, 16, 16, 48 + (hovered ? 16 : marked ? 32 : 0), 64);
    }

    static void slot(GuiGraphics g, int x, int y) {
        slot(g, x, y, SlotState.NORMAL);
    }

    static void slot(GuiGraphics g, int x, int y, SlotState state) {
        g.blit(ATLAS, x, y, state.ordinal() * SLOT, 80, SLOT, SLOT);
    }

    /** スロットのアイテムの手前に色を重ねる */
    static void overlay(GuiGraphics g, int x, int y, int color) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        g.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, color);
        g.pose().popPose();
    }

    static final int HOVER = 0x70FFFFFF;
    /** 使えないアイテムを沈める色 */
    static final int DIM = 0xB05F6B58;
    /** 外したアイテムに重ねる色 */
    static final int REMOVED = 0x988A3222;

    static void listTab(GuiGraphics g, int x, int y, boolean selected) {
        g.blit(ATLAS, x, y, selected ? 90 : 64, 80, 26, 32);
    }

    static void toggle(GuiGraphics g, int x, int y, boolean on) {
        g.blit(ATLAS, x, y, on ? 128 : 152, 64, 24, 12);
    }

    static void field(GuiGraphics g, int left, int top, int right, int bottom, boolean focused, boolean error) {
        g.blitNineSliced(ATLAS, left, top, right - left, bottom - top, 3, 16, 16, error ? 32 : focused ? 16 : 0, 64);
    }

    /**
     * @param position 0～1。中身のどこを見ているか
     * @param thumb    つまみの長さ
     */
    static void scrollbar(GuiGraphics g, int x, int top, int bottom, double position, int thumb) {
        g.blitNineSliced(ATLAS, x, top, SCROLLBAR, bottom - top, 1, 6, 16, 96, 64);
        g.blitNineSliced(ATLAS, x, top + (int) (position * (bottom - top - thumb)), SCROLLBAR, thumb, 2, 6, 16, 104, 64);
    }

    // ---- 文字 ----

    /** 長すぎる文字は ... で切る */
    static void text(GuiGraphics g, Font font, Component text, int x, int y, int maxWidth, int color) {
        text(g, font, text, x, y, maxWidth, color, true);
    }

    static void text(GuiGraphics g, Font font, Component text, int x, int y, int maxWidth, int color, boolean shadow) {
        if (font.width(text) <= maxWidth) {
            g.drawString(font, text, x, y, color, shadow);
        } else {
            FormattedText cut = FormattedText.composite(font.substrByWidth(text, Math.max(0, maxWidth - font.width("..."))), FormattedText.of("..."));
            g.drawString(font, Language.getInstance().getVisualOrder(cut), x, y, color, shadow);
        }
    }

    static void centered(GuiGraphics g, Font font, Component text, int x, int y, int maxWidth, int color) {
        text(g, font, text, x - Math.min(font.width(text), maxWidth) / 2, y, maxWidth, color);
    }

    static void enableBlend() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }
}
