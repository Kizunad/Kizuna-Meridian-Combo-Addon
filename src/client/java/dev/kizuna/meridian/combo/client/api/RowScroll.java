package dev.kizuna.meridian.combo.client.api;

import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.ScrollContainer;
import io.wispforest.owo.ui.core.Sizing;

/** 等高行的滚动列表：自己的高度收成整行数，每次滚一行，上下边都不会截出半行。 */
final class RowScroll extends ScrollContainer<FlowLayout> {
    private final int pitch;
    private final int rowGap;

    RowScroll(FlowLayout rows, int pitch, int rowGap) {
        // pitch 是一行连同行距的高度。
        super(ScrollDirection.VERTICAL, Sizing.fill(PageWidgets.FULL), Sizing.fill(PageWidgets.FULL), rows);
        this.pitch = pitch;
        this.rowGap = rowGap;
        scrollStep(pitch);
    }

    @Override
    protected void applySizing() {
        // n 行占 n × pitch 减去最后一个行距；连一行都放不下时不收。
        super.applySizing();
        if (height >= pitch) {
            height -= (height + rowGap) % pitch;
        }
    }
}
