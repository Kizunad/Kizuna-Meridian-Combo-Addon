package dev.kizuna.meridian.combo.client.api;

import dev.kizuna.inventoryui.client.ClientRuntime;
import dev.kizuna.inventoryui.theme.ThemeTokens;
import io.wispforest.owo.ui.base.BaseUIComponent;
import io.wispforest.owo.ui.core.CursorStyle;
import io.wispforest.owo.ui.core.OwoUIGraphics;
import io.wispforest.owo.ui.core.Sizing;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import org.lwjgl.glfw.GLFW;

/**
 * 连招窗口里的按钮：可以带图标或勾选框，右端可以带标记，可以标成选中、灰掉。字放不下时截短加省略号，悬停看全文。
 * 灰掉时点了没反应，悬停照样能看到说明。
 */
public final class PageButton extends BaseUIComponent {
    private static final int INSET = 4;
    private static final int ICON = 12;
    private static final int ICON_TEXTURE = 32;
    private static final int BOX = 8;
    private static final int BOX_MARK_INSET = 2;
    private static final int SELECTED_BAR = 2;
    private static final int MARK_LINE = 1;
    private static final int MARK_INSET = 2;
    private static final int LINE = 9;
    private static final String ELLIPSIS = "…";
    private final ClientRuntime runtime;
    private final Component text;
    private final Runnable action;
    private Identifier icon;
    private Boolean checked;
    private Component tag = Component.empty();
    private List<Component> notes = List.of();
    private boolean selected;
    private boolean marked;
    private boolean enabled = true;
    private boolean centered;
    private boolean plain;
    private String shownTooltip = "";

    PageButton(ClientRuntime runtime, Component text, Runnable action) {
        // 缺省撑满一行，靠左写字。
        this.runtime = runtime;
        this.text = text;
        this.action = action;
        sizing(Sizing.fill(PageWidgets.FULL), Sizing.fixed(PageWidgets.ROW_HEIGHT));
        cursorStyle(CursorStyle.HAND);
    }

    public PageButton icon(Optional<Identifier> texture) {
        // 字前面画一张 32×32 的贴图；没有就不画。
        icon = texture.orElse(null);
        return this;
    }

    public PageButton selected(boolean value) {
        // 选中的左边有一条强调色。
        selected = value;
        return this;
    }

    public PageButton enabled(boolean value) {
        // 灰掉以后不响应点击。
        enabled = value;
        var cursor = CursorStyle.NOT_ALLOWED;
        if (value) {
            cursor = CursorStyle.HAND;
        }
        cursorStyle(cursor);
        return this;
    }

    public PageButton centered() {
        // 窄按钮的字居中。
        centered = true;
        return this;
    }

    public PageButton plain() {
        // 只写字和图标，没有底色，也点不动；截短和悬停看全文照旧。
        plain = true;
        cursorStyle(CursorStyle.POINTER);
        return this;
    }

    public PageButton note(Component... explanation) {
        // 悬停时写在全名下面的说明，一项一行。
        notes = List.of(explanation);
        return this;
    }

    public PageButton tag(Component text) {
        // 右端用强调色写的标记；名字再长也先截名字，标记留着。
        tag = text;
        return this;
    }

    public PageButton marked(boolean value) {
        // 底边描一条强调色，表示这一格已经占用。
        marked = value;
        return this;
    }

    void check(boolean value) {
        // 带勾选框。
        checked = value;
    }

    public boolean checked() {
        // 勾上没有；不带勾选框的按钮一律没勾。
        return checked != null && checked;
    }

    public boolean enabled() {
        // 能不能点。
        return enabled;
    }

    public Component text() {
        // 按钮上的全文。
        return text;
    }

    @Override
    public void draw(OwoUIGraphics context, int mouseX, int mouseY, float partialTicks, float delta) {
        // 底色、边框、选中条、勾选框或图标、字，依次画。
        if (!plain) {
            drawFrame(context);
        }
        if (selected) {
            context.fill(x, y, x + SELECTED_BAR, y + height, runtime.color(ThemeTokens.ACCENT));
        }
        if (marked) {
            int bottom = y + height - MARK_INSET;
            context.fill(x + INSET, bottom - MARK_LINE, x + width - INSET, bottom, runtime.color(ThemeTokens.ACCENT));
        }
        int left = x + INSET;
        String token = ThemeTokens.MUTED_TEXT;
        if (enabled) {
            token = ThemeTokens.TEXT;
        }
        int color = runtime.color(token);
        if (checked != null) {
            drawBox(context, left, color);
            left += BOX + INSET;
        }
        if (icon != null) {
            context.blit(RenderPipelines.GUI_TEXTURED, icon, left, y + (height - ICON) / 2, 0, 0, ICON, ICON,
                    ICON_TEXTURE, ICON_TEXTURE, ICON_TEXTURE, ICON_TEXTURE);
            left += ICON + INSET;
        }
        drawText(context, left, color);
    }

    private void drawFrame(OwoUIGraphics context) {
        // 指着或有键盘焦点时换底色、描强调色。
        String fill = ThemeTokens.CONTROL;
        String border = ThemeTokens.BORDER;
        if (enabled && (hovered || focused())) {
            fill = ThemeTokens.CONTROL_HOVER;
            border = ThemeTokens.ACCENT;
        }
        context.fill(x, y, x + width, y + height, runtime.color(fill));
        context.drawRectOutline(x, y, width, height, runtime.color(border));
    }

    private void drawBox(OwoUIGraphics context, int left, int color) {
        // 空心方框，勾上时里面填实。
        int top = y + (height - BOX) / 2;
        context.drawRectOutline(left, top, BOX, BOX, color);
        if (checked) {
            int mark = color;
            if (enabled) {
                mark = runtime.color(ThemeTokens.ACCENT);
            }
            context.fill(left + BOX_MARK_INSET, top + BOX_MARK_INSET, left + BOX - BOX_MARK_INSET,
                    top + BOX - BOX_MARK_INSET, mark);
        }
    }

    private void drawText(OwoUIGraphics context, int left, int color) {
        // 放不下就截短；截短了或者另有说明时悬停显示。
        var font = Minecraft.getInstance().font;
        String full = text.getString();
        int top = y + (height - LINE) / 2 + 1;
        int right = x + width - INSET / 2;
        if (!tag.getString().isEmpty()) {
            right -= font.width(tag) + INSET / 2;
            context.text(font, tag, right, top, runtime.color(ThemeTokens.ACCENT), false /* shadow */);
            right -= INSET;
        }
        int start = left;
        if (centered) {
            start = x + INSET / 2;
        }
        int room = Math.max(1, right - start);
        String shown = full;
        boolean cut = font.width(full) > room;
        if (cut) {
            shown = font.plainSubstrByWidth(full, Math.max(1, room - font.width(ELLIPSIS))) + ELLIPSIS;
        }
        if (centered && !cut) {
            start = x + (width - font.width(shown)) / 2;
        }
        context.text(font, shown, start, top, color, false /* shadow */);
        updateTooltip(full, cut);
    }

    private void updateTooltip(String full, boolean cut) {
        // 内容没变就不重建悬停框。
        var lines = new ArrayList<Component>();
        if (cut) {
            lines.add(text);
        }
        lines.addAll(notes);
        String key = cut + full + lines.size();
        if (key.equals(shownTooltip)) {
            return;
        }
        shownTooltip = key;
        if (!lines.isEmpty()) {
            tooltip(List.copyOf(lines));
        }
    }

    private boolean focused() {
        // 键盘焦点和鼠标悬停同样高亮。
        return focusHandler() != null && focusHandler().focused() == this;
    }

    @Override
    public boolean onMouseDown(MouseButtonEvent event, boolean doubleClick) {
        // 只认左键。
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return super.onMouseDown(event, doubleClick);
        }
        press();
        return true;
    }

    @Override
    public boolean onKeyPress(KeyEvent event) {
        // 有键盘焦点时回车、空格等于点一下。
        if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_SPACE) {
            press();
            return true;
        }
        return super.onKeyPress(event);
    }

    private void press() {
        // 和原版按钮一样响一声。
        if (!enabled || plain) {
            return;
        }
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
        action.run();
    }

    @Override
    public boolean canFocus(FocusSource source) {
        // 只有 Tab 能把焦点移过来；鼠标点完不留高亮，也不抢名字框的焦点语义。
        return enabled && !plain && source == FocusSource.KEYBOARD_CYCLE;
    }
}
