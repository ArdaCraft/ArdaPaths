package space.ajcool.ardapaths.core.data.config.shared;

import com.google.gson.annotations.SerializedName;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Represents a path with an ID, name, three colours, and a collection of chapters.
 * This is a primary configuration object that is serialized to JSON.
 */
public class PathData {

    /**
     * Map of chapter IDs to chapter data objects, representing all chapters in this path.
     */
    // Populated by Gson reflective deserialization; IntelliJ cannot trace the field access.
    @SuppressWarnings("unused")
    @SerializedName("chapters")
    private final Map<String, ChapterData> chapters = new HashMap<>();

    /**
     * The unique identifier for this path.
     */
    @Setter
    // Populated by Gson reflective deserialization; IntelliJ cannot trace the field access.
    @SuppressWarnings("unused")
    @SerializedName("id")
    private String id;

    /**
     * The display name of this path.
     */
    @Setter
    // Populated by Gson reflective deserialization; IntelliJ cannot trace the field access.
    @SuppressWarnings("unused")
    @SerializedName("name")
    private String name;

    /**
     * The primary colour used for rendering this path's trails.
     */
    @Setter
    // Populated by Gson reflective deserialization; IntelliJ cannot trace the field access.
    @SuppressWarnings("unused")
    @SerializedName("primaryColor")
    private Color primaryColor;

    /**
     * The secondary colour used for rendering this path's trails.
     */
    @Setter
    // Populated by Gson reflective deserialization; IntelliJ cannot trace the field access.
    @SuppressWarnings("unused")
    @SerializedName("secondaryColor")
    private Color secondaryColor;

    /**
     * The tertiary colour used for rendering this path's trails.
     */
    @Setter
    // Populated by Gson reflective deserialization; IntelliJ cannot trace the field access.
    @SuppressWarnings("unused")
    @SerializedName("tertiaryColor")
    private Color tertiaryColor;

    /**
     * Whether the default chapter should be hidden from player-facing chapter lists.
     */
    @Getter
    @Setter
    // Populated by Gson reflective deserialization; IntelliJ cannot trace the field access.
    @SuppressWarnings("unused")
    @SerializedName("hideDefault")
    private boolean hideDefault;

    /**
     * @return The ID of this path
     */
    public String getId() {
        return id == null ? "" : id;
    }

    /**
     * @return The name of this path
     */
    public String getName() {
        return name == null ? "" : name;
    }

    /**
     * @return Array containing the primary, secondary, and tertiary colours of this path.
     */
    public Color[] getColors() {
        return new Color[]{getPrimaryColor(), getSecondaryColor(), getTertiaryColor()};
    }

    /**
     * @return The primary colour of this path.
     */
    public Color getPrimaryColor() {
        return primaryColor == null ? new Color(191, 64, 191) : primaryColor;
    }

    /**
     * @return The secondary colour of this path.
     */
    public Color getSecondaryColor() {
        return secondaryColor == null ? new Color(191, 64, 191) : secondaryColor;
    }

    /**
     * @return The tertiary colour of this path.
     */
    public Color getTertiaryColor() {
        return tertiaryColor == null ? new Color(191, 64, 191) : tertiaryColor;
    }

    /**
     * @return The IDs of the chapters in this path
     */
    public List<String> getChapterIds() {
        return chapters.keySet().stream().toList();
    }

    /**
     * @return The chapters in this path
     */
    public List<ChapterData> getChapters() {
        return chapters.values().stream().toList();
    }

    /**
     * @return chapters sorted by index, excluding the default chapter when this path hides it from players
     */
    public List<ChapterData> getVisibleChapters() {
        return chapters.values().stream()
                .filter(chapter -> !hideDefault || !chapter.getId().equalsIgnoreCase("default"))
                .sorted(Comparator.comparingInt(ChapterData::getIndex).thenComparing(ChapterData::getId))
                .toList();
    }

    /**
     * @return the first player-visible chapter, or null when every chapter is hidden or unavailable
     */
    public @Nullable ChapterData getFirstVisibleChapter() {
        List<ChapterData> visibleChapters = getVisibleChapters();
        return visibleChapters.isEmpty() ? null : visibleChapters.getFirst();
    }

    /**
     * @param id The ID of the chapter
     * @return The chapter with the given ID, or null if not found
     */
    public @Nullable ChapterData getChapter(String id) {
        return chapters.get(id);
    }

    /**
     * Sets a chapter in this path.
     *
     * @param chapter the chapter data to set
     * @return this PathData instance for chaining
     */
    public PathData setChapter(ChapterData chapter) {
        chapters.put(chapter.getId(), chapter);
        return this;
    }

    /**
     * Places a new or edited chapter at its requested index while keeping affected chapter indexes unique.
     * The default chapter remains fixed unless it is itself being edited.
     *
     * @param chapter the new or edited chapter data
     */
    public void placeChapter(ChapterData chapter) {
        ChapterData existing = chapters.get(chapter.getId());
        int newIndex = chapter.getIndex();

        if (existing == null) {
            boolean indexTaken = chapters.values().stream()
                    .anyMatch(candidate -> candidate.getIndex() == newIndex);
            if (indexTaken) {
                chapters.values().stream()
                        .filter(candidate -> !isDefaultChapter(candidate))
                        .filter(candidate -> candidate.getIndex() >= newIndex)
                        .forEach(candidate -> candidate.setIndex(candidate.getIndex() + 1));
            }
        } else {
            int oldIndex = existing.getIndex();
            if (newIndex < oldIndex) {
                chapters.values().stream()
                        .filter(candidate -> candidate != existing)
                        .filter(candidate -> !isDefaultChapter(candidate))
                        .filter(candidate -> candidate.getIndex() >= newIndex && candidate.getIndex() < oldIndex)
                        .forEach(candidate -> candidate.setIndex(candidate.getIndex() + 1));
            } else if (newIndex > oldIndex) {
                chapters.values().stream()
                        .filter(candidate -> candidate != existing)
                        .filter(candidate -> !isDefaultChapter(candidate))
                        .filter(candidate -> candidate.getIndex() > oldIndex && candidate.getIndex() <= newIndex)
                        .forEach(candidate -> candidate.setIndex(candidate.getIndex() - 1));
            }
        }

        chapters.put(chapter.getId(), chapter);
    }

    /**
     * Removes a chapter and closes the index gap for every later non-default chapter.
     *
     * @param id the ID of the chapter to remove
     */
    public void removeChapterAndCompact(String id) {
        ChapterData removed = chapters.remove(id);
        if (removed == null) {
            return;
        }

        chapters.values().stream()
                .filter(chapter -> !isDefaultChapter(chapter))
                .filter(chapter -> chapter.getIndex() > removed.getIndex())
                .forEach(chapter -> chapter.setIndex(chapter.getIndex() - 1));
    }

    /**
     * Identifies the reserved default chapter, which automatic reindexing must not move.
     *
     * @param chapter the chapter to inspect
     * @return true when the chapter uses the reserved default ID
     */
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    private boolean isDefaultChapter(ChapterData chapter) {
        return chapter.getId().equalsIgnoreCase("default");
    }
}
