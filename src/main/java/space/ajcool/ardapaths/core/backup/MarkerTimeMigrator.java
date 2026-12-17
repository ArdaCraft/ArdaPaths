package space.ajcool.ardapaths.core.backup;

import lombok.extern.slf4j.Slf4j;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;
import space.ajcool.ardapaths.core.backup.progress.ProgressReporter;
import space.ajcool.ardapaths.core.data.ShireReckoningCalendar;
import space.ajcool.ardapaths.core.markers.MarkerResolver;
import space.ajcool.ardapaths.mc.blocks.entities.PathMarkerBlockEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Audits and migrates the calendar used by marker times across the whole save.
 *
 * <p>Shire Reckoning ({@code shire_reckoning_time_of_day}) is the default marker time; Gregorian
 * ({@code time_of_day}) is the legacy fallback. The audit counts both; the update adds a Shire Reckoning time, converted
 * with {@link ShireReckoningCalendar#fromGregorianTicks(long)}, to every chapter entry that only has a Gregorian time.
 * Entries without a time and the legacy Gregorian values themselves are left untouched.</p>
 */
@Slf4j(topic = "ardapaths")
public class MarkerTimeMigrator {
    /**
     * Region-file scanner used to find every saved path marker.
     */
    private final MarkerScanner markerScanner;

    /**
     * Creates a migrator backed by this Minecraft version's chunk storage access.
     */
    public MarkerTimeMigrator() {
        this(new MarkerScanner(new Minecraft261ChunkStorageAccess()));
    }

    /**
     * Creates a migrator with an explicit scanner.
     *
     * @param markerScanner scanner used to find saved path markers
     */
    MarkerTimeMigrator(MarkerScanner markerScanner) {
        this.markerScanner = markerScanner;
    }

    /**
     * Saves the worlds, scans every saved marker, and counts marker times by calendar.
     *
     * @param server   running server whose save is scanned
     * @param reporter progress reporter for scan phases
     * @param gate     gate for server-thread-only work
     * @return marker time counts
     */
    public TimeAudit audit(MinecraftServer server, ProgressReporter reporter, BackupJobRunner.ServerGate gate) {
        MarkerScanner.ScanResult scan = saveAndScan(server, reporter, gate);
        return TimeAudit.of(scan);
    }

    /**
     * Adds Shire Reckoning times to every chapter entry that only has a legacy Gregorian time.
     *
     * @param server   running server whose markers are updated
     * @param reporter progress reporter for scan and update phases
     * @param gate     gate for server-thread-only work
     * @return number of markers and entries updated
     */
    public TimeUpdateResult update(MinecraftServer server, ProgressReporter reporter, BackupJobRunner.ServerGate gate) {
        MarkerScanner.ScanResult scan = saveAndScan(server, reporter, gate);
        List<ScannedMarkerData> pending = scan.markers().stream()
                .filter(marker -> countPendingEntries(marker.pathData()) > 0)
                .toList();

        reporter.phase("updating");
        Map<String, MarkerResolver> resolvers = new HashMap<>();
        int markersUpdated = 0;
        int entriesUpdated = 0;
        int markersMissing = 0;

        for (int batchStart = 0; batchStart < pending.size(); ) {
            int batchEnd = MarkerBatching.findChunkBoundedBatchEnd(
                    pending,
                    batchStart,
                    ScannedMarkerData::dimensionId,
                    marker -> ChunkPos.containing(marker.position()).pack()
            );
            List<ScannedMarkerData> batch = pending.subList(batchStart, batchEnd);
            BatchResult result = gate.call(() -> updateBatch(server, resolvers, batch));
            markersUpdated += result.markersUpdated();
            entriesUpdated += result.entriesUpdated();
            markersMissing += result.markersMissing();
            batchStart = batchEnd;
            reporter.advance(batchStart, pending.size());
            MarkerBatching.paceBetweenBatches(batchStart, pending.size());
        }

        return new TimeUpdateResult(markersUpdated, entriesUpdated, markersMissing, scan.skippedDimensions());
    }

    /**
     * Flushes pending world changes to disk and scans the saved region files for markers.
     *
     * @param server   running server whose save is scanned
     * @param reporter progress reporter for scan phases
     * @param gate     gate for server-thread-only work
     * @return scanned markers
     */
    private MarkerScanner.ScanResult saveAndScan(MinecraftServer server, ProgressReporter reporter, BackupJobRunner.ServerGate gate) {
        reporter.phase("saving");
        gate.run(() -> server.saveEverything(true, true, true));
        return markerScanner.scan(server, reporter, gate);
    }

    /**
     * Updates one chunk-bounded batch of live markers on the server thread.
     *
     * @param server    running server
     * @param resolvers per-dimension marker resolvers reused across batches
     * @param batch     scanned markers with pending entries
     * @return batch counts
     */
    private BatchResult updateBatch(MinecraftServer server, Map<String, MarkerResolver> resolvers, List<ScannedMarkerData> batch) {
        int markersUpdated = 0;
        int entriesUpdated = 0;
        int markersMissing = 0;

        for (ScannedMarkerData scanned : batch) {
            MarkerResolver resolver = resolvers.computeIfAbsent(scanned.dimensionId(), dimensionId -> {
                ServerLevel level = findLevel(server, dimensionId);
                return level == null ? null : new MarkerResolver(level, dimensionId);
            });
            Optional<MarkerResolver.ResolvedMarker> marker = resolver == null ? Optional.empty() : resolver.resolve(scanned.position());

            if (marker.isEmpty()) {
                markersMissing++;
                log.warn("[ArdaPaths] Marker {} in {} disappeared before its time could be updated", scanned.position(), scanned.dimensionId());
                continue;
            }

            PathMarkerBlockEntity liveMarker = marker.get().liveMarker();
            int converted = migrateEntries(liveMarker.getPathData());
            if (converted > 0) {
                liveMarker.markUpdated();
                markersUpdated++;
                entriesUpdated += converted;
            }
        }

        return new BatchResult(markersUpdated, entriesUpdated, markersMissing);
    }

    /**
     * Adds a converted Shire Reckoning time to every entry that only has a legacy Gregorian time.
     *
     * @param pathData marker path data, keyed by path then chapter
     * @return number of entries converted
     */
    static int migrateEntries(Map<String, Map<String, PathMarkerBlockEntity.ChapterNbtData>> pathData) {
        int converted = 0;

        for (Map<String, PathMarkerBlockEntity.ChapterNbtData> chapters : pathData.values()) {
            for (PathMarkerBlockEntity.ChapterNbtData data : chapters.values()) {
                if (isPending(data)) {
                    data.setShireReckoningTimeOfDay(ShireReckoningCalendar.fromGregorianTicks(data.getTimeOfDay()));
                    converted++;
                }
            }
        }

        return converted;
    }

    /**
     * Counts entries that only have a legacy Gregorian time.
     *
     * @param pathData marker path data, keyed by path then chapter
     * @return number of entries awaiting conversion
     */
    static int countPendingEntries(Map<String, Map<String, PathMarkerBlockEntity.ChapterNbtData>> pathData) {
        int pending = 0;

        for (Map<String, PathMarkerBlockEntity.ChapterNbtData> chapters : pathData.values()) {
            for (PathMarkerBlockEntity.ChapterNbtData data : chapters.values()) {
                if (isPending(data)) {
                    pending++;
                }
            }
        }

        return pending;
    }

    /**
     * Checks whether an entry has a Gregorian time but no Shire Reckoning time.
     *
     * @param data chapter entry to inspect
     * @return true when the entry needs a converted Shire Reckoning time
     */
    private static boolean isPending(PathMarkerBlockEntity.ChapterNbtData data) {
        return data.hasGregorianTime() && !data.hasShireReckoningTime();
    }

    /**
     * Finds a loaded server level by dimension identifier.
     *
     * @param server      server containing levels
     * @param dimensionId dimension identifier
     * @return matching level, or null when unavailable
     */
    private static @Nullable ServerLevel findLevel(MinecraftServer server, String dimensionId) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().identifier().toString().equals(dimensionId)) {
                return level;
            }
        }

        return null;
    }

    /**
     * Marker time counts by stored calendar. Marker counts include a block when any of its path/chapter entries has
     * that kind of time; entry counts look at each path/chapter entry separately.
     *
     * @param markers           total path marker blocks, including blocks without path data
     * @param shireMarkers      blocks with at least one Shire Reckoning time
     * @param gregorianMarkers  blocks with at least one legacy Gregorian time
     * @param entries           total path/chapter entries
     * @param shireEntries      entries with a Shire Reckoning time
     * @param gregorianEntries  entries with a legacy Gregorian time
     * @param pendingEntries    entries with a Gregorian time but no Shire Reckoning time
     * @param skippedDimensions dimensions whose world data could not be read
     */
    public record TimeAudit(int markers, int shireMarkers, int gregorianMarkers, int entries, int shireEntries,
                            int gregorianEntries, int pendingEntries, List<String> skippedDimensions) {
        /**
         * Counts marker times in a scan result.
         *
         * @param scan scanned markers
         * @return marker time counts
         */
        static TimeAudit of(MarkerScanner.ScanResult scan) {
            int shireMarkers = 0;
            int gregorianMarkers = 0;
            int entries = 0;
            int shireEntries = 0;
            int gregorianEntries = 0;
            int pendingEntries = 0;

            for (ScannedMarkerData marker : scan.markers()) {
                boolean hasShire = false;
                boolean hasGregorian = false;

                for (Map<String, PathMarkerBlockEntity.ChapterNbtData> chapters : marker.pathData().values()) {
                    for (PathMarkerBlockEntity.ChapterNbtData data : chapters.values()) {
                        entries++;
                        if (data.hasShireReckoningTime()) {
                            shireEntries++;
                            hasShire = true;
                        }
                        if (data.hasGregorianTime()) {
                            gregorianEntries++;
                            hasGregorian = true;
                        }
                        if (isPending(data)) {
                            pendingEntries++;
                        }
                    }
                }

                if (hasShire) {
                    shireMarkers++;
                }
                if (hasGregorian) {
                    gregorianMarkers++;
                }
            }

            return new TimeAudit(
                    scan.markers().size() + scan.emptyMarkers().size(),
                    shireMarkers,
                    gregorianMarkers,
                    entries,
                    shireEntries,
                    gregorianEntries,
                    pendingEntries,
                    scan.skippedDimensions()
            );
        }

        /**
         * Formats the counts for command feedback.
         *
         * @return operator-facing summary
         */
        public String format() {
            String pending = pendingEntries == 0
                    ? " All timed entries have a Shire Reckoning time."
                    : " " + pendingEntries + " entries only have a Gregorian time; run /ardapaths time update to convert them.";

            return "ArdaPaths marker times: Shire Reckoning " + shireMarkers + "/" + markers + " markers (" + shireEntries + "/" + entries + " entries), "
                    + "Gregorian " + gregorianMarkers + "/" + markers + " markers (" + gregorianEntries + "/" + entries + " entries)."
                    + pending
                    + skippedDimensionsSuffix(skippedDimensions);
        }
    }

    /**
     * Outcome of a marker time update.
     *
     * @param markersUpdated    marker blocks that received at least one Shire Reckoning time
     * @param entriesUpdated    path/chapter entries that received a Shire Reckoning time
     * @param markersMissing    scanned markers that could no longer be resolved
     * @param skippedDimensions dimensions whose world data could not be read
     */
    public record TimeUpdateResult(int markersUpdated, int entriesUpdated, int markersMissing, List<String> skippedDimensions) {
        /**
         * Formats the outcome for command feedback.
         *
         * @return operator-facing summary
         */
        public String format() {
            String missing = markersMissing == 0 ? "" : " " + markersMissing + " markers disappeared during the update; see the server log.";
            return "ArdaPaths added Shire Reckoning times to " + entriesUpdated + " entries on " + markersUpdated + " markers."
                    + missing
                    + skippedDimensionsSuffix(skippedDimensions);
        }
    }

    /**
     * Counts for one server-thread update batch.
     *
     * @param markersUpdated marker blocks changed in the batch
     * @param entriesUpdated entries changed in the batch
     * @param markersMissing markers that could not be resolved
     */
    private record BatchResult(int markersUpdated, int entriesUpdated, int markersMissing) {
    }

    /**
     * Formats skipped-dimension feedback.
     *
     * @param skippedDimensions dimensions whose world data could not be read
     * @return empty string or skipped-dimension sentence
     */
    private static String skippedDimensionsSuffix(List<String> skippedDimensions) {
        if (skippedDimensions.isEmpty()) {
            return "";
        }

        return " Skipped " + skippedDimensions.size() + " dimension(s) with unreadable world data: " + String.join(", ", skippedDimensions) + ".";
    }
}
