package space.ajcool.ardapaths.core.backup;

import lombok.extern.slf4j.Slf4j;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import space.ajcool.ardapaths.core.backup.dto.MarkerIndexDto;
import space.ajcool.ardapaths.core.backup.dto.PathChapterDto;
import space.ajcool.ardapaths.core.backup.dto.PathFileDto;
import space.ajcool.ardapaths.core.backup.dto.PathNodeDto;
import space.ajcool.ardapaths.core.data.TimeActivation;
import space.ajcool.ardapaths.core.data.TimeOfDay;
import space.ajcool.ardapaths.core.data.WarpTarget;
import space.ajcool.ardapaths.mc.NbtEncodeable;
import space.ajcool.ardapaths.mc.blocks.ModBlocks;
import space.ajcool.ardapaths.mc.blocks.entities.PathMarkerBlockEntity;

import java.util.*;

/**
 * Applies exported marker data back into server worlds.
 */
@Slf4j(topic = "ardapaths")
public class MarkerRestorer {

    /**
     * Creates a restorer for the current backup schema.
     */
    public MarkerRestorer() {
    }

    /**
     * Applies one marker plan to a target world.
     *
     * @param world    target server world
     * @param position marker position
     * @param pathsNbt marker paths NBT to apply
     * @return outcome describing whether the marker was restored
     */
    public static ApplyOutcome apply(ServerLevel world, BlockPos position, CompoundTag pathsNbt) {
        BlockState existingState = world.getBlockState(position);
        if (!existingState.isAir() && !existingState.is(ModBlocks.PATH_MARKER)) {
            return ApplyOutcome.CONFLICT;
        }

        if (!existingState.is(ModBlocks.PATH_MARKER)) {
            world.setBlock(position, ModBlocks.PATH_MARKER.defaultBlockState(), Block.UPDATE_CLIENTS);
        }

        if (world.getBlockEntity(position) instanceof PathMarkerBlockEntity markerBlockEntity) {
            markerBlockEntity.applyNbt(pathsNbt);
            markerBlockEntity.markUpdated();
            return ApplyOutcome.PLACED;
        }

        return ApplyOutcome.FAILED;
    }

    /**
     * Deletes one stale marker if it is still an ArdaPaths marker.
     *
     * @param world    target server world
     * @param position stale marker position
     * @return true when a marker block was removed
     */
    public static boolean delete(ServerLevel world, BlockPos position) {
        if (world.getBlockEntity(position) instanceof PathMarkerBlockEntity) {
            return world.removeBlock(position, false);
        }

        return false;
    }

    /**
     * Builds all marker operations described by the backup files.
     *
     * @param markerIndex exported marker position index
     * @param paths       exported path files
     * @return planned marker payloads
     */
    public List<PlannedMarker> plan(MarkerIndexDto markerIndex, List<PathFileDto> paths) {
        Map<String, Map<Long, CompoundTag>> markerPayloads = buildMarkerPayloads(markerIndex, paths);
        List<PlannedMarker> plannedMarkers = new ArrayList<>();
        int droppedEmptyMarkers = 0;

        for (Map.Entry<String, Map<Long, CompoundTag>> dimensionEntry : markerPayloads.entrySet()) {
            for (Map.Entry<Long, CompoundTag> markerEntry : dimensionEntry.getValue().entrySet()) {
                if (markerEntry.getValue().isEmpty()) {
                    droppedEmptyMarkers++;
                    continue;
                }

                plannedMarkers.add(new PlannedMarker(dimensionEntry.getKey(), markerEntry.getKey(), markerEntry.getValue()));
            }
        }

        if (droppedEmptyMarkers > 0) {
            log.warn("ArdaPaths restore left {} indexed marker(s) untouched because no exported path node supplied data for them", droppedEmptyMarkers);
        }

        plannedMarkers.sort(Comparator
                .comparing(PlannedMarker::dimensionId)
                .thenComparingLong(marker -> packedChunkForBlock(marker.packedPos()))
                .thenComparingInt(marker -> BlockPos.of(marker.packedPos()).getY()));

        return plannedMarkers;
    }

    /**
     * Packs the chunk coordinate for a packed block position without initializing Minecraft chunk registries.
     *
     * @param packedBlockPos packed block position
     * @return packed chunk coordinate
     */
    private static long packedChunkForBlock(long packedBlockPos) {
        BlockPos pos = BlockPos.of(packedBlockPos);
        return ((long) (pos.getX() >> 4) & 0xFFFFFFFFL) | (((long) (pos.getZ() >> 4) & 0xFFFFFFFFL) << 32);
    }

    /**
     * Builds one marker NBT payload per exported marker location.
     *
     * @param markerIndex exported marker position index
     * @param paths       exported path files
     * @return marker payloads grouped by dimension and packed position
     */
    private Map<String, Map<Long, CompoundTag>> buildMarkerPayloads(MarkerIndexDto markerIndex, List<PathFileDto> paths) {
        Map<String, Map<Long, CompoundTag>> markerPayloads = new HashMap<>();

        for (Map.Entry<String, Map<String, int[]>> dimensionEntry : markerIndex.markers().entrySet()) {
            Map<Long, CompoundTag> dimensionMarkers = new HashMap<>();
            for (String packedPosition : dimensionEntry.getValue().keySet()) {
                dimensionMarkers.put(Long.parseLong(packedPosition), new CompoundTag());
            }
            markerPayloads.put(dimensionEntry.getKey(), dimensionMarkers);
        }

        for (PathFileDto path : paths) {
            for (PathChapterDto chapter : path.chapters()) {
                for (PathNodeDto node : chapter.nodes()) {
                    Map<Long, CompoundTag> dimensionMarkers = markerPayloads.get(node.dimension());
                    if (dimensionMarkers == null) continue;

                    CompoundTag markerPathsNbt = dimensionMarkers.get(node.pos());
                    if (markerPathsNbt == null) continue;

                    CompoundTag pathNbt = markerPathsNbt.getCompoundOrEmpty(path.id());
                    CompoundTag chapterNbt = toChapterNbt(chapter.id(), node);
                    pathNbt.put(chapter.id(), chapterNbt);
                    markerPathsNbt.put(path.id(), pathNbt);
                }
            }
        }

        return markerPayloads;
    }

    /**
     * Converts an exported node into a marker chapter NBT compound.
     *
     * @param chapterId chapter identifier for the marker payload
     * @param node      exported node
     * @return NBT compound matching {@link PathMarkerBlockEntity.ChapterNbtData}
     */
    CompoundTag toChapterNbt(String chapterId, PathNodeDto node) {
        CompoundTag chapterNbt = new CompoundTag();

        if (node.next() != null) {
            BlockPos position = BlockPos.of(node.pos());
            BlockPos next = BlockPos.of(node.next());
            NbtEncodeable.putBlockPosIfPresent(chapterNbt, "target", next.subtract(position));
        }

        NbtEncodeable.putStringIfNotEmpty(chapterNbt, "proximity_message", node.message());
        NbtEncodeable.putIntIfNonZero(chapterNbt, "activation_range", node.range());
        NbtEncodeable.putStringIfNotEmpty(chapterNbt, "chapter", chapterId);
        NbtEncodeable.putBooleanIfTrue(chapterNbt, "chapter_start", node.chapterStart());
        NbtEncodeable.putBooleanIfTrue(chapterNbt, "display_chapter_title_on_trail", node.titleOnTrail());
        NbtEncodeable.putBooleanIfFalse(chapterNbt, "display_above_blocks", node.displayAboveBlocks());
        NbtEncodeable.putIntIfNonDefault(chapterNbt, "weather", node.weather() == null ? PathMarkerBlockEntity.ChapterNbtData.UNSET : node.weather(), PathMarkerBlockEntity.ChapterNbtData.UNSET);
        NbtEncodeable.putLongIfNonDefault(chapterNbt, "time_of_day", restoredTimeOfDay(node.timeOfDay()), TimeOfDay.UNSET);
        NbtEncodeable.putLongIfNonDefault(chapterNbt, "shire_reckoning_time_of_day", restoredTimeOfDay(node.shireReckoningTimeOfDay()), TimeOfDay.UNSET);
        TimeActivation timeActivation = node.timeTransitionRange() == null ? TimeActivation.MARKER_RANGE : TimeActivation.fromNbtValue(node.timeTransitionRange());
        NbtEncodeable.putIntIfNonDefault(chapterNbt, "time_transition_range", timeActivation.toNbtValue(), TimeActivation.MARKER_RANGE.toNbtValue());
        NbtEncodeable.putStringIfNotEmpty(chapterNbt, "auto_teleport_target", node.autoTeleportTarget() == null ? "" : node.autoTeleportTarget());
        NbtEncodeable.putBlockPosIfPresent(chapterNbt, "look_at", WarpTarget.parseCoordinates(node.lookAt()));
        NbtEncodeable.putStringIfNotEmpty(chapterNbt, "target_marker_dimension", node.targetMarkerDimension() == null ? "" : node.targetMarkerDimension());
        NbtEncodeable.putBlockPosIfPresent(chapterNbt, "target_marker", WarpTarget.parseCoordinates(node.targetMarker()));
        NbtEncodeable.putStringIfNotEmpty(chapterNbt, "give_item", node.giveItem() == null ? "" : node.giveItem());
        NbtEncodeable.putLongIfNonDefault(chapterNbt, "packed_message_data", node.anim().packed(), PathMarkerBlockEntity.ChapterNbtData.DEFAULT_PACKED_MESSAGE_DATA);

        return chapterNbt;
    }

    /**
     * Converts an exported time value into current absolute tick storage.
     *
     * @param timeOfDay exported time value, or null when absent
     * @return absolute ticks, or {@link TimeOfDay#UNSET}
     */
    private long restoredTimeOfDay(Long timeOfDay) {
        if (timeOfDay == null) {
            return TimeOfDay.UNSET;
        }

        return timeOfDay;
    }

    /**
     * Result of attempting to restore one marker payload.
     */
    public enum ApplyOutcome {
        /** Marker payload was applied to a path marker block entity. */
        PLACED,

        /** A non-marker block occupied the target position. */
        CONFLICT,

        /** The marker block entity could not be obtained after placement. */
        FAILED
    }
}
