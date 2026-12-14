package script.systems.npc_mount;

import script.*;
import script.library.*;

public class basilisk_rider extends mounted_sandtrooper
{
    public static final String WEAPONS = "datatables/npc_mount/mount_weapons.iff";
    public static final String PRESERVED = "npcMountEncounter.preservedVehicle";
    public static final String SHOT = "npcMountEncounter.nextShot.";
    public static final String VOLLEY_DIAGNOSTICS = "npcMountEncounter.volleyDiagnostics";
    public static final int VOLLEY_DIAGNOSTIC_LIMIT = 128;
    public static final String ON_FOOT = "npcMountEncounter.onFoot";
    public static final String FOOT_PLACED = "npcMountEncounter.footPlaced";
    public static final String WRECK_MOUNT = "npcMountEncounter.wreckMount";

    public int OnAttach(obj_id self) throws InterruptedException
    {
        prepareRider(self);
        return super.OnAttach(self);
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        obj_id mount = hasObjVar(self, WRECK_MOUNT) ? getObjIdObjVar(self, WRECK_MOUNT) : getRecordedMount(self);
        if (isIdValid(mount) && exists(mount)
                && (hasObjVar(mount, mount_candidate.WRECK) || isDisabled(mount)))
        {
            dictionary d = new dictionary();
            d.put("mount", mount);
            basiliskVehicleDisabled(self, d);
        }
        prepareRider(self);
        return super.OnInitialize(self);
    }

    public void prepareRider(obj_id self) throws InterruptedException
    {
        setObjVar(self, "npcMountEncounter.kind", "basilisk");
        setInvulnerable(self, "rider".equals(getStringObjVar(self, mount_candidate.INVULNERABLE))
                && !hasObjVar(self, ON_FOOT) && !hasObjVar(self, OBJVAR_RETIRED));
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

    public void applyDismountedPatrolView(obj_id self) throws InterruptedException
    {
        super.applyDismountedPatrolView(self);
        if (!isIdValid(getMountId(self)))
        {
            setInvulnerable(self, false);
        }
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
        return fireRejection(self, target).length() == 0;
    }

    public String fireRejection(obj_id self, obj_id target) throws InterruptedException
    {
        if (!isIdValid(self) || !exists(self) || !canDriveMountedPair(self)
                || !hasObjVar(self, OBJVAR_SETUP_COMPLETE) || !isMountCandidate(getRecordedMount(self))
                || !isBasiliskVehicle(self, getRecordedMount(self)) || !ai_lib.isInCombat(self) || aiIsTethered(self))
        {
            return "state";
        }
        if (!isIdValid(target) || !exists(target) || isDead(target) || !pvpCanAttack(self, target))
        {
            return "state_target";
        }
        if (getDistance(self, target) > 64.0f)
        {
            return "range";
        }
        return canSee(self, target) ? "" : "los";
    }

    public obj_id projectileAnchor(obj_id self) throws InterruptedException
    {
        obj_id mount = getRecordedMount(self);
        if (!isIdValid(mount) || !exists(mount))
        {
            return null;
        }
        obj_id anchor = getClosestPlayer(getLocation(mount));
        return isIdValid(anchor) && exists(anchor) && isPlayer(anchor) && getDistance(mount, anchor) <= 128.0f
                ? anchor : null;
    }

    // Requested test diagnostics only: no timer, no persistent budget, no combat
    // decisions depend on logging. The final permitted record names the cap.
    public void volleyDiagnostic(obj_id self, obj_id target, String id, int row, String phase,
            boolean accepted, String reason, String queueResult, obj_id anchor, String projectileResult) throws InterruptedException
    {
        try
        {
            int count = utils.getIntScriptVar(self, VOLLEY_DIAGNOSTICS);
            if (count >= VOLLEY_DIAGNOSTIC_LIMIT)
            {
                return;
            }
            utils.setScriptVar(self, VOLLEY_DIAGNOSTICS, count + 1);
            String hardpoints = "";
            String templates = "";
            for (int barrel = 0; row >= 0 && barrel < dataTableGetNumRows(WEAPONS); barrel++)
            {
                if (id.equals(dataTableGetString(WEAPONS, barrel, "weapon_id")))
                {
                    hardpoints += (hardpoints.length() == 0 ? "" : ",") + dataTableGetString(WEAPONS, barrel, "origin_hardpoint");
                    String template = dataTableGetString(WEAPONS, barrel, "projectile_template");
                    if (templates.indexOf(template) < 0)
                    {
                        templates += (templates.length() == 0 ? "" : ",") + template;
                    }
                }
            }
            if ("queue".equals(phase))
            {
                anchor = projectileAnchor(self);
            }
            squad_monitor.event(getObjIdObjVar(self, "npcMountEncounter.owner"), "basiliskVolley",
                    "rider=" + self + " mount=" + getRecordedMount(self) + " target=" + target
                    + " weapon_id=" + id + " command=" + (row >= 0 ? dataTableGetString(WEAPONS, row, "command") : "none")
                    + " phase=" + phase + " accepted=" + accepted + " reason=" + reason
                    + " queue_result=" + queueResult + " hardpoints=" + hardpoints
                    + " projectile_template=" + templates + " anchor_found=" + isIdValid(anchor) + " anchor_player=" + anchor
                    + " projectile_result=" + projectileResult + " diagnostic=" + (count + 1) + "/" + VOLLEY_DIAGNOSTIC_LIMIT
                    + (count + 1 == VOLLEY_DIAGNOSTIC_LIMIT ? " limit_reached=true" : ""));
        }
        catch (Exception ignored)
        {
            // An unavailable logger must not reject damage, queueing or playback.
        }
    }

    public void attack(obj_id target) throws InterruptedException
    {
        obj_id self = getSelf();
        if (hasObjVar(self, ON_FOOT))
        {
            super.attack(target); // Normal weapon, stock creature_combat.
            return;
        }
        String[] priority = {"basilisk_missile", "basilisk_laser"};
        for (String id : priority)
        {
            int row = weaponRow(id);
            String reason = row < 0 ? "weapon_data" : fireRejection(self, target);
            if (reason.length() > 0)
            {
                volleyDiagnostic(self, target, id, row, "queue", false, reason, "not_queued", null, "not_attempted");
                if (row < 0)
                {
                    continue;
                }
                return;
            }
            if (!ready(self, row))
            {
                volleyDiagnostic(self, target, id, row, "queue", false, "cooldown", "not_queued", null, "not_attempted");
                continue;
            }
            faceTo(self, target);
            boolean queued = queueCommand(self, getStringCrc(dataTableGetString(WEAPONS, row, "command").toLowerCase()),
                    target, "", COMMAND_PRIORITY_DEFAULT);
            volleyDiagnostic(self, target, id, row, "queue", queued, "command_queue", "" + queued, null,
                    queued ? "pending_dispatch" : "not_attempted");
            return;
        }
    }

    public void move(obj_id target) throws InterruptedException
    {
        if (hasObjVar(getSelf(), ON_FOOT))
        {
            super.move(target);
            return;
        }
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
        String rejection = row < 0 ? "weapon_data" : fireRejection(self, target);
        if (rejection.length() > 0)
        {
            volleyDiagnostic(self, target, id, row, "dispatch", false, rejection, "dispatched", null, "not_attempted");
            return SCRIPT_OVERRIDE;
        }
        String group = dataTableGetString(WEAPONS, row, "cooldown_group");
        // Native queue may already own this command's cooldown by dispatch time.
        // The accepted-shot fence also rejects duplicate queued callbacks.
        if (getGameTime() < utils.getFloatScriptVar(self, SHOT + group))
        {
            volleyDiagnostic(self, target, id, row, "dispatch", false, "cooldown", "dispatched", null, "not_attempted");
            return SCRIPT_OVERRIDE;
        }
        if (!combatStandardAction(dataTableGetString(WEAPONS, row, "combat_action"), self, target, params, "", ""))
        {
            volleyDiagnostic(self, target, id, row, "dispatch", false, "combat_action", "dispatched", null, "not_attempted");
            return SCRIPT_OVERRIDE;
        }
        utils.setScriptVar(self, SHOT + group, getGameTime() + dataTableGetFloat(WEAPONS, row, "cooldown_seconds"));
        if (!canDriveMountedPair(self) || !hasObjVar(self, OBJVAR_SETUP_COMPLETE)
                || !isMountCandidate(getRecordedMount(self))
                || !isBasiliskVehicle(self, getRecordedMount(self)) || !exists(target))
        {
            // A synchronous rider death/dismount must not emit a late bolt.
            // A killing hit is still a shot: target death alone must not hide it.
            volleyDiagnostic(self, target, id, row, "dispatch", true, "state_after_action", "dispatched", null, "not_attempted");
            return SCRIPT_CONTINUE;
        }
        obj_id mount = getRecordedMount(self);
        obj_id anchor = projectileAnchor(self);
        if (!isIdValid(anchor))
        {
            volleyDiagnostic(self, target, id, row, "dispatch", true, "no_anchor", "dispatched", null, "not_attempted");
            return SCRIPT_CONTINUE; // Damage does not depend on a spectator.
        }
        String projectileResult = "";
        for (int barrel = 0; barrel < dataTableGetNumRows(WEAPONS); barrel++)
        {
            if (id.equals(dataTableGetString(WEAPONS, barrel, "weapon_id")))
            {
                boolean sent = createClientProjectileObjectToObject(anchor, dataTableGetString(WEAPONS, barrel, "projectile_template"),
                        mount, dataTableGetString(WEAPONS, barrel, "origin_hardpoint"), target, "root",
                        dataTableGetFloat(WEAPONS, barrel, "projectile_speed"), 3.0f, false, 0, 0, 0, 0);
                projectileResult += (projectileResult.length() == 0 ? "" : ",")
                        + dataTableGetString(WEAPONS, barrel, "origin_hardpoint") + ":" + sent;
            }
        }
        volleyDiagnostic(self, target, id, row, "dispatch", true, "combat_action", "dispatched", anchor, projectileResult);
        return SCRIPT_CONTINUE;
    }

    public void cleanupOwnedMount(obj_id rider, obj_id mount) throws InterruptedException
    {
        if (hasObjVar(mount, mount_candidate.WRECK))
        {
            // Disabled vehicle owns its one-second explosion display/cleanup.
            // Never turn a killed droid into the empty-droid countdown.
            removeObjVar(mount, callable.OBJVAR_CALLABLE_CONTROL_DEVICE);
            return;
        }
        removeObjVar(mount, callable.OBJVAR_CALLABLE_CONTROL_DEVICE);
        setObjVar(rider, PRESERVED, mount);
        if (hasObjVar(rider, mount_candidate.RIDER_LOST))
        {
            if (isDead(mount) || ai_lib.isIncapacitated(mount))
            {
                destroyObject(mount);
                return;
            }
            if (!hasObjVar(mount, mount_candidate.SELF_DESTRUCT_AT))
            {
                setObjVar(mount, mount_candidate.SELF_DESTRUCT_AT, getCalendarTime() + 10);
                setObjVar(mount, "npcMountEncounter.owner", getObjIdObjVar(rider, "npcMountEncounter.owner"));
                setInvulnerable(mount, "vehicle".equals(getStringObjVar(mount, mount_candidate.INVULNERABLE)));
                pvpSetAttackableOverride(mount, true);
                messageTo(mount, "basiliskSelfDestruct", null, 10.0f, true);
            }
        }
    }

    public void notifyRiderLost(obj_id self) throws InterruptedException
    {
        setObjVar(self, mount_candidate.RIDER_LOST, true);
        obj_id owner = getObjIdObjVar(self, "npcMountEncounter.owner");
        if (isIdValid(owner) && exists(owner))
        {
            messageTo(owner, "encounterRiderLost", null, 0.0f, true);
        }
    }

    public int basiliskVehicleDisabled(obj_id self, dictionary params) throws InterruptedException
    {
        obj_id mount = params == null ? getObjIdObjVar(self, WRECK_MOUNT) : params.getObjId("mount");
        if (!isIdValid(mount) || !exists(mount) || !isOwnedAuxiliary(self, mount, ROLE_MOUNT)
                || (!hasObjVar(mount, mount_candidate.WRECK) && !isDisabled(mount)))
        {
            return SCRIPT_CONTINUE;
        }
        setObjVar(self, WRECK_MOUNT, mount);
        setObjVar(self, ON_FOOT, true); // Durable before native detach/cleanup.
        setObjVar(self, OBJVAR_RETIRED, true);
        setup_sequence.clear(self);
        if (getMountId(self) == mount)
        {
            dismountCreature(self);
            if (getMountId(self) == mount)
            {
                messageTo(self, "basiliskVehicleDisabled", params, 0.5f, true);
                return SCRIPT_CONTINUE;
            }
        }
        // The rider is now detached, including when placement needs a retry.
        setInvulnerable(self, false);
        pvpSetAttackableOverride(self, true);
        if (!hasObjVar(self, FOOT_PLACED) && !isDead(self) && !ai_lib.isIncapacitated(self))
        {
            location origin = getLocation(mount);
            location clear = null;
            // Four small, collision-screened searches beside the 8.8m hull;
            // never drop the rider at the vehicle centre or into a building.
            for (int side = 0; side < 4 && clear == null; side++)
            {
                double yaw = Math.toRadians(getYaw(mount) + side * 90.0f);
                location lower = new location(origin);
                lower.x += (float)Math.cos(yaw) * 7.0f - 0.75f;
                lower.z -= (float)Math.sin(yaw) * 7.0f + 0.75f;
                location upper = new location(lower);
                upper.x += 1.5f;
                upper.z += 1.5f;
                clear = getGoodLocationAvoidCollidables(1.0f, 1.0f, lower, upper, false, false, 0.5f);
            }
            if (clear == null || !setLocation(self, clear))
            {
                messageTo(self, "basiliskVehicleDisabled", params, 1.0f, true);
                return SCRIPT_CONTINUE;
            }
            setObjVar(self, FOOT_PLACED, true);
        }
        cleanupAuxiliaries(self, false, false);
        obj_id attacker = getObjIdObjVar(mount, "npcMountEncounter.wreckAttacker");
        if (!isDead(self) && !ai_lib.isIncapacitated(self) && isIdValid(attacker)
                && exists(attacker) && !isDead(attacker) && pvpCanAttack(self, attacker))
        {
            if (ai_lib.isInCombat(self))
            {
                addHate(self, attacker, 1);
            }
            else
            {
                startCombat(self, attacker);
            }
        }
        return SCRIPT_CONTINUE;
    }

    public int OnIncapacitated(obj_id self, obj_id killer) throws InterruptedException
    {
        notifyRiderLost(self);
        return super.OnIncapacitated(self, killer);
    }

    public int OnDeath(obj_id self, obj_id killer, obj_id corpse) throws InterruptedException
    {
        notifyRiderLost(self);
        int result = super.OnDeath(self, killer, corpse);
        obj_id kept = getObjIdObjVar(self, PRESERVED);
        if (isOwnedAuxiliary(self, kept, ROLE_MOUNT))
        {
            cleanupOwnedMount(self, kept);
        }
        return result;
    }
}
