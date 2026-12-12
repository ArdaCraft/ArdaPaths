package space.ajcool.ardapaths.screens;

import space.ajcool.ardapaths.core.data.MarkerId;
import space.ajcool.ardapaths.core.data.ShireReckoningCalendar;
import space.ajcool.ardapaths.core.data.TimeOfDay;
import space.ajcool.ardapaths.screens.widgets.InputBoxWidget;
import space.ajcool.ardapaths.screens.widgets.PreviousTimeSuggestion;
import space.ajcool.ardapaths.screens.widgets.TextValidationError;
import space.ajcool.ardapaths.screens.widgets.TextWidget;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Modal screen for choosing the endpoint markers and times used by server-side interpolation.
 */
public class TimeInterpolationPopup extends ArdaPathsScreen {
    /**
     * Width of text input controls.
     */
    private static final int INPUT_WIDTH = 150;

    /**
     * Height of text input controls.
     */
    private static final int INPUT_HEIGHT = 17;

    /**
     * Screen returned to after accepting or cancelling interpolation.
     */
    private final Screen parentScreen;

    /**
     * Initially selected first marker.
     */
    private final BlockPos startMarker;

    /**
     * Initially selected last marker.
     */
    private final BlockPos endMarker;

    /**
     * Callback receiving validated interpolation endpoints.
     */
    private final Consumer<Endpoints> onConfirm;

    /**
     * Lookup for the nearest previous configured marker time before a marker position.
     */
    private final Function<BlockPos, Long> previousTimeLookup;

    /**
     * Input for the start marker ID.
     */
    private InputBoxWidget startMarkerInput;

    /**
     * Input for the end marker ID.
     */
    private InputBoxWidget endMarkerInput;

    /**
     * Input for the start marker time.
     */
    private InputBoxWidget startTimeInput;

    /**
     * Input for the end marker time.
     */
    private InputBoxWidget endTimeInput;

    /**
     * Suggestion button helper for the start time input.
     */
    private PreviousTimeSuggestion startTimeSuggestion;

    /**
     * Suggestion button helper for the end time input.
     */
    private PreviousTimeSuggestion endTimeSuggestion;

    /**
     * Creates a time interpolation popup.
     *
     * @param parentScreen       screen returned to after closing
     * @param startMarker        initially selected first marker
     * @param endMarker          initially selected last marker
     * @param previousTimeLookup lookup for the previous configured time before a marker
     * @param onConfirm          callback for validated endpoint values
     */
    public TimeInterpolationPopup(Screen parentScreen,
                                  BlockPos startMarker,
                                  BlockPos endMarker,
                                  Function<BlockPos, Long> previousTimeLookup,
                                  Consumer<Endpoints> onConfirm) {
        super(Component.translatable("ardapaths.client.marker.configuration.screens.time_interpolation.title"));
        this.parentScreen = parentScreen;
        this.startMarker = startMarker;
        this.endMarker = endMarker;
        this.previousTimeLookup = previousTimeLookup;
        this.onConfirm = onConfirm;
    }

    /**
     * Builds labels, inputs, and buttons.
     */
    @Override
    protected void init() {
        int centerX = this.width / 2;
        int centerY = this.height / 2;
        int left = centerX - 155;

        startMarkerInput = buildMarkerInput(left, centerY - 35, Component.translatable("ardapaths.client.marker.configuration.screens.time_interpolation.start_marker"), MarkerId.format(startMarker));
        endMarkerInput = buildMarkerInput(left + 160, centerY - 35, Component.translatable("ardapaths.client.marker.configuration.screens.time_interpolation.end_marker"), MarkerId.format(endMarker));
        startTimeInput = buildTimeInput(left, centerY + 10, Component.translatable("ardapaths.client.marker.configuration.screens.time_interpolation.start_time"));
        endTimeInput = buildTimeInput(left + 160, centerY + 10, Component.translatable("ardapaths.client.marker.configuration.screens.time_interpolation.end_time"));
        startTimeSuggestion = PreviousTimeSuggestion.create(
                startTimeInput,
                suggestionFor(startMarkerInput),
                left,
                centerY + 32,
                INPUT_WIDTH,
                20,
                this::addRenderableWidget
        );
        endTimeSuggestion = PreviousTimeSuggestion.create(
                endTimeInput,
                suggestionFor(endMarkerInput),
                left + 160,
                centerY + 32,
                INPUT_WIDTH,
                20,
                this::addRenderableWidget
        );

        this.addRenderableWidget(Button.builder(Component.translatable("ardapaths.client.marker.configuration.screens.time_interpolation.ok"), ignored -> confirm())
                .bounds(centerX - 60, centerY + 60, 50, 20)
                .build());
        this.addRenderableWidget(Button.builder(Component.translatable("ardapaths.client.marker.configuration.screens.time_interpolation.cancel"), ignored -> onClose())
                .bounds(centerX + 10, centerY + 60, 60, 20)
                .build());
    }

    /**
     * Builds a marker ID input and its label.
     *
     * @param x     input x coordinate
     * @param y     input y coordinate
     * @param label label text
     * @param value initial input value
     * @return configured marker ID input
     */
    private InputBoxWidget buildMarkerInput(int x, int y, Component label, String value) {
        this.addRenderableWidget(new TextWidget(x, y - 17, font.width(label), 17, label));
        InputBoxWidget input = this.addRenderableWidget(InputBoxWidget.create()
                .setX(x)
                .setY(y)
                .setWidth(INPUT_WIDTH)
                .setHeight(INPUT_HEIGHT)
                .setEnabled(true)
                .setPlaceholder(Component.empty())
                .setValidator(MarkerId::parse)
                .build());
        input.setValue(value);
        return input;
    }

    /**
     * Builds a required time input and its label.
     *
     * @param x     input x coordinate
     * @param y     input y coordinate
     * @param label label text
     * @return configured time input
     */
    private InputBoxWidget buildTimeInput(int x, int y, Component label) {
        this.addRenderableWidget(new TextWidget(x, y - 17, font.width(label), 17, label));
        return this.addRenderableWidget(InputBoxWidget.create()
                .setX(x)
                .setY(y)
                .setWidth(INPUT_WIDTH)
                .setHeight(INPUT_HEIGHT)
                .setEnabled(true)
                .setPlaceholder(Component.translatable("ardapaths.client.marker.configuration.screens.date_time_placeholder"))
                .setValidator(this::validateRequiredTime)
                .build());
    }

    /**
     * Creates a live previous-time supplier for the marker ID typed in an input.
     *
     * @param markerInput marker ID input that anchors the previous-time lookup
     * @return supplier for the current previous configured time
     */
    private Supplier<Long> suggestionFor(InputBoxWidget markerInput) {
        return () -> {
            try {
                return previousTimeLookup.apply(BlockPos.of(MarkerId.parse(markerInput.getValue())));
            } catch (TextValidationError ignored) {
                return null;
            }
        };
    }

    /**
     * Updates popup helpers that need per-tick focus state.
     */
    @Override
    public void tick() {
        super.tick();
        if (startTimeSuggestion != null) {
            startTimeSuggestion.tick();
        }
        if (endTimeSuggestion != null) {
            endTimeSuggestion.tick();
        }
    }

    /**
     * Validates a required time-of-day value.
     *
     * @param text input text
     * @throws TextValidationError when the value is blank or malformed
     */
    private void validateRequiredTime(String text) throws TextValidationError {
        long parsed = ShireReckoningCalendar.parse(text);
        if (parsed == TimeOfDay.UNSET) {
            throw new TextValidationError(Component.translatable("ardapaths.client.marker.configuration.screens.time_interpolation.time_required").getString());
        }
    }

    /**
     * Validates fields, sends endpoint data to the callback, and closes the popup.
     */
    private void confirm() {
        boolean valid = startMarkerInput.validateText();
        valid &= endMarkerInput.validateText();
        valid &= startTimeInput.validateText();
        valid &= endTimeInput.validateText();
        if (!valid) return;

        try {
            Endpoints endpoints = new Endpoints(
                    MarkerId.parse(startMarkerInput.getValue()),
                    MarkerId.parse(endMarkerInput.getValue()),
                    ShireReckoningCalendar.parse(startTimeInput.getValue()),
                    ShireReckoningCalendar.parse(endTimeInput.getValue())
            );
            onClose();
            onConfirm.accept(endpoints);
        } catch (TextValidationError ignored) {
        }
    }

    /**
     * Returns to the marker editor.
     */
    @Override
    public void onClose() {
        if (minecraft == null) return;
        minecraft.setScreen(parentScreen);
    }

    /**
     * Renders the modal background and contents.
     *
     * @param context draw context
     * @param mouseX  current mouse x coordinate
     * @param mouseY  current mouse y coordinate
     * @param delta   partial tick delta
     */
    @Override
    public void render(GuiGraphics context, int mouseX, int mouseY, float delta) {
        this.renderModBackground(context);
        context.drawCenteredString(this.font, this.title, this.width / 2, this.height / 2 - 65, 0xFFFFFF);
        super.render(context, mouseX, mouseY, delta);
    }

    /**
     * Validated interpolation endpoint values.
     *
     * @param startPacked packed start marker position
     * @param endPacked   packed end marker position
     * @param startTime   start time in absolute ticks
     * @param endTime     end time in absolute ticks
     */
    public record Endpoints(long startPacked, long endPacked, long startTime, long endTime) {
    }
}
