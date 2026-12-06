package com.gtnewhorizons.emojiful.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.drawable.Rectangle;
import com.cleanroommc.modularui.drawable.UITexture;
import com.cleanroommc.modularui.screen.CustomModularScreen;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.GuiContext;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetTheme;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.widget.ScrollWidget;
import com.cleanroommc.modularui.widget.scroll.VerticalScrollData;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.layout.Grid;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.gtnewhorizons.emojiful.ClientEmojiHandler;
import com.gtnewhorizons.emojiful.ClientHandler;
import com.gtnewhorizons.emojiful.Constants;
import com.gtnewhorizons.emojiful.api.Emoji;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class EmojiMenuScreen extends CustomModularScreen {

    private static final int PANEL_MARGIN = 20;
    private static final int TOOLBAR_H = 16;
    private static final int SIDEBAR_W = 110;
    private static final int ROW_H = 12;
    private static final int CELL = 18;
    private static final int CELL_GAP = 2;

    private static final int ROW_ALL = 0;
    private static final int ROW_FAVORITES = 1;
    /**
     * Only this many cells are shown at once, so a search over the whole list stays smooth. Every emoji is still
     * reachable by typing or by picking its category.
     */
    private static final int MAX_CELLS = 1200;

    private static final int PANEL_FILL = 0xE0101010;
    private static final int PANEL_BORDER = 0xFF5A5A5A;
    private static final int NAV_TITLE_FILL = 0xD0202020;
    private static final int NAV_ROW_SELECTED = 0x20FFFFFF;
    private static final int NAV_ROW_HOVER = 0x40FFFFFF;
    private static final int CELL_FILL = 0x20FFFFFF;
    private static final int CELL_FAVORITE = 0x305EA8FF;
    private static final int CELL_HOVER = 0x40FFFFFF;
    private static final int TEXT = 0xFFE8E8E8;
    private static final int TEXT_MUTED = 0xFFAAAAAA;
    private static final int ACCENT = 0xFF5EA8FF;

    private List<EmojiButton> buttons;
    private List<CategoryRow> rows;
    /**
     * The cells flow into as many rows as fit and a hidden cell takes no space, so a search packs its results into the
     * top of the grid the way a nei search does.
     */
    private Flow cells;
    private ScrollWidget<?> grid;
    private TextFieldWidget search;
    private String query;
    private String lastText;
    private int selectedCategory;
    private volatile int shownCount;
    private volatile int matchedCount;
    private int builtWidth;
    private int builtHeight;

    private static String rememberedQuery = "";
    private static int rememberedCategory;

    public EmojiMenuScreen() {
        super(Constants.MOD_ID);
        useTheme("vanilla_dark");
        EmojiScreens.enter();
    }

    @Override
    public ModularPanel buildUI(ModularGuiContext context) {
        this.buttons = new ArrayList<>();
        this.rows = new ArrayList<>();
        this.query = rememberedQuery == null ? "" : rememberedQuery;
        this.lastText = this.query;
        this.selectedCategory = rememberedCategory;

        Minecraft minecraft = Minecraft.getMinecraft();
        ScaledResolution resolution = new ScaledResolution(minecraft, minecraft.displayWidth, minecraft.displayHeight);
        this.builtWidth = resolution.getScaledWidth();
        this.builtHeight = resolution.getScaledHeight();
        int panelW = Math.max(260, Math.min(540, resolution.getScaledWidth() - PANEL_MARGIN * 2));
        int panelH = Math.max(170, Math.min(330, resolution.getScaledHeight() - PANEL_MARGIN * 2));

        int contentX = SIDEBAR_W + 5;
        int contentW = Math.max(64, panelW - contentX - 5);
        int searchTop = TOOLBAR_H + 3;
        int searchH = 16;
        int gridTop = searchTop + searchH + 3;
        int gridH = Math.max(20, panelH - gridTop - 4);
        int rowsTop = TOOLBAR_H * 2 + 2;

        ModularPanel panel = ModularPanel.defaultPanel("emojiful_menu").size(panelW, panelH)
                .background(new Rectangle().color(PANEL_FILL));
        panel.child(bar(panelW, 1).top(0));
        panel.child(bar(panelW, 1).bottom(0));
        panel.child(bar(1, panelH).left(0));
        panel.child(bar(1, panelH).right(0));
        panel.child(bar(panelW - 2, 1).left(1).top(TOOLBAR_H));
        panel.child(bar(1, panelH - rowsTop).left(SIDEBAR_W).top(rowsTop));
        panel.child(bar(SIDEBAR_W, 1).left(1).top(TOOLBAR_H + TOOLBAR_H));

        panel.child(new Tab(I18n.format("emojiful.menu.title"), true, null).left(6).top(2).size(46, 12));
        panel.child(
                new Tab(I18n.format("emojiful.menu.online"), false, () -> ClientHandler.openPackBrowser()).left(54)
                        .top(2).size(44, 12));
        panel.child(Flow.row().size(110, 10).right(19).top((TOOLBAR_H - 10) / 2).overlay(new CountLabel()));
        panel.child(ButtonWidget.panelCloseButton().size(12).right(3).top(2));

        Flow navTitle = Flow.row().size(SIDEBAR_W, TOOLBAR_H).left(1).top(TOOLBAR_H + 1)
                .background(new Rectangle().color(NAV_TITLE_FILL));
        navTitle.child(IKey.lang("emojiful.menu.categories").asWidget().left(4).top((TOOLBAR_H - 8) / 2).color(TEXT));
        panel.child(navTitle);

        Grid navList = new Grid().width(SIDEBAR_W - 1).height(panelH - rowsTop - 1)
                .scrollable(new VerticalScrollData(true)).gridOf(1, this.buildRows());
        panel.child(navList.left(1).top(rowsTop));

        this.search = new TextFieldWidget();
        this.search.value(new StringValue(this.query)).hintText(I18n.format("emojiful.menu.search"))
                .hintColor(TEXT_MUTED).setTextColor(TEXT).setMaxLength(32).left(contentX).top(searchTop)
                .size(contentW, searchH);

        // A flow is only as tall as its parent unless it covers its children, and wrapped rows would then be hidden
        // below the visible part instead of making the list scroll.
        this.cells = Flow.row().wrap().collapseDisabledChild().childPadding(CELL_GAP).crossAxisChildPadding(CELL_GAP)
                .width(contentW).coverChildrenHeight();
        for (EmojiButton button : this.buildCells()) {
            this.cells.child(button);
        }
        this.grid = new ScrollWidget<>(new VerticalScrollData(true)).size(contentW, gridH);
        this.grid.child(this.cells);

        panel.child(this.search);
        panel.child(this.grid.left(contentX).top(gridTop));
        if (this.selectedCategory >= this.rows.size()) {
            this.selectedCategory = 0;
        }
        this.updateRows();
        this.applyFilter();
        return panel;
    }

    @Override
    public void onResize(int width, int height) {
        super.onResize(width, height);
        if (width != this.builtWidth || height != this.builtHeight) {
            ClientHandler.reopenEmojiMenu();
        }
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (this.search == null) {
            return;
        }
        String text = this.search.getText();
        if (text == null) {
            text = "";
        }
        if (!text.equals(this.lastText)) {
            this.lastText = text;
            this.query = text;
            this.applyFilter();
        }
    }

    @Override
    public void onClose() {
        EmojiScreens.leave();
        super.onClose();
    }

    private static Flow bar(int width, int height) {
        return Flow.row().size(width, height).background(new Rectangle().color(PANEL_BORDER));
    }

    private List<EmojiButton> buildCells() {
        for (Emoji emoji : Constants.EMOJI_LIST) {
            if (emoji.keys.isEmpty()) {
                continue;
            }
            this.buttons.add(new EmojiButton(this, emoji));
        }
        return this.buttons;
    }

    private List<CategoryRow> buildRows() {
        this.rows.add(new CategoryRow(this, ROW_ALL, I18n.format("emojiful.menu.all")));
        this.rows.add(new CategoryRow(this, ROW_FAVORITES, I18n.format("emojiful.menu.favorites")));
        for (int i = 0; i < ClientEmojiHandler.CATEGORIES.size(); ++i) {
            this.rows.add(new CategoryRow(this, i + 2, ClientEmojiHandler.CATEGORIES.get(i).name()));
        }
        return this.rows;
    }

    private void selectCategory(int index) {
        if (this.selectedCategory == index) {
            return;
        }
        this.selectedCategory = index;
        rememberedCategory = index;
        this.updateRows();
        this.applyFilter();
    }

    private void toggleFavorite(EmojiButton button) {
        EmojiFavorites.toggle(button.emoji);
        button.refreshFavorite();
        if (this.selectedCategory == ROW_FAVORITES) {
            this.applyFilter();
        }
    }

    private void updateRows() {
        for (CategoryRow row : this.rows) {
            boolean selected = row.index == this.selectedCategory;
            row.background(new Rectangle().color(selected ? NAV_ROW_SELECTED : 0x00000000));
            row.hoverBackground(new Rectangle().color(NAV_ROW_HOVER));
            row.label.color(selected ? ACCENT : TEXT);
        }
    }

    private void applyFilter() {
        if (this.grid == null || this.buttons == null) {
            return;
        }
        rememberedQuery = this.query == null ? "" : this.query;
        String search = this.query == null ? "" : this.query.toLowerCase(Locale.ROOT).trim();
        String category = this.selectedCategory > ROW_FAVORITES
                ? ClientEmojiHandler.CATEGORIES.get(this.selectedCategory - 2).name()
                : null;
        boolean favoritesOnly = this.selectedCategory == ROW_FAVORITES;
        int matched = 0;
        int shown = 0;
        for (EmojiButton button : this.buttons) {
            boolean inSection = favoritesOnly ? EmojiFavorites.contains(button.emoji)
                    : category == null || category.equals(button.emoji.group);
            boolean matches = inSection && button.matches(search);
            if (matches) {
                ++matched;
            }
            boolean visible = matches && matched <= MAX_CELLS;
            if (visible) {
                ++shown;
            }
            button.setEnabled(visible);
        }
        this.matchedCount = matched;
        this.shownCount = shown;
        // A collapsed cell takes no space, so the matches close up instead of leaving the slots of the hidden cells.
        this.cells.scheduleResize();
        this.grid.scheduleResize();
    }

    private static void sendEmoji(String key) {
        EntityClientPlayerMP player = Minecraft.getMinecraft().thePlayer;
        if (player == null) {
            return;
        }
        player.sendChatMessage(key);
    }

    private static String fit(String text, int width) {
        Minecraft minecraft = Minecraft.getMinecraft();
        String trimmed = minecraft.fontRenderer.trimStringToWidth(text, width);
        return trimmed.length() == text.length() ? trimmed
                : minecraft.fontRenderer.trimStringToWidth(text, width - 6) + "..";
    }

    private final class CountLabel implements IDrawable {

        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme widgetTheme) {
            int shown = EmojiMenuScreen.this.shownCount;
            int matched = EmojiMenuScreen.this.matchedCount;
            String text = shown < matched ? I18n.format("emojiful.menu.count_limited", shown, matched)
                    : I18n.format("emojiful.menu.count", matched);
            Minecraft minecraft = Minecraft.getMinecraft();
            minecraft.fontRenderer.drawStringWithShadow(
                    text,
                    x + width - minecraft.fontRenderer.getStringWidth(text),
                    y + 1,
                    TEXT_MUTED);
        }
    }

    private static final class Tab extends ButtonWidget<Tab> {

        private Tab(String label, boolean active, Runnable action) {
            background(new Rectangle().color(active ? 0xFF2A2A2A : CELL_FILL));
            hoverBackground(new Rectangle().color(CELL_HOVER));
            child(IKey.str(label).asWidget().left(4).top(3).color(active ? ACCENT : TEXT));
            onMouseTapped(mouseButton -> {
                if (action != null) {
                    action.run();
                }
                return true;
            });
        }
    }

    private static final class CategoryRow extends ButtonWidget<CategoryRow> {

        private final int index;
        private final TextWidget<?> label;

        private CategoryRow(EmojiMenuScreen screen, int index, String name) {
            this.index = index;
            this.label = IKey.str(fit(name, SIDEBAR_W - 12)).asWidget();
            size(SIDEBAR_W - 1, ROW_H);
            background(new Rectangle().color(0x00000000));
            hoverBackground(new Rectangle().color(NAV_ROW_HOVER));
            addTooltipLine(name);
            child(this.label.left(4).top(2));
            onMouseTapped(mouseButton -> {
                screen.selectCategory(this.index);
                return true;
            });
        }
    }

    private static final class EmojiButton extends ButtonWidget<EmojiButton> {

        private final Emoji emoji;
        private final String searchText;

        private EmojiButton(EmojiMenuScreen screen, Emoji emoji) {
            this.emoji = emoji;
            this.searchText = searchText(emoji);
            size(CELL);
            background(new Rectangle().color(CELL_FILL));
            hoverBackground(new Rectangle().color(CELL_HOVER));
            overlay(new EmojiIcon(emoji));
            addTooltipLine(emoji.name);
            for (String key : emoji.keys) {
                addTooltipLine(key);
            }
            addTooltipLine(I18n.format("emojiful.menu.favorite"));
            this.refreshFavorite();
            onMouseTapped(mouseButton -> {
                if (mouseButton == 1) {
                    screen.toggleFavorite(this);
                } else {
                    sendEmoji(emoji.getShorterString());
                }
                return true;
            });
        }

        private void refreshFavorite() {
            background(new Rectangle().color(EmojiFavorites.contains(this.emoji) ? CELL_FAVORITE : CELL_FILL));
        }

        private boolean matches(String query) {
            return query.isEmpty() || this.searchText.contains(query);
        }

        private static String searchText(Emoji emoji) {
            StringBuilder text = new StringBuilder(emoji.name == null ? "" : emoji.name.toLowerCase(Locale.ROOT));
            for (String candidate : emoji.keys) {
                text.append(' ').append(candidate.toLowerCase(Locale.ROOT));
            }
            return text.toString();
        }
    }

    private static final class EmojiIcon implements IDrawable {

        /**
         * An animated emoji changes its texture up to a hundred times a second, so the drawables are shared instead of
         * building a new one for every frame of every visible cell.
         */
        private static final Map<ResourceLocation, UITexture> TEXTURES = new FrameTextures();

        private final Emoji emoji;

        private EmojiIcon(Emoji emoji) {
            this.emoji = emoji;
        }

        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme widgetTheme) {
            texture(this.emoji.getResourceLocationForBinding()).draw(x + 1, y + 1, width - 2, height - 2);
        }

        private static UITexture texture(ResourceLocation location) {
            UITexture cached = TEXTURES.get(location);
            if (cached != null) {
                return cached;
            }
            UITexture built = UITexture.builder().location(location).fullImage().nonOpaque().build();
            TEXTURES.put(location, built);
            return built;
        }

        private static final class FrameTextures extends LinkedHashMap<ResourceLocation, UITexture> {

            private static final long serialVersionUID = 1L;
            private static final int MAX_TEXTURES = 512;

            private FrameTextures() {
                super(64, 0.75F, true);
            }

            @Override
            protected boolean removeEldestEntry(Map.Entry<ResourceLocation, UITexture> eldest) {
                return size() > MAX_TEXTURES;
            }
        }
    }
}
