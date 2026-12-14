package script.systems.npc_mount;

import script.*;
import script.library.*;

public class mount_candidate extends auxiliary_support
{
    public static final String SELF_DESTRUCT_AT = "npcMountEncounter.selfDestructAt";
    public static final String EXPLODING = "npcMountEncounter.exploding";
    public static final String RIDER_LOST = "npcMountEncounter.riderLost";
    public static final String SELF_DESTRUCT_TEXT = "Rider not detected, self-destruct authorized";
    public static final String EXPLOSION = "clienteffect/combat_explosion_lair_large.cef";
    public static final String WRECK = "npcMountEncounter.wreck";
    public static final String WRECK_AT = "npcMountEncounter.wreckCleanupAt";
    public static final String INVULNERABLE = "npcMountEncounter.invulnerable";
    public mount_candidate()
    {
    }

    public int OnAttach(obj_id self) throws InterruptedException
    {
        return OnInitialize(self);
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        obj_id rider = getObjIdObjVar(self, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER);
        if (hasObjVar(self, WRECK) || (mounted_sandtrooper.isBasiliskVehicle(rider, self) && isDisabled(self)))
        {
            return OnObjectDisabled(self, getObjIdObjVar(self, "npcMountEncounter.wreckAttacker"));
        }
        if (hasObjVar(self, SELF_DESTRUCT_AT))
        {
            // Retain the calendar deadline with the object across reload;
            // script variables and queued callbacks alone do not own cleanup.
            if (isDead(self) || ai_lib.isIncapacitated(self))
            {
                finishBasiliskCleanup(self);
            }
            else
            {
                setInvulnerable(self, "vehicle".equals(getStringObjVar(self, INVULNERABLE)));
                pvpSetAttackableOverride(self, true);
                messageTo(self, "basiliskSelfDestruct", null,
                        Math.max(0, getIntObjVar(self, SELF_DESTRUCT_AT) - getCalendarTime()), true);
            }
            return SCRIPT_CONTINUE;
        }
        prepareCandidate(self);
        return SCRIPT_CONTINUE;
    }

    public int basiliskSelfDestruct(obj_id self, dictionary params) throws InterruptedException
    {
        if (!exists(self) || !hasObjVar(self, SELF_DESTRUCT_AT)
                || getCalendarTime() < getIntObjVar(self, SELF_DESTRUCT_AT))
        {
            return SCRIPT_CONTINUE; // Early/duplicate/stale messages cannot explode it.
        }
        if (isDead(self) || ai_lib.isIncapacitated(self) || hasObjVar(self, EXPLODING))
        {
            finishBasiliskCleanup(self);
            return SCRIPT_CONTINUE;
        }
        // Stock gcw_vehicle_patrol.handleDestroyPatrol also leaves one second
        // after its object explosion before destroying the effect's source.
        setObjVar(self, EXPLODING, true);
        setObjVar(self, SELF_DESTRUCT_AT, getCalendarTime() + 1);
        try
        {
            chat.chat(self, SELF_DESTRUCT_TEXT);
            playClientEffectObj(self, EXPLOSION, self, "");
        }
        finally
        {
            messageTo(self, "basiliskSelfDestruct", null, 1.0f, true);
        }
        return SCRIPT_CONTINUE;
    }

    public void finishBasiliskCleanup(obj_id self) throws InterruptedException
    {
        removeObjVar(self, SELF_DESTRUCT_AT);
        removeObjVar(self, EXPLODING);
        notifyOwner(self, "selfDestructCleanup");
        obj_id site = getObjIdObjVar(self, "npcMountEncounter.owner");
        if (isIdValid(site) && exists(site))
        {
            messageTo(site, "encounterMountLost", null, 0.0f, true);
        }
        if (exists(self))
        {
            destroyObject(self);
        }
    }

    public int OnIncapacitated(obj_id self, obj_id killer) throws InterruptedException
    {
        if (hasObjVar(self, SELF_DESTRUCT_AT))
        {
            finishBasiliskCleanup(self);
            return SCRIPT_CONTINUE;
        }
        return super.OnIncapacitated(self, killer);
    }

    public int OnDeath(obj_id self, obj_id killer, obj_id corpseId) throws InterruptedException
    {
        if (hasObjVar(self, SELF_DESTRUCT_AT))
        {
            finishBasiliskCleanup(self);
            return SCRIPT_CONTINUE;
        }
        return super.OnDeath(self, killer, corpseId);
    }

    public int OnObjectDamaged(obj_id self, obj_id attacker, obj_id weapon, int damage) throws InterruptedException
    {
        // GOT_vehicle bypasses CreatureObject's HAM damage trigger and uses
        // TangibleObject::applyDamage -> TRIG_OBJECT_DAMAGED (not creature).
        if (damage > 0)
        {
            retaliate(self, attacker);
        }
        return SCRIPT_CONTINUE;
    }

    public void retaliate(obj_id self, obj_id attacker) throws InterruptedException
    {
        obj_id rider = getObjIdObjVar(self, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER);
        if (mounted_sandtrooper.isBasiliskVehicle(rider, self) && !isDead(rider)
                && !ai_lib.isIncapacitated(rider) && !hasObjVar(self, WRECK)
                && !hasObjVar(rider, mounted_sandtrooper.OBJVAR_RETIRED)
                && getMountId(rider) == self && getRiderId(self) == rider
                && isIdValid(attacker) && exists(attacker) && !isDead(attacker) && pvpCanAttack(rider, attacker))
        {
            if (ai_lib.isInCombat(rider))
            {
                addHate(rider, attacker, 1);
            }
            else
            {
                startCombat(rider, attacker);
            }
        }
    }

    public int OnObjectDisabled(obj_id self, obj_id killer) throws InterruptedException
    {
        obj_id rider = getObjIdObjVar(self, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER);
        if (!mounted_sandtrooper.isBasiliskVehicle(rider, self) && !hasObjVar(self, WRECK))
        {
            return SCRIPT_CONTINUE; // Ordinary mount/vehicle behavior unchanged.
        }
        if (hasObjVar(self, SELF_DESTRUCT_AT))
        {
            finishBasiliskCleanup(self); // Player killed empty droid before countdown.
            return SCRIPT_CONTINUE;
        }
        if (!hasObjVar(self, WRECK))
        {
            setObjVar(self, WRECK, true);
            setObjVar(self, WRECK_AT, getCalendarTime() + 1);
            setObjVar(self, "npcMountEncounter.wreckAttacker", killer);
            obj_id cd = callable.getCallableCD(self);
            if (isIdValid(cd))
            {
                setObjVar(self, "npcMountEncounter.wreckDevice", cd);
            }
            try
            {
                playClientEffectObj(self, EXPLOSION, self, "");
            }
            finally
            {
                requestWreckDismount(self, rider);
                messageTo(self, "basiliskWreckCleanup", null, 1.0f, true);
            }
        }
        else
        {
            requestWreckDismount(self, rider);
            messageTo(self, "basiliskWreckCleanup", null,
                    Math.max(0, getIntObjVar(self, WRECK_AT) - getCalendarTime()), true);
        }
        return SCRIPT_CONTINUE;
    }

    public void requestWreckDismount(obj_id self, obj_id rider) throws InterruptedException
    {
        if (isIdValid(rider) && exists(rider))
        {
            dictionary d = new dictionary();
            d.put("mount", self);
            messageTo(rider, "basiliskVehicleDisabled", d, 0.0f, true);
        }
    }

    public int basiliskWreckCleanup(obj_id self, dictionary params) throws InterruptedException
    {
        if (!exists(self) || !hasObjVar(self, WRECK))
        {
            return SCRIPT_CONTINUE;
        }
        obj_id rider = getObjIdObjVar(self, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER);
        if (isIdValid(rider) && exists(rider) && !isDead(rider) && !ai_lib.isIncapacitated(rider)
                && (!hasObjVar(rider, "npcMountEncounter.onFoot") || getMountId(rider) == self
                    || !hasObjVar(rider, "npcMountEncounter.footPlaced")))
        {
            requestWreckDismount(self, rider);
            messageTo(self, "basiliskWreckCleanup", null, 1.0f, true);
            return SCRIPT_CONTINUE;
        }
        if (getCalendarTime() < getIntObjVar(self, WRECK_AT))
        {
            messageTo(self, "basiliskWreckCleanup", null, 1.0f, true);
            return SCRIPT_CONTINUE;
        }
        // The rider transition clears the PCD before this wreck is destroyed.
        // Also reclaim it if the rider disappeared before that transition.
        obj_id cd = getObjIdObjVar(self, "npcMountEncounter.wreckDevice");
        if (isIdValid(cd) && exists(cd)
                && getObjIdObjVar(cd, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER) == rider
                && mounted_sandtrooper.ROLE_CONTROL_DEVICE.equals(
                    getStringObjVar(cd, mounted_sandtrooper.OBJVAR_AUXILIARY_ROLE)))
        {
            callable.setCDCallable(cd, null);
            destroyObject(cd);
        }
        finishBasiliskCleanup(self);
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
        setInvulnerable(self, !basilisk || "vehicle".equals(getStringObjVar(self, INVULNERABLE)));
        if (basilisk)
        {
            pvpSetAttackableOverride(self, true); // Invulnerability still wins in native PvP checks.
        }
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
        retaliate(self, attacker);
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
