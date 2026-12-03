package com.example.langton;

import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The brain. A blind Langton's-ant style automaton:
 *
 *  The ant only "sees" the column directly in front of it. Let dh = (top of that column) - (feet Y).
 *
 *   dh >= 2  : TWO-BLOCK WALL  -> place block under self (rise 1), step forward (jump if needed)
 *   dh == 1  : ONE-BLOCK WALL  -> dig block under self (drop 1), step forward
 *   dh == 0  : LEVEL GROUND    -> dig block under self, turn LEFT, step forward
 *   dh == -1 : ONE BLOCK DOWN  -> place block under self, turn LEFT, step forward
 *   dh <= -2 : DROP            -> place block under self, step forward
 *
 *  "Step forward": walk if feet+head in front are free; jump if only the feet block is solid
 *  and there is head-room; otherwise stay. Gravity is applied after every move.
 */
public final class AntController {

    public static final String ANT_TAG = "langton_ant";
    public static final BlockState BUILD_BLOCK = Blocks.ORANGE_CONCRETE.defaultBlockState();

    /** Safety valve for absurd speeds so one tick can never freeze the server. */
    private static final int MAX_STEPS_PER_TICK = 250;
    private static final int MAX_FALL = 96;

    private AntController() {}

    // =====================================================================
    //  Tick driver
    // =====================================================================

    public static void tick(MinecraftServer server) {
        AntState state = AntState.get(server);
        if (!state.running) return;

        ServerLevel level = server.getLevel(state.dimension);
        if (level == null) return;

        EnderMan ant = findAnt(level, state);
        if (ant == null) {
            state.running = false;
            state.setDirty();
            broadcast(server, "§d[Langton]§r The enderman is gone - script stopped. Use /langton restart.");
            return;
        }

        state.accumulator += state.stepsPerSecond / 20.0;
        int done = 0;
        while (state.accumulator >= 1.0 && done < MAX_STEPS_PER_TICK && state.running) {
            state.accumulator -= 1.0;
            step(level, state, ant);
            done++;
        }
        if (state.accumulator > MAX_STEPS_PER_TICK) state.accumulator = 0; // never build a backlog
        if (done > 0) state.setDirty();
    }

    // =====================================================================
    //  One automaton step
    // =====================================================================

    public static String step(ServerLevel level, AntState state, EnderMan ant) {
        BlockPos feet = ant.blockPosition();
        BlockPos front = feet.relative(state.facing);

        boolean frontHead   = solid(level, front.above());
        boolean frontFeet   = solid(level, front);
        boolean frontBelow  = solid(level, front.below());
        boolean frontBelow2 = solid(level, front.below(2));

        String rule;
        if (frontFeet && frontHead) {                 // dh >= 2
            rule = "two-block wall";
            feet = raise(level, state, ant, feet);
            feet = stepForward(level, state, ant, feet);
        } else if (frontFeet) {                       // dh == 1
            rule = "single-block wall";
            feet = digDown(level, state, ant, feet);
            feet = stepForward(level, state, ant, feet);
        } else if (frontBelow) {                      // dh == 0
            rule = "level ground";
            feet = digDown(level, state, ant, feet);
            turnLeft(state, ant);
            feet = stepForward(level, state, ant, feet);
        } else if (frontBelow2) {                     // dh == -1
            rule = "one block down";
            feet = raise(level, state, ant, feet);
            turnLeft(state, ant);
            feet = stepForward(level, state, ant, feet);
        } else {                                      // dh <= -2
            rule = "drop";
            feet = raise(level, state, ant, feet);
            feet = stepForward(level, state, ant, feet);
        }

        state.stepCount++;
        keepChunkLoaded(level, state, feet);
        return rule;
    }

    // ---------------------------------------------------------------- actions

    /** Place a build block where the feet are and move the ant up by one. */
    private static BlockPos raise(ServerLevel level, AntState state, EnderMan ant, BlockPos feet) {
        setBlock(level, state, feet, BUILD_BLOCK);
        level.playSound(null, feet, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 0.8F, 1.0F);
        BlockPos target = feet.above();
        moveTo(state, ant, target);
        return target;
    }

    /** Remove the block under the feet and let the ant fall. Bedrock / world floor are respected. */
    private static BlockPos digDown(ServerLevel level, AntState state, EnderMan ant, BlockPos feet) {
        BlockPos below = feet.below();
        if (below.getY() < level.getMinBuildHeight()) return feet;
        BlockState old = level.getBlockState(below);
        if (old.isAir() || old.getDestroySpeed(level, below) < 0) return feet; // unbreakable
        level.levelEvent(2001, below, Block.getId(old)); // break particles + sound
        setBlock(level, state, below, Blocks.AIR.defaultBlockState());
        return settle(level, state, ant, feet);
    }

    private static void turnLeft(AntState state, EnderMan ant) {
        state.facing = state.facing.getCounterClockWise();
        face(state, ant);
    }

    /** Walk / jump / stay. */
    private static BlockPos stepForward(ServerLevel level, AntState state, EnderMan ant, BlockPos feet) {
        BlockPos front = feet.relative(state.facing);
        boolean fFeet = solid(level, front);
        boolean fHead = solid(level, front.above());

        if (!fFeet && !fHead) {                                   // walk (and maybe fall)
            return settle(level, state, ant, front);
        }
        if (fFeet && !fHead && !solid(level, front.above(2)) && !solid(level, feet.above(2))) {
            BlockPos up = front.above();                          // jump up one block
            moveTo(state, ant, up);
            return up;
        }
        return feet;                                              // blocked, stay
    }

    /** Apply "gravity": drop until standing on something solid. */
    private static BlockPos settle(ServerLevel level, AntState state, EnderMan ant, BlockPos pos) {
        BlockPos p = pos;
        int fallen = 0;
        while (!solid(level, p.below()) && p.getY() > level.getMinBuildHeight() && fallen < MAX_FALL) {
            p = p.below();
            fallen++;
        }
        if (p.getY() <= level.getMinBuildHeight()) {
            state.running = false; // fell out of the world
        }
        moveTo(state, ant, p);
        return p;
    }

    // ---------------------------------------------------------------- helpers

    private static boolean solid(ServerLevel level, BlockPos pos) {
        if (pos.getY() < level.getMinBuildHeight()) return true;     // treat the void floor as solid
        if (pos.getY() >= level.getMaxBuildHeight()) return false;
        return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private static void setBlock(ServerLevel level, AntState state, BlockPos pos, BlockState newState) {
        BlockPos key = pos.immutable();
        if (!state.originalBlocks.containsKey(key)) {
            state.originalBlocks.put(key, level.getBlockState(pos));
        }
        level.setBlock(pos, newState, Block.UPDATE_ALL);
        state.setDirty();
    }

    private static void moveTo(AntState state, EnderMan ant, BlockPos pos) {
        ant.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        ant.setDeltaMovement(Vec3.ZERO);
        ant.fallDistance = 0;
        face(state, ant);
    }

    private static void face(AntState state, EnderMan ant) {
        float yaw = state.facing.toYRot();
        ant.setYRot(yaw);
        ant.setYHeadRot(yaw);
        ant.yBodyRot = yaw;
        ant.yBodyRotO = yaw;
        ant.yHeadRotO = yaw;
        ant.yRotO = yaw;
    }

    private static ChunkPos forcedChunk = null;

    private static void keepChunkLoaded(ServerLevel level, AntState state, BlockPos feet) {
        ChunkPos cp = new ChunkPos(feet);
        if (forcedChunk != null && forcedChunk.equals(cp)) return;
        if (forcedChunk != null) level.setChunkForced(forcedChunk.x, forcedChunk.z, false);
        level.setChunkForced(cp.x, cp.z, true);
        forcedChunk = cp;
    }

    public static void releaseChunk(ServerLevel level) {
        if (forcedChunk != null) {
            level.setChunkForced(forcedChunk.x, forcedChunk.z, false);
            forcedChunk = null;
        }
    }

    // =====================================================================
    //  Entity management
    // =====================================================================

    public static boolean isAnt(Entity e) {
        return e instanceof EnderMan && e.getTags().contains(ANT_TAG);
    }

    public static EnderMan findAnt(ServerLevel level, AntState state) {
        if (state.antUuid == null) return null;
        Entity e = level.getEntity(state.antUuid);
        return (e instanceof EnderMan m && m.isAlive()) ? m : null;
    }

    public static EnderMan spawn(ServerLevel level, AntState state) {
        removeAnt(level, state);
        if (state.spawnPos == null) state.spawnPos = level.getSharedSpawnPos();
        BlockPos pos = state.spawnPos;
        level.getChunk(pos.getX() >> 4, pos.getZ() >> 4); // make sure it is loaded

        EnderMan ant = EntityType.ENDERMAN.create(level);
        if (ant == null) return null;

        ant.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, state.facing.toYRot(), 0.0F);
        ant.setNoAi(true);                     // <- kills every vanilla goal/behaviour
        ant.setPersistenceRequired();
        ant.setInvulnerable(true);
        ant.setCustomName(Component.literal("Langton"));
        ant.setCustomNameVisible(true);
        ant.addTag(ANT_TAG);
        ant.setCarriedBlock(BUILD_BLOCK);      // visibly holds orange concrete forever
        level.addFreshEntity(ant);

        state.antUuid = ant.getUUID();
        state.setDirty();
        keepChunkLoaded(level, state, pos);
        return ant;
    }

    public static void removeAnt(ServerLevel level, AntState state) {
        EnderMan existing = findAnt(level, state);
        if (existing != null) existing.discard();
        state.antUuid = null;
        state.setDirty();
    }

    /** Undo every block change, remove the ant, reset counters. */
    public static int reset(ServerLevel level, AntState state) {
        int restored = 0;
        for (Map.Entry<BlockPos, BlockState> e : state.originalBlocks.entrySet()) {
            level.setBlock(e.getKey(), e.getValue(), Block.UPDATE_ALL);
            restored++;
        }
        state.originalBlocks.clear();
        state.stepCount = 0;
        state.accumulator = 0;
        state.facing = Direction.NORTH;
        removeAnt(level, state);
        releaseChunk(level);
        state.setDirty();
        return restored;
    }

    private static void broadcast(MinecraftServer server, String msg) {
        server.getPlayerList().broadcastSystemMessage(Component.literal(msg), false);
    }
}
