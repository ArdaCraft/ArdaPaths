package space.ajcool.ardapaths.screens.widgets;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import space.ajcool.ardapaths.core.data.config.shared.ChapterData;

import java.util.List;
import java.util.function.Consumer;

/**
 * Builds a chapter dropdown with compact controls for selecting the adjacent chapter.
 */
public final class ChapterStepper {
    /** Width of each adjacent-chapter button. */
    private static final int BUTTON_WIDTH = 20;

    /**
     * Prevents construction of this widget helper.
     */
    private ChapterStepper() {
    }

    /**
     * Adds previous and next buttons around an already configured chapter dropdown.
     *
     * @param widgetAdder callback that attaches widgets to the owning screen
     * @param x left edge of the complete stepper
     * @param y top edge of the complete stepper
     * @param totalWidth total width occupied by both buttons, gaps, and dropdown
     * @param height widget height
     * @param dropdown configured chapter dropdown
     * @param onSelect callback that applies an adjacent chapter selection
     */
    public static void build(Consumer<AbstractWidget> widgetAdder, int x, int y, int totalWidth, int height,
                             DropdownWidget<ChapterData> dropdown, Consumer<ChapterData> onSelect) {
        List<ChapterData> chapters = dropdown.getOptions();
        int selectedIndex = chapters.indexOf(dropdown.getSelected());

        Button previous = Button.builder(Component.literal("◀"), ignored ->
                        selectAt(chapters, selectedIndex - 1, onSelect))
                .pos(x, y)
                .size(BUTTON_WIDTH, height)
                .tooltip(Tooltip.create(Component.translatable("ardapaths.client.chapter_selector.previous")))
                .build();
        previous.active = selectedIndex > 0;

        Button next = Button.builder(Component.literal("▶"), ignored ->
                        selectAt(chapters, selectedIndex + 1, onSelect))
                .pos(x + totalWidth - BUTTON_WIDTH, y)
                .size(BUTTON_WIDTH, height)
                .tooltip(Tooltip.create(Component.translatable("ardapaths.client.chapter_selector.next")))
                .build();
        next.active = selectedIndex >= 0 && selectedIndex < chapters.size() - 1;

        widgetAdder.accept(previous);
        widgetAdder.accept(dropdown);
        widgetAdder.accept(next);
    }

    /**
     * Applies a chapter at a known valid adjacent list position.
     *
     * @param chapters ordered chapter options
     * @param index option index to select
     * @param onSelect selection callback
     */
    private static void selectAt(List<ChapterData> chapters, int index, Consumer<ChapterData> onSelect) {
        if (index >= 0 && index < chapters.size()) {
            onSelect.accept(chapters.get(index));
        }
    }
}
