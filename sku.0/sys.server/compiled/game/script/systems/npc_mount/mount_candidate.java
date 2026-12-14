package script.systems.npc_mount;

import script.*;
import script.library.*;

public class mount_candidate extends auxiliary_support
{
    public mount_candidate()
    {
    }

    public int OnAttach(obj_id self) throws InterruptedException
    {
        prepareCandidate(self);
        return SCRIPT_CONTINUE;
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        prepareCandidate(self);
        return SCRIPT_CONTINUE;
    }

    public void prepareCandidate(obj_id self) throws InterruptedException
    {
        if (!mounted_sandtrooper.isFromSpawner(self, mounted_sandtrooper.getMountSpawner(self)))
        {
            return;
        }
        setObjVar(self, mounted_sandtrooper.OBJVAR_SPAWNER, mounted_sandtrooper.getMountSpawner(self));
        squad_monitor.prepareMember(self);
        obj_id owner = getObjIdObjVar(self, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER);
        if (squad_binding.siteMember(owner))
        {
            squad_monitor.applyPatrolView(self);
        }
        boolean basilisk = mounted_sandtrooper.isBasiliskVehicle(owner, self);
        if (basilisk)
        {
            // The encounter owns lifetime; do not run the player vehicle's
            // unattended/PCD-store callbacks on this NPC-owned vehicle.
            detachScript(self, "systems.vehicle_system.vehicle_base");
            detachScript(self, "systems.vehicle_system.vehicle_ping");
            detachScript(self, "ai.mount_combat");
        }
        setCreatureStatic(self, !basilisk);
        setWantSawAttackTriggers(self, false);
        setInvulnerable(self, !basilisk);
        setObjVar(self, "loot.numItems", 0);
        removeObjVar(self, "loot.lootTable");
        ai_lib.setDefaultCalmBehavior(self, ai_lib.BEHAVIOR_SENTINEL);
        if (!basilisk && !hasScript(self, "ai.mount_combat"))
        {
            attachScript(self, "ai.mount_combat");
        }
        stop(self);
        suspendMovement(self);
        messageTo(self, "announceMountCandidate", null, 0.5f, false);
    }

    public int OnCreatureDamaged(obj_id self, obj_id attacker, obj_id weapon, int[] damage) throws InterruptedException
    {
        obj_id owner = getObjIdObjVar(self, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER);
        if (mounted_sandtrooper.isBasiliskVehicle(owner, self) && !isDead(owner)
                && !ai_lib.isIncapacitated(owner) && !hasObjVar(owner, mounted_sandtrooper.OBJVAR_RETIRED)
                && getMountId(owner) == self && getRiderId(self) == owner
                && isIdValid(attacker) && exists(attacker) && !isDead(attacker) && pvpCanAttack(owner, attacker))
        {
            // The vehicle does not run a second combat AI. A real hit wakes its
            // seated rider through normal combat; proximity alone never does.
            startCombat(owner, attacker);
        }
        return SCRIPT_CONTINUE;
    }

    public int announceMountCandidate(obj_id self, dictionary params) throws InterruptedException
    {
        if (!mounted_sandtrooper.isMountCandidate(self))
        {
            return SCRIPT_CONTINUE;
        }
        announceToRiders(self, "systems.npc_mount.mounted_sandtrooper");
        announceToRiders(self, "systems.npc_mount.basilisk_rider");
        return SCRIPT_CONTINUE;
    }

    public void announceToRiders(obj_id self, String riderScript) throws InterruptedException
    {
        obj_id[] riders = getAllObjectsWithScript(getLocation(self), mounted_sandtrooper.PAIR_SEARCH_RADIUS, riderScript);
        if (riders != null)
        {
            for (obj_id rider : riders)
            {
                if (!isPlayer(rider) && !isDead(rider) && mounted_sandtrooper.isFromSpawner(rider, mounted_sandtrooper.getRiderSpawner(rider)))
                {
                    dictionary ready = new dictionary();
                    ready.put("mount", self);
                    messageTo(rider, "mountCandidateReady", ready, 0, false);
                }
            }
        }
    }
}
