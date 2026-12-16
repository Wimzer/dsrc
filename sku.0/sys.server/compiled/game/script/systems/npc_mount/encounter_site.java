package script.systems.npc_mount;

import script.*;
import script.library.*;

// Separate POI-egg owner. No patrol profile, route, GCW selection or squad slots.
public class encounter_site extends script.base_script
{
    public static final String TABLE = "datatables/npc_mount/encounter_sites.iff";
    public static final String RIDER = "npcMountEncounter.rider";
    public static final String MOUNT = "npcMountEncounter.mount";
    public static final String GENERATION = "npcMountEncounter.generation";
    public static final String NEXT = "npcMountEncounter.nextSpawn";

    public int OnAttach(obj_id self) throws InterruptedException
    {
        return OnInitialize(self);
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        if (hasScript(self, "poi.exterior_spawner.exterior_spawner"))
        {
            detachScript(self, "poi.exterior_spawner.exterior_spawner");
        }
        int row = siteRow(self);
        if (row >= 0 && "transport".equals(dataTableGetString(TABLE, row, "kind")))
        {
            if (!hasScript(self, "systems.npc_mount.transport_site"))
            {
                attachScript(self, "systems.npc_mount.transport_site");
            }
            else
            {
                messageTo(self, "transportInitialize", null, 0.0f, true);
            }
            return SCRIPT_CONTINUE;
        }
        if (getGameTime() < getIntObjVar(self, NEXT))
        {
            messageTo(self, "spawnEncounter", null, getIntObjVar(self, NEXT) - getGameTime(), false);
        }
        else
        {
            if (hasObjVar(self, RIDER) && riderUnavailable(getObjIdObjVar(self, RIDER))
                    && !hasObjVar(self, NEXT))
            {
                encounterRiderLost(self, null);
            }
            else
            {
                spawnEncounter(self, null);
            }
        }
        return SCRIPT_CONTINUE;
    }

    public int siteRow(obj_id self) throws InterruptedException
    {
        if (!dataTableOpen(TABLE))
        {
            return -1;
        }
        int selected = -1;
        for (int row = 0; row < dataTableGetNumRows(TABLE); row++)
        {
            if (self.toString().equals(dataTableGetString(TABLE, row, "spawner")))
            {
                if (selected >= 0)
                {
                    return -1;
                }
                selected = row;
            }
        }
        return selected;
    }

    public int spawnEncounter(obj_id self, dictionary params) throws InterruptedException
    {
        int row = siteRow(self);
        if (row < 0 || dataTableGetInt(TABLE, row, "enabled") != 1
                || !"basilisk".equals(dataTableGetString(TABLE, row, "kind"))
                || !"naboo".equals(getLocation(self).area) || getGameTime() < getIntObjVar(self, NEXT))
        {
            return SCRIPT_CONTINUE; // Disabled placeholder is not a world-origin spawn.
        }
        String invulnerable = dataTableGetString(TABLE, row, "invulnerable");
        String attacks = dataTableHasColumn(TABLE, "rider_attacks")
                ? dataTableGetString(TABLE, row, "rider_attacks") : "";
        if (!mounted_attacks.valid(attacks, false))
        {
            squad_monitor.event(self, "encounterSpawnRejected", "reason=mountedAttackProfile profile=" + attacks);
            return SCRIPT_CONTINUE;
        }
        if (!"none".equals(invulnerable) && !"vehicle".equals(invulnerable) && !"rider".equals(invulnerable))
        {
            return SCRIPT_CONTINUE; // Reject a bad protection policy before creating either actor.
        }
        obj_id previous = getObjIdObjVar(self, RIDER);
        if (!riderUnavailable(previous))
        {
            return SCRIPT_CONTINUE; // Also preserves a dismounted living rider/vehicle.
        }
        obj_id previousMount = getObjIdObjVar(self, MOUNT);
        if (isIdValid(previousMount) && exists(previousMount) && hasObjVar(previousMount, mount_candidate.SELF_DESTRUCT_AT))
        {
            messageTo(previousMount, "basiliskSelfDestruct", null, 0.0f, true);
            return SCRIPT_CONTINUE;
        }
        if (isIdValid(previous) && !exists(previous) && isIdValid(previousMount) && exists(previousMount))
        {
            // Missing is not proof of death. Keep the old vehicle rather than
            // accumulating a second pair after a non-death rider removal.
            return SCRIPT_CONTINUE;
        }
        location at = new location(dataTableGetFloat(TABLE, row, "x"), dataTableGetFloat(TABLE, row, "y"),
                dataTableGetFloat(TABLE, row, "z"), dataTableGetString(TABLE, row, "planet"));
        if (!at.area.equals(getLocation(self).area) || isIdValid(getLocation(self).cell))
        {
            return SCRIPT_CONTINUE;
        }
        int generation = getIntObjVar(self, GENERATION) + 1;
        obj_id rider = create.object(dataTableGetString(TABLE, row, "rider_creature"), at,
                dataTableGetInt(TABLE, row, "level"));
        if (!isIdValid(rider))
        {
            return SCRIPT_CONTINUE;
        }
        if (!actor_ai.install(rider))
        {
            destroyObject(rider);
            return SCRIPT_CONTINUE;
        }
        // Raw vehicle template: do not initialize it from the creature basilisk row.
        obj_id mount = createObject(dataTableGetString(TABLE, row, "mount_template"), at);
        if (!isIdValid(mount))
        {
            destroyObject(rider);
            return SCRIPT_CONTINUE;
        }
        setObjVar(self, GENERATION, generation);
        setObjVar(self, RIDER, rider);
        setObjVar(self, MOUNT, mount);
        create.addDestroyMessage(rider, "encounterRiderLost", 3, self);
        create.addDestroyMessage(mount, "encounterMountLost", 3, self);
        setObjVar(rider, "npcMountEncounter.owner", self);
        setObjVar(rider, mounted_attacks.PROFILE, attacks);
        setObjVar(rider, GENERATION, generation);
        setObjVar(rider, "npcMountEncounter.kind", "basilisk");
        setObjVar(rider, mount_candidate.INVULNERABLE, invulnerable);
        setObjVar(mount, mount_candidate.INVULNERABLE, invulnerable);
        setObjVar(rider, "npcMount.riderSpawner", self.toString());
        setObjVar(rider, "npcMount.mountSpawner", self.toString());
        setObjVar(rider, "npcMount.controlDeviceTemplate", dataTableGetString(TABLE, row, "device_template"));
        setObjVar(rider, mounted_rider.OBJVAR_MOUNT, mount);
        setObjVar(mount, "npcMount.mountSpawner", self.toString());
        setObjVar(mount, mounted_rider.OBJVAR_AUXILIARY_OWNER, rider);
        setObjVar(mount, mounted_rider.OBJVAR_AUXILIARY_ROLE, mounted_rider.ROLE_MOUNT);
        setYaw(rider, dataTableGetFloat(TABLE, row, "yaw"));
        setYaw(mount, dataTableGetFloat(TABLE, row, "yaw"));
        setObjVar(rider, "SENTINEL", 1);
        ai_lib.setDefaultCalmBehavior(rider, ai_lib.BEHAVIOR_SENTINEL);
        attachScript(rider, "systems.npc_mount.basilisk_rider");
        attachScript(mount, mounted_rider.SCRIPT_MOUNT_CANDIDATE);
        squad_monitor.event(self, "encounterSpawn", "kind=basilisk rider=" + rider + " mount=" + mount + " generation=" + generation);
        return SCRIPT_CONTINUE;
    }

    public int encounterRiderLost(obj_id self, dictionary params) throws InterruptedException
    {
        obj_id rider = getObjIdObjVar(self, RIDER);
        if (!riderUnavailable(rider))
        {
            return SCRIPT_CONTINUE; // A stale callback cannot retire the next rider.
        }
        int row = siteRow(self);
        if (row >= 0 && getGameTime() >= getIntObjVar(self, NEXT))
        {
            int delay = Math.max(1, dataTableGetInt(TABLE, row, "respawn_seconds"));
            setObjVar(self, NEXT, getGameTime() + delay);
            squad_monitor.event(self, "encounterLoss", "rider=" + rider + " nextSpawn=" + getIntObjVar(self, NEXT));
            messageTo(self, "spawnEncounter", null, delay, false);
        }
        return SCRIPT_CONTINUE;
    }

    public int encounterMountLost(obj_id self, dictionary params) throws InterruptedException
    {
        return encounterRiderLost(self, params); // Safe if mount cleanup reaches the site before rider notification.
    }

    public boolean riderUnavailable(obj_id rider) throws InterruptedException
    {
        return !isIdValid(rider) || !exists(rider) || isDead(rider)
                || hasObjVar(rider, mount_candidate.RIDER_LOST);
    }

    public int spawnNpcs(obj_id self, dictionary params) throws InterruptedException
    {
        return SCRIPT_OVERRIDE;
    }
}
