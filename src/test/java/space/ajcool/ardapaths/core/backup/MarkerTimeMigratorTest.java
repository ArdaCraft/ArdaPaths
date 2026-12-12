package space.ajcool.ardapaths.core.backup;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import space.ajcool.ardapaths.core.data.ShireReckoningCalendar;
import space.ajcool.ardapaths.core.data.TimeOfDay;
import space.ajcool.ardapaths.mc.blocks.entities.PathMarkerBlockEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for the marker time audit counts and the Gregorian-to-Shire-Reckoning update.
 */
class MarkerTimeMigratorTest {
    /**
     * Legacy Gregorian ticks for 04/09/3006 12:00.
     */
    private static final long GREGORIAN_TICKS = 5_910_000L;

    /**
     * Shire Reckoning ticks used by fixtures that already have a default-calendar time.
     */
    private static final long SHIRE_TICKS = 1_110_000L;

    /**
     * Verifies marker blocks and path/chapter entries are counted per calendar.
     */
    @Test
    void auditCountsMarkersAndEntries() {
        ScannedMarkerData shireOnly = marker(1, Map.of("frodo", chapters(entry(TimeOfDay.UNSET, SHIRE_TICKS))));
        ScannedMarkerData both = marker(2, Map.of(
                "frodo", chapters(entry(GREGORIAN_TICKS, SHIRE_TICKS)),
                "bilbo", chapters(entry(GREGORIAN_TICKS, TimeOfDay.UNSET), entry(TimeOfDay.UNSET, TimeOfDay.UNSET))
        ));
        ScannedMarkerData untimed = marker(3, Map.of("frodo", chapters(entry(TimeOfDay.UNSET, TimeOfDay.UNSET))));
        ScannedMarkerData empty = marker(4, Map.of());

        MarkerTimeMigrator.TimeAudit audit = MarkerTimeMigrator.TimeAudit.of(
                new MarkerScanner.ScanResult(List.of(shireOnly, both, untimed), List.of(empty), List.of())
        );

        assertEquals(4, audit.markers());
        assertEquals(2, audit.shireMarkers());
        assertEquals(1, audit.gregorianMarkers());
        assertEquals(5, audit.entries());
        assertEquals(2, audit.shireEntries());
        assertEquals(2, audit.gregorianEntries());
        assertEquals(1, audit.pendingEntries());
        assertTrue(audit.format().contains("Shire Reckoning 2/4 markers (2/5 entries)"));
        assertTrue(audit.format().contains("Gregorian 1/4 markers (2/5 entries)"));
    }

    /**
     * Verifies only Gregorian-only entries receive a converted Shire Reckoning time; others are untouched.
     */
    @Test
    void migrateConvertsOnlyGregorianOnlyEntries() {
        PathMarkerBlockEntity.ChapterNbtData pending = entry(GREGORIAN_TICKS, TimeOfDay.UNSET);
        PathMarkerBlockEntity.ChapterNbtData alreadyShire = entry(GREGORIAN_TICKS, SHIRE_TICKS);
        PathMarkerBlockEntity.ChapterNbtData untimed = entry(TimeOfDay.UNSET, TimeOfDay.UNSET);
        Map<String, Map<String, PathMarkerBlockEntity.ChapterNbtData>> pathData = Map.of("frodo", chapters(pending, alreadyShire, untimed));

        assertEquals(1, MarkerTimeMigrator.countPendingEntries(pathData));
        assertEquals(1, MarkerTimeMigrator.migrateEntries(pathData));

        assertEquals(ShireReckoningCalendar.fromGregorianTicks(GREGORIAN_TICKS), pending.getShireReckoningTimeOfDay());
        assertEquals(GREGORIAN_TICKS, pending.getTimeOfDay());
        assertEquals(SHIRE_TICKS, alreadyShire.getShireReckoningTimeOfDay());
        assertEquals(TimeOfDay.UNSET, untimed.getShireReckoningTimeOfDay());
        assertEquals(TimeOfDay.UNSET, untimed.getTimeOfDay());
        assertEquals(0, MarkerTimeMigrator.countPendingEntries(pathData));
    }

    /**
     * Creates a scanned marker fixture.
     *
     * @param x        marker x coordinate
     * @param pathData marker path data
     * @return scanned marker
     */
    private static ScannedMarkerData marker(int x, Map<String, Map<String, PathMarkerBlockEntity.ChapterNbtData>> pathData) {
        return new ScannedMarkerData("minecraft:overworld", new BlockPos(x, 64, 0), pathData);
    }

    /**
     * Keys chapter entries by generated chapter ids.
     *
     * @param entries chapter entries
     * @return chapter map
     */
    private static Map<String, PathMarkerBlockEntity.ChapterNbtData> chapters(PathMarkerBlockEntity.ChapterNbtData... entries) {
        Map<String, PathMarkerBlockEntity.ChapterNbtData> chapters = new HashMap<>();
        for (int index = 0; index < entries.length; index++) {
            chapters.put("chapter" + index, entries[index]);
        }
        return chapters;
    }

    /**
     * Creates a chapter entry with the given times.
     *
     * @param gregorian legacy Gregorian ticks, or unset
     * @param shire     Shire Reckoning ticks, or unset
     * @return chapter entry
     */
    private static PathMarkerBlockEntity.ChapterNbtData entry(long gregorian, long shire) {
        PathMarkerBlockEntity.ChapterNbtData data = PathMarkerBlockEntity.ChapterNbtData.empty("chapter");
        data.setTimeOfDay(gregorian);
        data.setShireReckoningTimeOfDay(shire);
        return data;
    }
}
