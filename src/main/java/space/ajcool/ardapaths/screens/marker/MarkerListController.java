package space.ajcool.ardapaths.screens.marker;

import lombok.extern.slf4j.Slf4j;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import space.ajcool.ardapaths.ArdaPathsClient;
import space.ajcool.ardapaths.core.Client;
import space.ajcool.ardapaths.core.data.ChapterMarkerEntry;
import space.ajcool.ardapaths.core.data.ChapterMarkersStatus;
import space.ajcool.ardapaths.core.data.config.shared.ChapterData;
import space.ajcool.ardapaths.core.data.config.shared.PathData;
import space.ajcool.ardapaths.core.networking.PacketRegistry;
import space.ajcool.ardapaths.core.networking.packets.client.ChapterPathMarkersResponsePacket;
import space.ajcool.ardapaths.core.networking.packets.server.ChapterPathMarkersPacket;
import space.ajcool.ardapaths.mc.blocks.entities.PathMarkerBlockEntity;
import space.ajcool.ardapaths.screens.widgets.ContextMenuWidget;
import space.ajcool.ardapaths.screens.widgets.MarkerListEntry;
import space.ajcool.ardapaths.screens.widgets.MarkerListPanelWidget;

import java.util.*;
import java.util.function.BiConsumer;

/**
 * Controller for the marker editor navigation list and its local/server row state.
 */
@Slf4j(topic = "ardapaths")
public class MarkerListController {

    /** Time after which a chapter marker request is treated as lost. */
    private static final long REQUEST_TIMEOUT_MS = 10_000L;

    /** Marker block entity being edited. */
    private final PathMarkerBlockEntity marker;

    /** Hook used to add controller-owned widgets to the screen. */
    private final WidgetAdder addWidget;

    /** Hook used to remove controller-owned widgets from the screen. */
    private final WidgetRemover removeWidget;

    /** Callback that opens another marker editor with a preserved selection. */
    private final BiConsumer<BlockPos, Collection<BlockPos>> openMarker;

    /** Callback that teleports the player to a marker. */
    private final BiConsumer<BlockPos, String> teleport;

    /** Callback that confirms a bulk clear action. */
    private final BiConsumer<Boolean, Boolean> confirmBulkClear;

    /** Callback that confirms unlinking selected markers from the default chapter. */
    private final Runnable confirmBulkUnlinkDefault;

    /** Callback that opens the time interpolation popup. */
    private final Runnable openInterpolation;

    /** Callback invoked after fresh server chapter rows have been applied. */
    private final Runnable onServerRowsUpdated;

    /** Currently selected path ID for marker rows. */
    private String pathId;

    /** Currently selected chapter ID for marker rows. */
    private String chapterId;

    /** Left-hand marker navigation panel. */
    private MarkerListPanelWidget markerListPanel;

    /** Last visible marker signature used to avoid rebuilding the list every tick. */
    private long lastMarkerListSignature;

    /** Marker rows returned by the server for the selected chapter. */
    private List<ChapterMarkerEntry> serverMarkers = List.of();

    /** Whether the marker navigation column is using server-provided chapter rows. */
    private boolean serverListActive;

    /** Whether the marker navigation column has completed its first build for this screen. */
    private boolean markerListInitialised;

    /** Last status returned by the server marker-list request. */
    private ChapterMarkersStatus markerStatus = ChapterMarkersStatus.INVALID_DATA;

    /** Token of the active server marker-list request, or zero when none is active. */
    private int inFlightRequestToken;

    /** Token to assign to the next server marker-list request. */
    private int nextRequestToken;

    /** Wall-clock time at which the active server marker-list request was sent. */
    private long inFlightSinceMs;

    /** Whether another refresh was requested while a server request was active. */
    private boolean refreshQueued;

    /** Whether the latest server marker-list request timed out and is being retried. */
    private boolean timedOut;

    /** Whether this controller has sent a valid server marker-list request. */
    private boolean chapterMarkersRequestSent;

    /** Scroll amount to apply to the next rebuilt marker navigation column. */
    private Double pendingMarkerListScrollAmount;

    /** Marker positions selected in the visible list order for bulk operations. */
    private List<BlockPos> selectedMarkers;

    /** Anchor marker used when Shift-click extends a list range. */
    private BlockPos selectionAnchor;

    /** Open context menu for marker-list operations. */
    private ContextMenuWidget contextMenu;

    /**
     * Creates a marker-list controller for one marker editor screen.
     *
     * @param marker            marker block entity being edited
     * @param pathId            selected path ID
     * @param chapterId         selected chapter ID
     * @param initialSelection  initially selected marker rows
     * @param addWidget         hook used to add widgets to the screen
     * @param removeWidget      hook used to remove widgets from the screen
     * @param openMarker        callback that opens a marker for editing
     * @param teleport          callback that teleports to a marker
     * @param confirmBulkClear  callback that confirms a bulk clear action
     * @param confirmBulkUnlinkDefault callback that confirms a default-chapter unlink action
     * @param openInterpolation callback that opens time interpolation
     * @param onServerRowsUpdated callback invoked after fresh server rows are applied
     */
    public MarkerListController(PathMarkerBlockEntity marker, String pathId, String chapterId, Collection<BlockPos> initialSelection,
                                WidgetAdder addWidget, WidgetRemover removeWidget,
                                BiConsumer<BlockPos, Collection<BlockPos>> openMarker,
                                BiConsumer<BlockPos, String> teleport,
                                BiConsumer<Boolean, Boolean> confirmBulkClear,
                                Runnable confirmBulkUnlinkDefault,
                                Runnable openInterpolation,
                                Runnable onServerRowsUpdated) {
        this.marker = marker;
        this.pathId = pathId;
        this.chapterId = chapterId;
        this.addWidget = addWidget;
        this.removeWidget = removeWidget;
        this.openMarker = openMarker;
        this.teleport = teleport;
        this.confirmBulkClear = confirmBulkClear;
        this.confirmBulkUnlinkDefault = confirmBulkUnlinkDefault;
        this.openInterpolation = openInterpolation;
        this.onServerRowsUpdated = onServerRowsUpdated;
        selectedMarkers = initialSelection == null || initialSelection.isEmpty()
                ? new ArrayList<>(List.of(marker.getBlockPos().immutable()))
                : new ArrayList<>(initialSelection.stream().map(BlockPos::immutable).toList());
        selectionAnchor = marker.getBlockPos().immutable();
    }

    /**
     * Updates the selected path/chapter and clears server row state.
     *
     * @param pathId    selected path ID
     * @param chapterId selected chapter ID
     */
    public void resetChapter(String pathId, String chapterId) {
        this.pathId = pathId;
        this.chapterId = chapterId;
        serverMarkers = List.of();
        serverListActive = false;
        markerStatus = ChapterMarkersStatus.INVALID_DATA;
        timedOut = false;
        chapterMarkersRequestSent = false;
        markerListInitialised = false;
        pendingMarkerListScrollAmount = null;
    }

    /**
     * Updates the selected path/chapter without clearing existing seeded row state.
     *
     * @param pathId    selected path ID
     * @param chapterId selected chapter ID
     */
    public void setChapter(String pathId, String chapterId) {
        this.pathId = pathId;
        this.chapterId = chapterId;
    }

    /**
     * Builds the marker navigation column when the window is wide enough.
     *
     * @param layout coordinates for the current marker editor screen
     */
    public void build(MarkerEditLayout layout) {
        double restoredScrollAmount = pendingMarkerListScrollAmount != null
                ? pendingMarkerListScrollAmount
                : markerListPanel != null ? markerListPanel.getScrollAmount() : 0.0;
        boolean restoreScroll = markerListInitialised || pendingMarkerListScrollAmount != null;
        boolean scrollToSelected = !markerListInitialised;
        markerListPanel = null;
        lastMarkerListSignature = 0L;

        if (!layout.hasMarkerListRoom()) return;

        markerListPanel = addWidget.add(MarkerListPanelWidget.create()
                .setX(layout.markerListLeft())
                .setY(layout.top())
                .setScreenHeight(layout.screenHeight())
                .setListBottom(layout.footerY() + MarkerEditLayout.CONTROL_HEIGHT)
                .setDividerX(layout.markerListDividerX())
                .setDividerHeight(MarkerEditLayout.TOTAL_HEIGHT)
                .setOnSelect(this::selectMarker)
                .setOnTeleport(teleport)
                .setOnRangeSelect(this::selectMarkerRange)
                .setOnContextMenu(this::openMarkerContextMenu)
                .setOnFiltersChanged(() -> refresh(true))
                .build());
        markerListPanel.setServerListActive(serverListActive);
        refresh(scrollToSelected);
        if (restoreScroll) {
            markerListPanel.setScrollAmount(restoredScrollAmount);
        }
        pendingMarkerListScrollAmount = null;
        markerListInitialised = true;
        requestChapterMarkers();
    }

    /**
     * Checks for request timeouts and local marker-list signature changes, refreshing visible rows when needed.
     */
    public void tickSignature() {
        if (inFlightRequestToken != 0 && System.currentTimeMillis() - inFlightSinceMs >= REQUEST_TIMEOUT_MS) {
            int timedOutToken = inFlightRequestToken;
            inFlightRequestToken = 0;
            inFlightSinceMs = 0L;
            refreshQueued = false;
            timedOut = true;
            log.warn("Chapter marker list request {} timed out for path '{}' chapter '{}'; retrying",
                    timedOutToken, pathId, chapterId);
            refresh(false);
            requestChapterMarkers();
        }

        if (markerListPanel != null && !serverListActive) {
            long signature = currentMarkerListSignature();
            if (signature != lastMarkerListSignature) {
                refresh(false);
            }
        }
    }

    /**
     * Builds the extracted marker-list signature for the current selected chapter.
     *
     * @return current marker-list signature
     */
    private long currentMarkerListSignature() {
        long filterSignature = markerListPanel == null ? 0L : markerListPanel.filterSignature();
        return ChapterMarkerChain.signature(marker, pathId, chapterId, filterSignature);
    }

    /**
     * Rebuilds the marker list from current local or server rows.
     *
     * @param scrollToSelected whether to center the edited marker row
     */
    public void refresh(boolean scrollToSelected) {
        if (markerListPanel == null) return;

        List<MarkerListPanelWidget.MarkerRow> rows = serverListActive
                ? currentServerMarkerRows()
                : currentLocalMarkerRows();
        Optional<MarkerListPanelWidget.MarkerRow> notice = statusNotice();
        if (notice.isPresent()) {
            rows = new ArrayList<>(rows);
            rows.add(0, notice.get());
        }
        markerListPanel.setRows(rows, scrollToSelected);
        trimSelectionToDisplayedMarkers();
        lastMarkerListSignature = serverListActive ? 0L : currentMarkerListSignature();
    }

    /**
     * Builds visible entries from the server-provided chapter marker list.
     *
     * @return visible server marker rows
     */
    private List<MarkerListPanelWidget.MarkerRow> currentServerMarkerRows() {
        return serverMarkers.stream()
                .map(this::serverMarkerRow)
                .toList();
    }

    /**
     * Builds visible entries from currently loaded local markers.
     *
     * @return visible local marker rows
     */
    private List<MarkerListPanelWidget.MarkerRow> currentLocalMarkerRows() {
        return ChapterMarkerChain.orderedLocalMarkers(marker, pathId, chapterId).stream()
                .map(this::localMarkerRow)
                .toList();
    }

    /**
     * Removes selected positions that are no longer visible in the current marker list.
     */
    private void trimSelectionToDisplayedMarkers() {
        Set<BlockPos> visible = new HashSet<>(visibleMarkerPositions());
        selectedMarkers = new ArrayList<>(selectedMarkers.stream()
                .filter(visible::contains)
                .toList());
    }

    /**
     * Converts one server marker row into panel row data.
     *
     * @param entry server marker row
     * @return marker row data
     */
    private MarkerListPanelWidget.MarkerRow serverMarkerRow(ChapterMarkerEntry entry) {
        if (entry.chainBreak()) {
            return entry.dimensionBreak()
                    ? MarkerListPanelWidget.MarkerRow.dimensionBreak(entry.dimensionId())
                    : MarkerListPanelWidget.MarkerRow.chainBreak();
        }

        BlockPos pos = BlockPos.of(entry.packedPos());
        boolean editable = Objects.equals(entry.dimensionId(), currentDimensionId());
        return new MarkerListPanelWidget.MarkerRow(
                pos,
                entry.dimensionId(),
                entry.timeOfDay(),
                entry.weather(),
                entry.proximityMessage(),
                entry.hasMiscData(),
                editable && pos.equals(marker.getBlockPos()),
                editable && selectedMarkers.contains(pos),
                editable
        );
    }

    /**
     * Converts one local marker into panel row data.
     *
     * @param rowMarker marker block entity to represent
     * @return marker row data
     */
    private MarkerListPanelWidget.MarkerRow localMarkerRow(PathMarkerBlockEntity rowMarker) {
        PathMarkerBlockEntity.ChapterNbtData data = ChapterMarkerChain.selectedChapterData(rowMarker, pathId, chapterId);
        return new MarkerListPanelWidget.MarkerRow(
                rowMarker.getBlockPos().immutable(),
                currentDimensionId(),
                data.getEffectiveTime(),
                data.getWeather(),
                data.getProximityMessage(),
                data.hasMiscData(),
                rowMarker.getBlockPos().equals(marker.getBlockPos()),
                selectedMarkers.contains(rowMarker.getBlockPos()),
                true
        );
    }

    /**
     * Returns the current client world dimension identifier.
     *
     * @return current dimension identifier, or blank when no level is active
     */
    @SuppressWarnings("resource")
    private String currentDimensionId() {
        var level = Client.mc().level;
        return level == null ? "" : level.dimension().location().toString();
    }

    /**
     * Returns visible marker positions in list order.
     *
     * @return ordered visible marker positions
     */
    private List<BlockPos> visibleMarkerPositions() {
        return markerListPanel == null ? List.of() : markerListPanel.getVisiblePositions();
    }

    /**
     * Lets an open context menu consume a mouse click before the screen handles it.
     *
     * @param mouseX mouse x coordinate
     * @param mouseY mouse y coordinate
     * @param button clicked mouse button
     * @return true when the click is consumed by context-menu handling
     */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (contextMenu != null) {
            if (contextMenu.mouseClicked(mouseX, mouseY, button)) {
                return true;
            }
            closeContextMenu();
            return true;
        }

        return false;
    }

    /**
     * Closes any open context menu.
     *
     * @return true when a menu was closed
     */
    public boolean closeContextMenu() {
        if (contextMenu != null) {
            removeWidget.remove(contextMenu);
            contextMenu = null;
            return true;
        }

        return false;
    }

    /**
     * Selects a single marker row and opens that marker.
     *
     * @param pos marker position to select
     */
    public void selectMarker(BlockPos pos) {
        selectedMarkers = new ArrayList<>(List.of(pos.immutable()));
        selectionAnchor = pos.immutable();
        openMarker.accept(pos, selectedMarkers);
    }

    /**
     * Selects marker rows without changing the edited marker.
     *
     * @param selection marker positions selected in list order
     */
    public void setSelectedMarkers(Collection<BlockPos> selection) {
        selectedMarkers = new ArrayList<>(selection.stream().map(BlockPos::immutable).toList());
    }

    /**
     * Returns a copy of marker positions selected in visible list order.
     *
     * @return selected marker positions
     */
    public List<BlockPos> selectedMarkers() {
        return List.copyOf(selectedMarkers);
    }

    /**
     * Seeds chapter marker list state before a newly opened editor screen initializes.
     *
     * @param markers      chapter marker rows already known by the previous screen
     * @param active       whether those rows are server-provided chapter rows
     * @param scrollAmount marker list scroll amount to preserve
     */
    public void seedChapterMarkers(List<ChapterMarkerEntry> markers, boolean active, double scrollAmount) {
        serverMarkers = List.copyOf(markers);
        serverListActive = active;
        markerListInitialised = true;
        pendingMarkerListScrollAmount = scrollAmount;
    }

    /**
     * Returns the current marker list scroll amount when the panel is mounted.
     *
     * @return current scroll amount, or zero when the marker list is unavailable
     */
    public double currentMarkerListScrollAmount() {
        return markerListPanel == null ? 0.0 : markerListPanel.getScrollAmount();
    }

    /**
     * Returns the current server-provided marker rows.
     *
     * @return server marker rows
     */
    public List<ChapterMarkerEntry> serverMarkers() {
        return List.copyOf(serverMarkers);
    }

    /**
     * Checks whether server-provided marker rows are active.
     *
     * @return true when the controller is showing server rows
     */
    public boolean serverListActive() {
        return serverListActive;
    }

    /**
     * Finds a server-provided marker row in the current client dimension.
     *
     * @param pos marker position to find
     * @return matching marker row while the server list is active
     */
    public Optional<ChapterMarkerEntry> serverRowFor(BlockPos pos) {
        if (!serverListActive) return Optional.empty();

        long packedPos = pos.asLong();
        String dimensionId = currentDimensionId();
        return serverMarkers.stream()
                .filter(entry -> !entry.chainBreak())
                .filter(entry -> entry.packedPos() == packedPos)
                .filter(entry -> Objects.equals(entry.dimensionId(), dimensionId))
                .findFirst();
    }

    /**
     * Updates the active server-provided row with freshly saved marker data.
     */
    public void patchSavedServerRow() {
        if (!serverListActive) return;

        long packedMarkerPos = marker.getBlockPos().asLong();
        PathMarkerBlockEntity.ChapterNbtData data = marker.getChapterData(pathId, chapterId, false);
        PathMarkerBlockEntity.ChapterNbtData rowData = data != null
                ? data
                : PathMarkerBlockEntity.ChapterNbtData.empty(chapterId);

        serverMarkers = serverMarkers.stream()
                .map(entry -> entry.chainBreak() || entry.packedPos() != packedMarkerPos || !Objects.equals(entry.dimensionId(), currentDimensionId())
                        ? entry
                        : ChapterMarkerEntry.marker(packedMarkerPos, currentDimensionId(), rowData))
                .toList();
    }

    /**
     * Requests the selected chapter's full marker chain from the server.
     */
    @SuppressWarnings("resource")
    public void requestChapterMarkers() {
        if (pathId == null || chapterId == null || pathId.isEmpty() || chapterId.isEmpty()) {
            useLocalMarkerList();
            return;
        }

        long now = System.currentTimeMillis();
        if (inFlightRequestToken != 0 && now - inFlightSinceMs < REQUEST_TIMEOUT_MS) {
            refreshQueued = true;
            return;
        }
        if (inFlightRequestToken != 0) {
            int timedOutToken = inFlightRequestToken;
            inFlightRequestToken = 0;
            inFlightSinceMs = 0L;
            refreshQueued = false;
            timedOut = true;
            log.warn("Chapter marker list request {} timed out for path '{}' chapter '{}'; retrying",
                    timedOutToken, pathId, chapterId);
            refresh(false);
        }

        Minecraft minecraft = Client.mc();
        String requestedPathId = pathId;
        String requestedChapterId = chapterId;
        int requestToken = ++nextRequestToken;
        if (requestToken == 0) {
            requestToken = ++nextRequestToken;
        }
        inFlightRequestToken = requestToken;
        inFlightSinceMs = now;
        chapterMarkersRequestSent = true;
        int capturedRequestToken = requestToken;
        PacketRegistry.CHAPTER_PATH_MARKERS.send(
                new ChapterPathMarkersPacket(requestedPathId, requestedChapterId, marker.getBlockPos().asLong()),
                response -> minecraft.execute(() -> onChapterMarkersResponse(
                        capturedRequestToken, requestedPathId, requestedChapterId, response))
        );
    }

    /**
     * Applies the server response for a chapter marker list request.
     *
     * @param requestToken       request token captured when the request was sent
     * @param requestedPathId    path ID captured when the request was sent
     * @param requestedChapterId chapter ID captured when the request was sent
     * @param response           server response packet
     */
    private void onChapterMarkersResponse(int requestToken, String requestedPathId, String requestedChapterId,
                                          ChapterPathMarkersResponsePacket response) {
        if (requestToken != inFlightRequestToken) {
            log.debug("Ignoring stale chapter marker list response {} for path '{}' chapter '{}'",
                    requestToken, requestedPathId, requestedChapterId);
            return;
        }

        inFlightRequestToken = 0;
        inFlightSinceMs = 0L;
        boolean requestRefreshAgain = refreshQueued;
        refreshQueued = false;
        timedOut = false;
        if (!Objects.equals(requestedPathId, pathId) || !Objects.equals(requestedChapterId, chapterId)) {
            requestChapterMarkers();
            return;
        }

        if (response.status() == ChapterMarkersStatus.INVALID_DATA
                || response.status() == ChapterMarkersStatus.UNAUTHORIZED) {
            log.warn("Chapter marker list request for path '{}' chapter '{}' returned {}",
                    requestedPathId, requestedChapterId, response.status());
        } else {
            log.debug("Chapter marker list request for path '{}' chapter '{}' returned {}",
                    requestedPathId, requestedChapterId, response.status());
        }

        List<ChapterMarkerEntry> incomingMarkers = List.copyOf(response.markers());
        boolean incomingServerListActive = (response.status() == ChapterMarkersStatus.OK
                || response.status() == ChapterMarkersStatus.OK_WITH_BREAK)
                && !incomingMarkers.isEmpty();
        boolean statusChanged = response.status() != markerStatus;
        boolean alreadyShowingServerRows = markerListInitialised && serverListActive;
        markerStatus = response.status();
        boolean rowsChanged = !incomingMarkers.equals(serverMarkers)
                || incomingServerListActive != serverListActive
                || statusChanged;
        if (rowsChanged) {
            serverMarkers = incomingMarkers;
            serverListActive = incomingServerListActive;
            if (markerListPanel != null) markerListPanel.setServerListActive(serverListActive);
            refresh(!alreadyShowingServerRows);
        }

        if (incomingServerListActive) {
            onServerRowsUpdated.run();
        }
        if (requestRefreshAgain) {
            requestChapterMarkers();
        }
    }

    /**
     * Falls back to the local loaded-marker list.
     */
    private void useLocalMarkerList() {
        serverMarkers = List.of();
        serverListActive = false;
        markerStatus = ChapterMarkersStatus.INVALID_DATA;
        timedOut = false;
        if (markerListPanel != null) markerListPanel.setServerListActive(false);
        refresh(true);
    }

    /**
     * Creates the current server-status notice row, when one should be shown.
     *
     * @return notice row data, or empty when no notice is needed
     */
    private Optional<MarkerListPanelWidget.MarkerRow> statusNotice() {
        if (timedOut) {
            return Optional.of(MarkerListPanelWidget.MarkerRow.notice(Component.translatable(
                    "ardapaths.client.marker.configuration.screens.chapter_markers.timeout")));
        }

        if (chapterMarkersRequestSent && markerStatus == ChapterMarkersStatus.INVALID_DATA) {
            return Optional.of(MarkerListPanelWidget.MarkerRow.notice(Component.translatable(
                    "ardapaths.client.marker.configuration.screens.chapter_markers.unavailable")));
        }

        if (markerStatus == ChapterMarkersStatus.UNAUTHORIZED) {
            return Optional.of(MarkerListPanelWidget.MarkerRow.notice(Component.translatable(
                    "ardapaths.client.marker.configuration.screens.chapter_markers.unauthorized")));
        }

        if (markerStatus == ChapterMarkersStatus.NO_CHAPTER_START) {
            return Optional.of(MarkerListPanelWidget.MarkerRow.notice(Component.translatable(
                    "ardapaths.client.marker.configuration.screens.chapter_markers.missing_chapter_start")));
        }

        if (markerStatus == ChapterMarkersStatus.UNRESOLVABLE_CHAPTER_START) {
            return Optional.of(MarkerListPanelWidget.MarkerRow.notice(
                    Component.translatable("ardapaths.client.marker.configuration.screens.chapter_markers.unresolvable_chapter_start"),
                    List.of(Component.translatable(
                            "ardapaths.client.marker.configuration.screens.chapter_markers.unresolvable_chapter_start_tooltip",
                            chapterWarp()))
            ));
        }

        return Optional.empty();
    }

    /**
     * Reads the selected chapter's warp from the client mirror for tooltip display.
     *
     * @return configured warp name, or an empty string
     */
    private String chapterWarp() {
        PathData path = ArdaPathsClient.CONFIG.getPath(pathId);
        ChapterData chapter = path == null ? null : path.getChapter(chapterId);
        return chapter == null ? "" : chapter.getWarp();
    }

    /**
     * Selects a contiguous visible range without changing the edited marker.
     *
     * @param pos marker position where the range ends
     */
    private void selectMarkerRange(BlockPos pos) {
        List<BlockPos> positions = visibleMarkerPositions();
        int clickedIndex = positions.indexOf(pos);
        int anchorIndex = selectionAnchor == null ? -1 : positions.indexOf(selectionAnchor);
        if (clickedIndex < 0) return;
        if (anchorIndex < 0) {
            anchorIndex = positions.indexOf(marker.getBlockPos());
        }
        if (anchorIndex < 0) {
            anchorIndex = clickedIndex;
        }

        int from = Math.min(anchorIndex, clickedIndex);
        int to = Math.max(anchorIndex, clickedIndex);
        selectedMarkers = new ArrayList<>(positions.subList(from, to + 1));
        refresh(false);
    }

    /**
     * Opens the marker-list context menu at the requested cursor position.
     *
     * @param pos    clicked marker position
     * @param anchor cursor coordinates for menu placement
     */
    @SuppressWarnings("resource")
    private void openMarkerContextMenu(BlockPos pos, MarkerListEntry.ContextMenuAnchor anchor) {
        if (!selectedMarkers.contains(pos)) {
            selectedMarkers = new ArrayList<>(List.of(pos.immutable()));
            selectionAnchor = pos.immutable();
            refresh(false);
        }

        closeContextMenu();
        boolean hasSelection = !selectedMarkers.isEmpty();
        boolean canInterpolate = selectedMarkers.size() > 1;
        List<ContextMenuWidget.Item> items = List.of(
                new ContextMenuWidget.Item(
                        Component.translatable("ardapaths.client.marker.configuration.screens.marker_list.clear_time"),
                        Component.translatable("ardapaths.client.marker.configuration.screens.marker_list.clear_time.tooltip"),
                        hasSelection,
                        () -> confirmBulkClear.accept(true, false)
                ),
                new ContextMenuWidget.Item(
                        Component.translatable("ardapaths.client.marker.configuration.screens.marker_list.clear_weather"),
                        Component.translatable("ardapaths.client.marker.configuration.screens.marker_list.clear_weather.tooltip"),
                        hasSelection,
                        () -> confirmBulkClear.accept(false, true)
                ),
                new ContextMenuWidget.Item(
                        Component.translatable("ardapaths.client.marker.configuration.screens.marker_list.unlink_default"),
                        Component.translatable("ardapaths.client.marker.configuration.screens.marker_list.unlink_default.tooltip"),
                        hasSelection,
                        confirmBulkUnlinkDefault
                ),
                new ContextMenuWidget.Item(
                        Component.translatable("ardapaths.client.marker.configuration.screens.marker_list.interpolate_time"),
                        Component.translatable("ardapaths.client.marker.configuration.screens.marker_list.interpolate_time.tooltip"),
                        canInterpolate,
                        openInterpolation
                )
        );

        ContextMenuWidget menu = ContextMenuWidget.create()
                .setX((int) anchor.mouseX())
                .setY((int) anchor.mouseY())
                .setItems(items)
                .build();
        int menuX = Math.max(0, Math.min((int) anchor.mouseX(), Client.mc().getWindow().getGuiScaledWidth() - menu.getWidth()));
        int menuY = Math.max(0, Math.min((int) anchor.mouseY(), Client.mc().getWindow().getGuiScaledHeight() - menu.getHeight()));
        menu.setX(menuX);
        menu.setY(menuY);
        contextMenu = addWidget.add(menu);
    }

    /**
     * Hook for adding a widget to the owning screen.
     */
    @FunctionalInterface
    public interface WidgetAdder {

        /**
         * Adds a widget to the owning screen.
         *
         * @param widget widget to add
         * @param <T>    widget type accepted by Minecraft's screen widget list
         * @return the added widget
         */
        <T extends GuiEventListener & Renderable & NarratableEntry> T add(T widget);
    }

    /**
     * Hook for removing a widget from the owning screen.
     */
    @FunctionalInterface
    public interface WidgetRemover {

        /**
         * Removes a widget from the owning screen.
         *
         * @param widget widget to remove
         */
        void remove(GuiEventListener widget);
    }
}
