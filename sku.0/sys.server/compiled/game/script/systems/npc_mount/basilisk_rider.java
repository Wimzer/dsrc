package script.systems.npc_mount;

import script.*;
import script.library.*;

public class basilisk_rider extends mounted_sandtrooper
{
    public static final String WEAPONS = "datatables/npc_mount/mount_weapons.iff";
    public static final String PRESERVED = "npcMountEncounter.preservedVehicle";
    public static final String SHOT = "npcMountEncounter.nextShot.";

    public int OnAttach(obj_id self) throws InterruptedException
    {
        prepareRider(self);
        return super.OnAttach(self);
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        prepareRider(self);
        return super.OnInitialize(self);
    }

    public void prepareRider(obj_id self) throws InterruptedException
    {
        setObjVar(self, "npcMountEncounter.kind", "basilisk");
        setInvulnerable(self, false);
        pvpSetAttackableOverride(self, true);
        ai_lib.setDefaultCalmBehavior(self, ai_lib.BEHAVIOR_SENTINEL);
    }

    // No proactive volume/social acquisition. Native retaliation/combat remains.
    public int OnTriggerVolumeEntered(obj_id self, String volume, obj_id breacher) throws InterruptedException
    {
        return SCRIPT_OVERRIDE;
    }

    public int OnSawAttack(obj_id self, obj_id defender, obj_id[] attackers) throws InterruptedException
    {
        return SCRIPT_OVERRIDE;
    }

    public int trySetupMountedPair(obj_id self) throws InterruptedException
    {
        if (!getMountsEnabled() || !isFromSpawner(self, getRiderSpawner(self)))
        {
            return failSetup(self, "basiliskSpawn", SETUP_ABORT);
        }
        if (!prepareSpawnedPair(self))
        {
            return SETUP_RETRY;
        }
        obj_id mount = getRecordedMount(self);
        if (!isBasiliskVehicle(self, mount) || !vehicle.isVehicle(mount))
        {
            return failSetup(self, "basiliskTemplate", SETUP_ABORT);
        }
        // Reuse the scout/stock vehicle path: linked control device, native
        // conversion, then vehicle stats, followed by the staged mount/validate.
        // The old basilisk adapter wrote PREPARED without setting C_mount.
        // Check native state as well so that stale marker cannot skip conversion.
        if (!hasCondition(mount, CONDITION_MOUNT))
        {
            removeObjVar(mount, OBJVAR_MOUNTABLE_PREPARED);
            int status = couldPetBeMadeMountable(mount);
            setObjVar(self, OBJVAR_MOUNTABILITY_STATUS, status);
            if (status != MSC_CREATURE_MOUNTABLE)
            {
                return failSetup(self, "mountability", SETUP_ABORT);
            }
            if (!makePetMountable(mount))
            {
                return failSetup(self, "makeMountable", SETUP_RETRY);
            }
        }
        if (!hasObjVar(mount, OBJVAR_MOUNTABLE_PREPARED))
        {
            vehicle.initializeVehicle(mount);
            setObjVar(mount, OBJVAR_MOUNTABLE_PREPARED, true);
        }
        dictionary token = setup_sequence.begin(self, mount, getRecordedControlDevice(self), setup_sequence.MOUNT);
        messageTo(self, "mountPreparedPair", token, SETUP_RETRY_DELAY, false);
        return SETUP_PENDING;
    }

    public boolean ready(obj_id self, int row) throws InterruptedException
    {
        String group = dataTableGetString(WEAPONS, row, "cooldown_group");
        return getGameTime() >= utils.getFloatScriptVar(self, SHOT + group)
                && getCooldownTimeLeft(self, getStringCrc(group)) <= 0.0f;
    }

    public int weaponRow(String id) throws InterruptedException
    {
        if (dataTableOpen(WEAPONS))
        {
            for (int row = 0; row < dataTableGetNumRows(WEAPONS); row++)
            {
                if (id.equals(dataTableGetString(WEAPONS, row, "weapon_id")))
                {
                    return row;
                }
            }
        }
        return -1;
    }

    public boolean canFire(obj_id self, obj_id target) throws InterruptedException
    {
        return canDriveMountedPair(self) && hasObjVar(self, OBJVAR_SETUP_COMPLETE)
                && isMountCandidate(getRecordedMount(self))
                && isBasiliskVehicle(self, getRecordedMount(self)) && ai_lib.isInCombat(self) && !aiIsTethered(self)
                && isIdValid(target) && exists(target) && !isDead(target) && pvpCanAttack(self, target)
                && getDistance(self, target) <= 64.0f && canSee(self, target);
    }

    public void attack(obj_id target) throws InterruptedException
    {
        obj_id self = getSelf();
        if (!canFire(self, target))
        {
            return; // Never fall through to rifle playback or on-foot mount guns.
        }
        int missile = weaponRow("basilisk_missile");
        int laser = weaponRow("basilisk_laser");
        int row = missile >= 0 && ready(self, missile) ? missile : laser;
        if (row >= 0 && ready(self, row))
        {
            faceTo(self, target);
            queueCommand(self, getStringCrc(dataTableGetString(WEAPONS, row, "command").toLowerCase()),
                    target, "", COMMAND_PRIORITY_DEFAULT);
        }
    }

    public void move(obj_id target) throws InterruptedException
    {
        // Stationary test encounter: do not chase or retreat with the vehicle.
        if (isIdValid(target) && exists(target))
        {
            faceTo(getSelf(), target);
        }
    }

    public int npcBasiliskLaser(obj_id self, obj_id target, String params, float defaultTime) throws InterruptedException
    {
        return fire(self, target, "basilisk_laser", params);
    }

    public int npcBasiliskMissile(obj_id self, obj_id target, String params, float defaultTime) throws InterruptedException
    {
        return fire(self, target, "basilisk_missile", params);
    }

    public int fire(obj_id self, obj_id target, String id, String params) throws InterruptedException
    {
        int row = weaponRow(id);
        if (row < 0 || !canFire(self, target))
        {
            return SCRIPT_OVERRIDE;
        }
        String group = dataTableGetString(WEAPONS, row, "cooldown_group");
        // Native queue may already own this command's cooldown by dispatch time.
        // The accepted-shot fence also rejects duplicate queued callbacks.
        if (getGameTime() < utils.getFloatScriptVar(self, SHOT + group)
                || !combatStandardAction(dataTableGetString(WEAPONS, row, "combat_action"), self, target, params, "", ""))
        {
            return SCRIPT_OVERRIDE;
        }
        utils.setScriptVar(self, SHOT + group, getGameTime() + dataTableGetFloat(WEAPONS, row, "cooldown_seconds"));
        if (!canDriveMountedPair(self) || !hasObjVar(self, OBJVAR_SETUP_COMPLETE)
                || !isMountCandidate(getRecordedMount(self))
                || !isBasiliskVehicle(self, getRecordedMount(self)) || !exists(target))
        {
            // A synchronous rider death/dismount must not emit a late bolt.
            // A killing hit is still a shot: target death alone must not hide it.
            return SCRIPT_CONTINUE;
        }
        obj_id mount = getRecordedMount(self);
        obj_id anchor = getClosestPlayer(getLocation(mount));
        if (!isIdValid(anchor) || !exists(anchor) || !isPlayer(anchor) || getDistance(mount, anchor) > 128.0f)
        {
            return SCRIPT_CONTINUE; // Damage does not depend on a spectator.
        }
        for (int barrel = 0; barrel < dataTableGetNumRows(WEAPONS); barrel++)
        {
            if (id.equals(dataTableGetString(WEAPONS, barrel, "weapon_id")))
            {
                createClientProjectileObjectToObject(anchor, dataTableGetString(WEAPONS, barrel, "projectile_template"),
                        mount, dataTableGetString(WEAPONS, barrel, "origin_hardpoint"), target, "root",
                        dataTableGetFloat(WEAPONS, barrel, "projectile_speed"), 3.0f, false, 0, 0, 0, 0);
            }
        }
        return SCRIPT_CONTINUE;
    }

    public void cleanupOwnedMount(obj_id rider, obj_id mount) throws InterruptedException
    {
        if (isDead(rider))
        {
            destroyObject(mount);
        }
        else
        {
            removeObjVar(mount, callable.OBJVAR_CALLABLE_CONTROL_DEVICE);
            setObjVar(rider, PRESERVED, mount);
        }
    }

    public int OnDeath(obj_id self, obj_id killer, obj_id corpse) throws InterruptedException
    {
        int result = super.OnDeath(self, killer, corpse);
        obj_id kept = getObjIdObjVar(self, PRESERVED);
        if (isOwnedAuxiliary(self, kept, ROLE_MOUNT))
        {
            destroyObject(kept);
            removeObjVar(self, PRESERVED);
        }
        return result;
    }
}
