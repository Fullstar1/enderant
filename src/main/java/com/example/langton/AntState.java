package com.example.langton;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Persistent state of the experiment (stored in the overworld's data folder).
 *
 * Keeps: running flag, speed, spawn point + dimension, current facing, the ant's UUID,
 * the step counter and - most importantly - the ORIGINAL block state of every position the
 * ant ever modified, so /langton restart can restore the world exactly.
 */
public class AntState extends SavedData {

    private static final String NAME = LangtonEndermanMod.MODID + "_ant";

    public static final Factory<AntState> FACTORY =
            new Factory<>(AntState::new, AntState::load, null);

    public boolean running = false;
    public double stepsPerSecond = 2.0;
    public BlockPos spawnPos = null;
    public ResourceKey<Level> dimension = Level.OVERWORLD;
    public Direction facing = Direction.NORTH;
    public UUID antUuid = null;
    public long stepCount = 0;

    /** Fractional step accumulator; intentionally not persisted. */
    public double accumulator = 0.0;

    /** position -> block state before the ant touched it. */
    public final Map<BlockPos, BlockState> originalBlocks = new HashMap<>();

    public static AntState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    // ------------------------------------------------------------------ NBT

    public static AntState load(CompoundTag tag, HolderLookup.Provider registries) {
        AntState s = new AntState();
        s.running = tag.getBoolean("Running");
        s.stepsPerSecond = tag.contains("StepsPerSecond") ? tag.getDouble("StepsPerSecond") : 2.0;
        if (tag.contains("SpawnX")) {
            s.spawnPos = new BlockPos(tag.getInt("SpawnX"), tag.getInt("SpawnY"), tag.getInt("SpawnZ"));
        }
        if (tag.contains("Dimension")) {
            s.dimension = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(tag.getString("Dimension")));
        }
        s.facing = Direction.from2DDataValue(tag.getInt("Facing"));
        if (tag.hasUUID("AntUuid")) {
            s.antUuid = tag.getUUID("AntUuid");
        }
        s.stepCount = tag.getLong("StepCount");

        HolderGetter<Block> blocks = registries.lookupOrThrow(Registries.BLOCK);
        ListTag list = tag.getList("OriginalBlocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            BlockPos pos = new BlockPos(e.getInt("X"), e.getInt("Y"), e.getInt("Z"));
            BlockState state = NbtUtils.readBlockState(blocks, e.getCompound("State"));
            s.originalBlocks.put(pos, state);
        }
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("Running", running);
        tag.putDouble("StepsPerSecond", stepsPerSecond);
        if (spawnPos != null) {
            tag.putInt("SpawnX", spawnPos.getX());
            tag.putInt("SpawnY", spawnPos.getY());
            tag.putInt("SpawnZ", spawnPos.getZ());
        }
        tag.putString("Dimension", dimension.location().toString());
        tag.putInt("Facing", facing.get2DDataValue());
        if (antUuid != null) {
            tag.putUUID("AntUuid", antUuid);
        }
        tag.putLong("StepCount", stepCount);

        ListTag list = new ListTag();
        for (Map.Entry<BlockPos, BlockState> entry : originalBlocks.entrySet()) {
            CompoundTag e = new CompoundTag();
            e.putInt("X", entry.getKey().getX());
            e.putInt("Y", entry.getKey().getY());
            e.putInt("Z", entry.getKey().getZ());
            e.put("State", NbtUtils.writeBlockState(entry.getValue()));
            list.add(e);
        }
        tag.put("OriginalBlocks", list);
        return tag;
    }
}
