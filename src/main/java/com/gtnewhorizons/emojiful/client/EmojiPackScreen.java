package com.gtnewhorizons.emojiful.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.resources.I18n;

import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.drawable.Rectangle;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.viewport.GuiContext;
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
import com.gtnewhorizons.emojiful.util.EmojiPacks;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Lists the packs of the configured pack index and downloads the one that gets clicked. The screen uses the same panel,
 * toolbar, sidebar and search layout as the emoji menu, only the content is different.
 * <p>
 * ModularUI builds the panel inside the screen constructor, before any field of this class is assigned. The panel is
 * therefore created by a static method that receives the pack list and the index error as arguments instead of reading
 * instance state.
 */
@SideOnly(Side.CLIENT)
public class EmojiPackScreen extends ModularScreen {

    private static final int PANEL_MARGIN = 20;
    private static final int TOOLBAR_H = 16;
    private static final int SIDEBAR_W = 110;
    private static final int ROW_H = 12;
    private static final int PACK_ROW_H = 14;

    private static final int PANEL_FILL = 0xE0101010;
    private static final int PANEL_BORDER = 0xFF5A5A5A;
    private static final int NAV_TITLE_FILL = 0xD0202020;
    private static final int NAV_ROW_SELECTED = 0x20FFFFFF;
    private static final int NAV_ROW_HOVER = 0x40FFFFFF;
    private static final int CELL_FILL = 0x20FFFFFF;
    private static final int CELL_HOVER = 0x40FFFFFF;
    private static final int TEXT = 0xFFE8E8E8;
    private static final int TEXT_MUTED = 0xFFAAAAAA;
    private static final int TEXT_ERROR = 0xFFFF6A6A;
    private static final int ACCENT = 0xFF5EA8FF;
    private static final int TAB_ACTIVE = 0xFF2A2A2A;

    private int builtWidth;
    private int builtHeight;

    public EmojiPackScreen(List<EmojiPacks.Pack> packs, String error) {
        super(Constants.MOD_ID, context -> buildPanel(packs, error));
        useTheme("vanilla_dark");
        Minecraft minecraft = Minecraft.getMinecraft();
        ScaledResolution resolution = new ScaledResolution(minecraft, minecraft.displayWidth, minecraft.displayHeight);
        this.builtWidth = resolution.getScaledWidth();
        this.builtHeight = resolution.getScaledHeight();
        EmojiScreens.enter();
    }

    @Override
    public void onResize(int width, int height) {
        super.onResize(width, height);
        if (width != this.builtWidth || height != this.builtHeight) {
            ClientHandler.reopenPackBrowser();
        }
    }

    @Override
    public void onClose() {
        EmojiScreens.leave();
        super.onClose();
    }

    private static ModularPanel buildPanel(List<EmojiPacks.Pack> packs, String error) {
        Browser browser = new Browser(packs, error);

        Minecraft minecraft = Minecraft.getMinecraft();
        ScaledResolution resolution = new ScaledResolution(minecraft, minecraft.displayWidth, minecraft.displayHeight);
        int panelW = Math.max(260, Math.min(540, resolution.getScaledWidth() - PANEL_MARGIN * 2));
        int panelH = Math.max(170, Math.min(330, resolution.getScaledHeight() - PANEL_MARGIN * 2));

        int contentX = SIDEBAR_W + 5;
        int contentW = Math.max(64, panelW - contentX - 5);
        int searchTop = TOOLBAR_H + 3;
        int searchH = 16;
        int gridTop = searchTop + searchH + 3;
        int gridH = Math.max(20, panelH - gridTop - 18);
        int rowsTop = TOOLBAR_H * 2 + 2;

        ModularPanel panel = ModularPanel.defaultPanel("emojiful_packs").size(panelW, panelH)
                .background(new Rectangle().color(PANEL_FILL));
        panel.child(bar(panelW, 1).top(0));
        panel.child(bar(panelW, 1).bottom(0));
        panel.child(bar(1, panelH).left(0));
        panel.child(bar(1, panelH).right(0));
        panel.child(bar(panelW - 2, 1).left(1).top(TOOLBAR_H));
        panel.child(bar(1, panelH - rowsTop).left(SIDEBAR_W).top(rowsTop));
        panel.child(bar(SIDEBAR_W, 1).left(1).top(TOOLBAR_H + TOOLBAR_H));

        panel.child(
                new Tab(I18n.format("emojiful.menu.title"), false, ClientHandler::openEmojiMenu).left(6).top(2)
                        .size(46, 12));
        panel.child(new Tab(I18n.format("emojiful.menu.online"), true, null).left(54).top(2).size(44, 12));
        panel.child(Flow.row().size(110, 10).right(19).top((TOOLBAR_H - 10) / 2).overlay(new CountLabel(browser)));
        panel.child(ButtonWidget.panelCloseButton().size(12).right(3).top(2));

        Flow navTitle = Flow.row().size(SIDEBAR_W, TOOLBAR_H).left(1).top(TOOLBAR_H + 1)
                .background(new Rectangle().color(NAV_TITLE_FILL));
        navTitle.child(IKey.lang("emojiful.menu.packs.styles").asWidget().left(4).top((TOOLBAR_H - 8) / 2).color(TEXT));
        panel.child(navTitle);

        Grid navList = new Grid().width(SIDEBAR_W - 1).height(panelH - rowsTop - 1)
                .scrollable(new VerticalScrollData(true)).gridOf(1, browser.buildStyleRows());
        panel.child(navList.left(1).top(rowsTop));

        TextFieldWidget search = new TextFieldWidget() {

            @Override
            protected void onTextChanged() {
                super.onTextChanged();
                browser.setQuery(getText());
            }
        };
        search.value(new StringValue(rememberedQuery())).hintText(I18n.format("emojiful.menu.packs.search"))
                .hintColor(TEXT_MUTED).setTextColor(TEXT).setMaxLength(32).left(contentX).top(searchTop)
                .size(contentW, searchH);

        browser.cells = Flow.col().collapseDisabledChild().width(contentW).coverChildrenHeight();
        for (PackRow row : browser.buildRows(contentW)) {
            browser.cells.child(row);
        }
        browser.grid = new ScrollWidget<>(new VerticalScrollData(true)).size(contentW, gridH);
        browser.grid.child(browser.cells);

        panel.child(search);
        panel.child(browser.grid.left(contentX).top(gridTop));
        panel.child(Flow.row().size(contentW, 2).left(contentX).bottom(14).overlay(new ProgressBar(browser)));
        panel.child(Flow.row().size(contentW, 10).left(contentX).bottom(3).overlay(new StatusLine(browser)));
        browser.applyFilter();
        return panel;
    }

    private static String rememberedQuery() {
        return Browser.rememberedQuery == null ? "" : Browser.rememberedQuery;
    }

    private static Flow bar(int width, int height) {
        return Flow.row().size(width, height).background(new Rectangle().color(PANEL_BORDER));
    }

    private static String fit(String text, int width) {
        Minecraft minecraft = Minecraft.getMinecraft();
        String trimmed = minecraft.fontRenderer.trimStringToWidth(text, width);
        return trimmed.length() == text.length() ? trimmed
                : minecraft.fontRenderer.trimStringToWidth(text, width - 6) + "..";
    }

    /**
     * Holds the packs, the selected style and the download state that the sidebar, the rows and the status line share.
     */
    private static final class Browser {

        private final List<Entry> entries = new ArrayList<>();
        private final List<String> styles = new ArrayList<>();
        private final List<PackRow> rows = new ArrayList<>();
        private final List<StyleRow> styleRows = new ArrayList<>();

        private static String rememberedStyle;
        private static String rememberedQuery = "";

        private ScrollWidget<?> grid;
        private Flow cells;
        private String selectedStyle;
        private String query;

        private volatile String status;
        private volatile boolean failed;
        private volatile boolean busy;
        private volatile long progressDone;
        private volatile long progressTotal;

        private int shownCount;
        private int matchedCount;

        private Browser(List<EmojiPacks.Pack> packs, String error) {
            Map<String, Integer> styleNames = new LinkedHashMap<>();
            for (EmojiPacks.Pack pack : packs == null ? Collections.<EmojiPacks.Pack>emptyList() : packs) {
                String fullName = pack.name == null ? "Packs" : pack.name;
                int split = fullName.indexOf('|');
                String style = split < 0 ? "Packs" : fullName.substring(0, split).trim();
                String label = split < 0 ? fullName : fullName.substring(split + 1).trim();
                styleNames.putIfAbsent(style, styleNames.size());
                entries.add(new Entry(style, label, pack));
            }
            styles.addAll(styleNames.keySet());
            this.selectedStyle = rememberedStyle != null && styles.contains(rememberedStyle) ? rememberedStyle : null;
            this.query = rememberedQuery == null ? "" : rememberedQuery;
            if (error != null) {
                this.status = error;
                this.failed = true;
            } else if (entries.isEmpty()) {
                this.status = I18n.format("emojiful.menu.packs.no_index");
            }
        }

        private List<StyleRow> buildStyleRows() {
            styleRows.add(new StyleRow(this, null, I18n.format("emojiful.menu.all")));
            for (String style : styles) {
                styleRows.add(new StyleRow(this, style, style));
            }
            refreshStyleRows();
            return styleRows;
        }

        private List<PackRow> buildRows(int width) {
            for (Entry entry : entries) {
                rows.add(new PackRow(this, entry, width));
            }
            return rows;
        }

        private void selectStyle(String style) {
            this.selectedStyle = style;
            rememberedStyle = style;
            refreshStyleRows();
            applyFilter();
        }

        private void refreshStyleRows() {
            for (StyleRow row : styleRows) {
                boolean selected = row.style == null ? this.selectedStyle == null
                        : row.style.equals(this.selectedStyle);
                row.background(new Rectangle().color(selected ? NAV_ROW_SELECTED : 0x00000000));
                row.hoverBackground(new Rectangle().color(NAV_ROW_HOVER));
                row.label.color(selected ? ACCENT : TEXT);
            }
        }

        private void setQuery(String text) {
            rememberedQuery = text == null ? "" : text;
            this.query = text == null ? "" : text.toLowerCase(Locale.ROOT).trim();
            applyFilter();
        }

        private void applyFilter() {
            if (this.grid == null) {
                return;
            }
            int matched = 0;
            for (PackRow row : rows) {
                boolean inSection = this.selectedStyle == null || this.selectedStyle.equals(row.entry.style);
                boolean matches = inSection && (this.query.isEmpty() || row.searchText.contains(this.query));
                if (matches) {
                    ++matched;
                }
                row.setEnabled(matches);
            }
            this.matchedCount = matched;
            this.shownCount = matched;
            // A collapsed row takes no space, so a filtered list closes up instead of leaving empty rows.
            this.cells.scheduleResize();
            this.grid.scheduleResize();
        }

        private void refreshInstalled() {
            for (PackRow row : this.rows) {
                row.refreshInstalled();
            }
        }

        /**
         * Adds the pack when it is not there yet and removes it again when it is, so repeated clicks toggle it.
         */
        private void toggle(EmojiPacks.Pack pack) {
            if (this.busy) {
                return;
            }
            if (!EmojiPacks.installedFile(pack).isFile()) {
                download(pack);
                return;
            }
            this.failed = false;
            this.progressDone = 0;
            this.progressTotal = 0;
            try {
                EmojiPacks.uninstall(pack);
                this.status = I18n.format("emojiful.menu.packs.removed", pack.name);
                refreshInstalled();
                ClientEmojiHandler.reload();
            } catch (Exception e) {
                Constants.LOG.warn("Could not remove the emoji pack " + pack.name, e);
                this.failed = true;
                this.status = I18n.format("emojiful.menu.packs.failed", String.valueOf(e.getMessage()));
            }
        }

        private void download(EmojiPacks.Pack pack) {
            if (this.busy) {
                return;
            }
            this.busy = true;
            this.failed = false;
            this.progressDone = 0;
            this.progressTotal = 0;
            this.status = I18n.format("emojiful.menu.packs.downloading", pack.name);
            Thread thread = new Thread(() -> {
                try {
                    EmojiPacks.install(pack, (done, total) -> {
                        this.progressDone = done;
                        this.progressTotal = total;
                    });
                    Minecraft.getMinecraft().func_152344_a(() -> {
                        this.busy = false;
                        this.status = I18n.format("emojiful.menu.packs.done", pack.name);
                        refreshInstalled();
                        ClientEmojiHandler.reload();
                    });
                } catch (Exception e) {
                    Constants.LOG.warn("Could not download the emoji pack " + pack.name, e);
                    Minecraft.getMinecraft().func_152344_a(() -> {
                        this.busy = false;
                        this.failed = true;
                        this.status = I18n.format("emojiful.menu.packs.failed", String.valueOf(e.getMessage()));
                    });
                }
            }, "Emojiful Pack Download");
            thread.setDaemon(true);
            thread.start();
        }
    }

    private static final class Entry {

        private final String style;
        private final String label;
        private final EmojiPacks.Pack pack;

        private Entry(String style, String label, EmojiPacks.Pack pack) {
            this.style = style;
            this.label = label;
            this.pack = pack;
        }

        private String searchText() {
            String name = this.pack.name == null ? this.label : this.pack.name;
            return name.toLowerCase(Locale.ROOT) + " " + this.label.toLowerCase(Locale.ROOT);
        }
    }

    private static final class Tab extends ButtonWidget<Tab> {

        private Tab(String label, boolean active, Runnable action) {
            background(new Rectangle().color(active ? TAB_ACTIVE : CELL_FILL));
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

    private static final class StyleRow extends ButtonWidget<StyleRow> {

        private final String style;
        private final TextWidget<?> label;

        private StyleRow(Browser browser, String style, String name) {
            this.style = style;
            this.label = IKey.str(fit(name, SIDEBAR_W - 12)).asWidget();
            size(SIDEBAR_W - 1, ROW_H);
            background(new Rectangle().color(0x00000000));
            hoverBackground(new Rectangle().color(NAV_ROW_HOVER));
            addTooltipLine(name);
            child(this.label.size(SIDEBAR_W - 8, 8).left(4).top(2));
            onMouseTapped(mouseButton -> {
                browser.selectStyle(this.style);
                return true;
            });
        }
    }

    private static final class PackRow extends ButtonWidget<PackRow> {

        private final Browser browser;
        private final Entry entry;
        private final String searchText;
        private final int width;
        private boolean installed;

        private PackRow(Browser browser, Entry entry, int width) {
            this.browser = browser;
            this.entry = entry;
            this.width = width;
            this.searchText = entry.searchText();
            this.installed = EmojiPacks.installedFile(entry.pack).isFile();
            size(width, PACK_ROW_H);
            background(new Rectangle().color(CELL_FILL));
            hoverBackground(new Rectangle().color(CELL_HOVER));
            overlay(new RowLabel(this));
            addTooltipLine(entry.label);
            addTooltipLine(I18n.format("emojiful.menu.packs.toggle"));
            onMouseTapped(mouseButton -> {
                browser.toggle(entry.pack);
                return true;
            });
        }

        /**
         * Installed packs stay visible, but they cannot be added twice.
         */
        private void refreshInstalled() {
            this.installed = EmojiPacks.installedFile(this.entry.pack).isFile();
        }

    }

    /**
     * Draws the pack name and its emoji count directly, so the row text does not depend on widget layout.
     */
    private static final class RowLabel implements IDrawable {

        private final PackRow row;

        private RowLabel(PackRow row) {
            this.row = row;
        }

        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme widgetTheme) {
            Minecraft minecraft = Minecraft.getMinecraft();
            String name = fit(this.row.entry.label, Math.max(40, this.row.width - 80));
            minecraft.fontRenderer.drawStringWithShadow(name, x + 4, y + 3, this.row.installed ? ACCENT : TEXT);
            String count = this.row.entry.pack.count > 0 ? String.valueOf(this.row.entry.pack.count)
                    : this.row.installed ? I18n.format("emojiful.menu.packs.installed") : "";
            if (this.row.installed) {
                count = count.isEmpty() ? I18n.format("emojiful.menu.packs.installed")
                        : count + " · " + I18n.format("emojiful.menu.packs.installed");
            }
            if (!count.isEmpty()) {
                minecraft.fontRenderer.drawStringWithShadow(
                        count,
                        x + this.row.width - 6 - minecraft.fontRenderer.getStringWidth(count),
                        y + 4,
                        TEXT);
            }
        }
    }

    private static final class CountLabel implements IDrawable {

        private final Browser browser;

        private CountLabel(Browser browser) {
            this.browser = browser;
        }

        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme widgetTheme) {
            String text = I18n.format("emojiful.menu.packs.count", this.browser.shownCount);
            Minecraft minecraft = Minecraft.getMinecraft();
            minecraft.fontRenderer.drawStringWithShadow(
                    text,
                    x + width - minecraft.fontRenderer.getStringWidth(text),
                    y + 1,
                    TEXT_MUTED);
        }
    }

    /**
     * Thin bar that fills up while the pack json is read.
     */
    private static final class ProgressBar implements IDrawable {

        private final Browser browser;

        private ProgressBar(Browser browser) {
            this.browser = browser;
        }

        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme widgetTheme) {
            long total = this.browser.progressTotal;
            if (!this.browser.busy || total <= 0) {
                return;
            }
            float ratio = Math.min(1F, this.browser.progressDone / (float) total);
            new Rectangle().color(PANEL_BORDER).draw(context, x, y, width, height, widgetTheme);
            new Rectangle().color(ACCENT).draw(context, x, y, Math.max(1, (int) (width * ratio)), height, widgetTheme);
        }
    }

    private static final class StatusLine implements IDrawable {

        private final Browser browser;

        private StatusLine(Browser browser) {
            this.browser = browser;
        }

        @Override
        public void draw(GuiContext context, int x, int y, int width, int height, WidgetTheme widgetTheme) {
            String text = this.browser.status;
            if (text == null || text.isEmpty()) {
                return;
            }
            long total = this.browser.progressTotal;
            if (this.browser.busy && total > 0) {
                int percent = (int) Math.min(100L, this.browser.progressDone * 100L / total);
                text = I18n.format("emojiful.menu.packs.progress", text, percent);
            }
            Minecraft minecraft = Minecraft.getMinecraft();
            String fitted = minecraft.fontRenderer.trimStringToWidth(text, width);
            if (fitted.length() < text.length() && fitted.length() > 3) {
                fitted = fitted.substring(0, fitted.length() - 3) + "...";
            }
            minecraft.fontRenderer.drawStringWithShadow(fitted, x, y + 1, this.browser.failed ? TEXT_ERROR : TEXT);
        }
    }
}
