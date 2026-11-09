package space.ajcool.ardapaths.core.data.config.shared;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests chapter placement and compaction rules owned by {@link PathData}.
 */
class PathDataTest {
    /**
     * A new chapter inserted at an occupied index shifts that chapter and every later chapter.
     */
    @Test
    void insertsIntoMiddleAndShiftsLaterChapters() {
        PathData path = pathWithChapters(chapter("one", 1), chapter("two", 2), chapter("three", 3));

        path.placeChapter(chapter("inserted", 2));

        assertIndexes(path, Map.of("one", 1, "inserted", 2, "two", 3, "three", 4));
    }

    /**
     * A new chapter placed in an unused gap leaves all existing indexes unchanged.
     */
    @Test
    void preservesIntentionalGapWhenIndexIsFree() {
        PathData path = pathWithChapters(chapter("one", 1), chapter("three", 3));

        path.placeChapter(chapter("five", 5));

        assertIndexes(path, Map.of("one", 1, "three", 3, "five", 5));
    }

    /**
     * Moving an existing chapter upward shifts intervening chapters down the displayed order.
     */
    @Test
    void movesExistingChapterUp() {
        PathData path = pathWithChapters(
                chapter("one", 1), chapter("two", 2), chapter("three", 3), chapter("four", 4));

        path.placeChapter(chapter("four", 2));

        assertIndexes(path, Map.of("one", 1, "four", 2, "two", 3, "three", 4));
    }

    /**
     * Moving an existing chapter downward shifts intervening chapters toward the start.
     */
    @Test
    void movesExistingChapterDown() {
        PathData path = pathWithChapters(
                chapter("one", 1), chapter("two", 2), chapter("three", 3), chapter("four", 4));

        path.placeChapter(chapter("one", 3));

        assertIndexes(path, Map.of("two", 1, "three", 2, "one", 3, "four", 4));
    }

    /**
     * Saving an existing chapter at the same index replaces its metadata without shifting neighbors.
     */
    @Test
    void leavesIndexesAloneWhenExistingIndexIsUnchanged() {
        PathData path = pathWithChapters(chapter("one", 1), chapter("two", 2), chapter("three", 3));

        path.placeChapter(new ChapterData("two", "Renamed", 2));

        assertIndexes(path, Map.of("one", 1, "two", 2, "three", 3));
        assertEquals("Renamed", Objects.requireNonNull(path.getChapter("two")).getName());
    }

    /**
     * Removing a chapter closes the gap for every later chapter.
     */
    @Test
    void compactsIndexesAfterDelete() {
        PathData path = pathWithChapters(
                chapter("one", 1), chapter("two", 2), chapter("three", 3), chapter("four", 4));

        path.removeChapterAndCompact("two");

        assertIndexes(path, Map.of("one", 1, "three", 2, "four", 3));
    }

    /**
     * Automatic insertion and deletion shifts leave the reserved default chapter fixed.
     */
    @Test
    void neverShiftsDefaultChapterAutomatically() {
        PathData path = pathWithChapters(
                chapter("default", 2), chapter("one", 1), chapter("two", 2), chapter("three", 3));

        path.placeChapter(chapter("inserted", 2));
        assertIndexes(path, Map.of("default", 2, "one", 1, "inserted", 2, "two", 3, "three", 4));

        path.removeChapterAndCompact("one");
        assertIndexes(path, Map.of("default", 2, "inserted", 1, "two", 2, "three", 3));
    }

    /**
     * Creates a path populated through the non-shifting configuration method.
     *
     * @param chapters chapters to add
     * @return populated path
     */
    private PathData pathWithChapters(ChapterData... chapters) {
        PathData path = new PathData();
        for (ChapterData chapter : chapters) {
            path.setChapter(chapter);
        }
        return path;
    }

    /**
     * Creates a chapter with a matching ID and display name.
     *
     * @param id chapter ID
     * @param index chapter index
     * @return chapter data
     */
    private ChapterData chapter(String id, int index) {
        return new ChapterData(id, id, index);
    }

    /**
     * Asserts the complete ID-to-index mapping for a path.
     *
     * @param path path to inspect
     * @param expected expected ID-to-index mapping
     */
    private void assertIndexes(PathData path, Map<String, Integer> expected) {
        Map<String, Integer> actual = path.getChapters().stream()
                .collect(Collectors.toMap(ChapterData::getId, ChapterData::getIndex));
        assertEquals(expected, actual);
    }
}
