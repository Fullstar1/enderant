package com.example.langton;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.monster.EnderMan;

/**
 *  /langton start                 - spawn (if needed) and run the script
 *  /langton stop                  - pause the script
 *  /langton speed <stepsPerSecond>- 0.05 .. 1000 steps per second
 *  /langton setspawn [x y z]      - designate the starting point (defaults to your feet)
 *  /langton restart               - undo all block changes, respawn at the spawn point
 *  /langton step                  - execute exactly one step (handy while paused)
 *  /langton status                - print the current state
 */
public final class LangtonCommands {

    private LangtonCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("langton")
            .requires(src -> src.hasPermission(2))
            .then(Commands.literal("start").executes(ctx -> start(ctx.getSource())))
            .then(Commands.literal("stop").executes(ctx -> stop(ctx.getSource())))
            .then(Commands.literal("speed")
                .then(Commands.argument("stepsPerSecond", DoubleArgumentType.doubleArg(0.05, 1000.0))
                    .executes(ctx -> speed(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "stepsPerSecond")))))
            .then(Commands.literal("setspawn")
                .executes(ctx -> setSpawn(ctx.getSource(), BlockPos.containing(ctx.getSource().getPosition())))
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                    .executes(ctx -> setSpawn(ctx.getSource(), BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
            .then(Commands.literal("restart").executes(ctx -> restart(ctx.getSource())))
            .then(Commands.literal("step").executes(ctx -> stepOnce(ctx.getSource())))
            .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
        );
    }

    // ------------------------------------------------------------------ impl

    private static int start(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        AntState state = AntState.get(server);

        if (state.spawnPos == null) {
            state.spawnPos = BlockPos.containing(src.getPosition());
            state.dimension = src.getLevel().dimension();
        }
        ServerLevel level = server.getLevel(state.dimension);
        if (level == null) {
            src.sendFailure(Component.literal("Spawn dimension is not loaded."));
            return 0;
        }
        if (AntController.findAnt(level, state) == null && AntController.spawn(level, state) == null) {
            src.sendFailure(Component.literal("Could not spawn the enderman."));
            return 0;
        }
        state.running = true;
        state.setDirty();
        src.sendSuccess(() -> Component.literal(
                "§dLangton's Enderman§r started at " + fmt(state.spawnPos) + " (" + state.stepsPerSecond + " steps/s)."), true);
        return 1;
    }

    private static int stop(CommandSourceStack src) {
        AntState state = AntState.get(src.getServer());
        state.running = false;
        state.setDirty();
        src.sendSuccess(() -> Component.literal("§dLangton's Enderman§r stopped after " + state.stepCount + " steps."), true);
        return 1;
    }

    private static int speed(CommandSourceStack src, double sps) {
        AntState state = AntState.get(src.getServer());
        state.stepsPerSecond = sps;
        state.accumulator = 0;
        state.setDirty();
        src.sendSuccess(() -> Component.literal("§dLangton's Enderman§r speed set to " + sps + " steps/s."), true);
        return 1;
    }

    private static int setSpawn(CommandSourceStack src, BlockPos pos) {
        MinecraftServer server = src.getServer();
        AntState state = AntState.get(server);

        // Changing dimension: clean up the old one first so restart never leaves blocks behind.
        if (!src.getLevel().dimension().equals(state.dimension)) {
            ServerLevel old = server.getLevel(state.dimension);
            if (old != null) AntController.reset(old, state);
            state.running = false;
        }
        state.dimension = src.getLevel().dimension();
        state.spawnPos = pos.immutable();
        state.setDirty();
        src.sendSuccess(() -> Component.literal("§dLangton's Enderman§r spawn point set to " + fmt(pos)
                + " in " + state.dimension.location() + ". Use /langton restart to move him there."), true);
        return 1;
    }

    private static int restart(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        AntState state = AntState.get(server);
        ServerLevel level = server.getLevel(state.dimension);
        if (level == null) {
            src.sendFailure(Component.literal("Spawn dimension is not loaded."));
            return 0;
        }
        if (state.spawnPos == null) state.spawnPos = BlockPos.containing(src.getPosition());

        boolean wasRunning = state.running;
        int restored = AntController.reset(level, state);
        EnderMan ant = AntController.spawn(level, state);
        if (ant == null) {
            src.sendFailure(Component.literal("Could not respawn the enderman."));
            return 0;
        }
        state.running = wasRunning;
        state.setDirty();
        src.sendSuccess(() -> Component.literal("§dLangton's Enderman§r restarted: restored " + restored
                + " blocks, respawned at " + fmt(state.spawnPos) + (wasRunning ? " (running)." : " (paused).")), true);
        return 1;
    }

    private static int stepOnce(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        AntState state = AntState.get(server);
        ServerLevel level = server.getLevel(state.dimension);
        if (level == null) return 0;
        EnderMan ant = AntController.findAnt(level, state);
        if (ant == null) {
            src.sendFailure(Component.literal("No enderman - use /langton start or /langton restart first."));
            return 0;
        }
        String rule = AntController.step(level, state, ant);
        state.setDirty();
        src.sendSuccess(() -> Component.literal("Step " + state.stepCount + ": " + rule + " -> now at "
                + fmt(ant.blockPosition()) + " facing " + state.facing.getName()), false);
        return 1;
    }

    private static int status(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        AntState state = AntState.get(server);
        ServerLevel level = server.getLevel(state.dimension);
        EnderMan ant = level == null ? null : AntController.findAnt(level, state);
        String msg = "§dLangton's Enderman§r\n"
                + " state: " + (state.running ? "§arunning" : "§cstopped") + "§r\n"
                + " speed: " + state.stepsPerSecond + " steps/s\n"
                + " steps: " + state.stepCount + "\n"
                + " spawn: " + (state.spawnPos == null ? "not set" : fmt(state.spawnPos)) + " @ " + state.dimension.location() + "\n"
                + " ant:   " + (ant == null ? "none" : fmt(ant.blockPosition()) + " facing " + state.facing.getName()) + "\n"
                + " modified blocks: " + state.originalBlocks.size();
        src.sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    private static String fmt(BlockPos p) {
        return "[" + p.getX() + ", " + p.getY() + ", " + p.getZ() + "]";
    }
}
