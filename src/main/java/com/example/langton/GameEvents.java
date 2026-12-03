package com.example.langton;

import net.minecraft.world.entity.monster.EnderMan;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.MobDespawnEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * All NeoForge game-bus hooks. These (together with setNoAi) override every piece of
 * vanilla Enderman behaviour for the scripted mob: no teleporting, no anger, no despawn.
 */
public class GameEvents {

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        LangtonCommands.register(event.getDispatcher());
    }

    /** Drives the automaton. Runs once per server tick (20x per second). */
    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        AntController.tick(event.getServer());
    }

    /** Vanilla endermen teleport when hurt / in water / in daylight. Our ant never may. */
    @SubscribeEvent
    public void onEnderTeleport(EntityTeleportEvent.EnderEntity event) {
        if (AntController.isAnt(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** Never become angry at / target players. */
    @SubscribeEvent
    public void onChangeTarget(LivingChangeTargetEvent event) {
        if (AntController.isAnt(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** Belt and braces: the ant is persistence-required, but also deny natural despawn. */
    @SubscribeEvent
    public void onDespawn(MobDespawnEvent event) {
        if (event.getEntity() instanceof EnderMan && AntController.isAnt(event.getEntity())) {
            event.setResult(MobDespawnEvent.Result.DENY);
        }
    }
}
