package script.systems.npc_mount;

import script.*;
import script.library.ai_lib;
import script.library.callable;
import script.library.create;
import script.library.gcw;
import script.library.utils;

// Group spawn/GCW owner. Inherited squad coordinator remains movement/state owner.
public class patrol_site extends squad_coordinator
{
    public static final String SITES = "datatables/npc_mount/patrol_sites.iff";
    public static final String FACTIONS = "datatables/npc_mount/faction_patrols.iff";
    public static final String SITE = "npcMountPatrol.site";
    public static final String GROUP_GENERATION = "npcMountPatrol.generation";
    public static final String FACTION = "npcMountPatrol.faction";
    public static final String DESIRED = "npcMountPatrol.desiredFaction";
    public static final String NEXT_CHECK = "npcMountPatrol.nextCheck";
    public static final String NEXT_SPAWN = "npcMountPatrol.nextSpawn";
    public static final String MOUNT = "npcMountPatrol.mount";
    public static final String DEVICE = "npcMountPatrol.device";
    public static final String OVERRIDE_STARTED = "npcMountPatrol.overrideStarted";
    public static final int GCW_SECONDS = 600;

    public patrol_site()
    {
    }

    public int OnAttach(obj_id self) throws InterruptedException
    {
        initializeSite(self);
        return SCRIPT_CONTINUE;
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        initializeSite(self);
        return SCRIPT_CONTINUE;
    }

    public int spawnNpcs(obj_id self, dictionary p) throws InterruptedException
    {
        return SCRIPT_OVERRIDE; // A stock callback queued before detach has no factory.
    }

    public void initializeSite(obj_id self) throws InterruptedException
    {
        // Test delay is local to this loaded site, not to each spawned group.
        // Retain it on script reinitialization; a server restart starts a new test.
        if (!utils.hasScriptVar(self, OVERRIDE_STARTED))
        {
            utils.setScriptVar(self, OVERRIDE_STARTED, getGameTime());
        }
        if (hasScript(self, "poi.exterior_spawner.exterior_spawner"))
        {
            detachScript(self, "poi.exterior_spawner.exterior_spawner");
        }
        utils.removeScriptVar(self, SCRIPTVAR_ACTIVE);
        utils.setScriptVar(self, squad_monitor.SCRIPTVAR_TOKEN,
                utils.getIntScriptVar(self, squad_monitor.SCRIPTVAR_TOKEN) + 1);
        if (!loadProfile(self))
        {
            cleanupGroup(self);
            squad_monitor.event(self, "siteDisabled", "reason=" + getStringObjVar(self, OBJVAR_FAILURE));
            return;
        }
        if (!hasObjVar(self, squad_binding.SITE_ACTORS) && getGameTime() >= getIntObjVar(self, NEXT_SPAWN))
        {
            spawnGroup(self);
        }
        else
        {
            // Refresh table selection on reload too; the heartbeat still owns calm replacement.
            controllingFaction(self);
        }
        activateSquad(self);
    }

    public int siteRow(obj_id self) throws InterruptedException
    {
        if (!dataTableOpen(SITES))
        {
            return -1;
        }
        location at = getLocation(self);
        int selected = -1;
        for (int row = 0; row < dataTableGetNumRows(SITES); row++)
        {
            if (self.toString().equals(dataTableGetString(SITES, row, "spawner")))
            {
                if (selected >= 0 || at == null || isIdValid(at.cell)
                        || !at.area.equals(dataTableGetString(SITES, row, "planet")))
                {
                    return -1;
                }
                selected = row;
            }
        }
        return selected;
    }

    public boolean loadProfile(obj_id self) throws InterruptedException
    {
        utils.removeScriptVar(self, SCRIPTVAR_ROUTE);
        int row = siteRow(self);
        if (row < 0)
        {
            fail(self, "siteConfiguration");
            return false;
        }
        int count = 1 + dataTableGetInt(SITES, row, "escortCount");
        float rear = dataTableGetFloat(SITES, row, "rearDistance");
        float lateral = dataTableGetFloat(SITES, row, "lateralDistance");
        float spacing = dataTableGetFloat(SITES, row, "rowSpacing");
        float radius = dataTableGetFloat(SITES, row, "assemblyRadius");
        int delay = dataTableGetInt(SITES, row, "respawnSeconds");
        if (count < 2 || count > squad_state.MAX_ROLE_COUNT || !(rear > 0 && rear <= 64)
                || !(lateral > 0 && lateral <= 16) || !(spacing > 0 && spacing <= 64)
                || !(radius > 0 && radius <= 64) || delay < 1 || delay > 86400)
        {
            fail(self, "siteFormation");
            return false;
        }
        String name = dataTableGetString(SITES, row, "site");
        String routeName = dataTableGetString(SITES, row, "route");
        location assembly = getLocation(self);
        assembly.y = getHeightAtLocation(assembly.x, assembly.z);
        location[] route = loadRoute(routeName, assembly);
        if (!nonempty(name) || route == null || routeName.startsWith("pending_"))
        {
            fail(self, "awaitingRouteApproval");
            return false; // No spawn, timer or guessed default route.
        }
        setObjVar(self, SITE, name);
        setObjVar(self, OBJVAR_PROFILE, name);
        setObjVar(self, OBJVAR_MEMBER_COUNT, count);
        setObjVar(self, OBJVAR_LEADER_SPAWNER, self.toString());
        for (int role = 1; role < count; role++)
        {
            setObjVar(self, PREFIX + "escort" + role + "Spawner", self.toString());
        }
        setObjVar(self, OBJVAR_ROUTE_NAME, routeName);
        setObjVar(self, OBJVAR_ASSEMBLY, assembly);
        setObjVar(self, OBJVAR_ASSEMBLY_RADIUS, radius);
        setObjVar(self, OBJVAR_REAR_DISTANCE, rear);
        setObjVar(self, OBJVAR_LATERAL_DISTANCE, lateral);
        setObjVar(self, PREFIX + "rowSpacing", spacing);
        utils.setScriptVar(self, SCRIPTVAR_ROUTE, route);
        utils.removeScriptVar(self, SCRIPTVAR_SECTIONS);
        utils.setScriptVar(self, SCRIPTVAR_SECTIONS_NONE, 1);
        removeObjVar(self, OBJVAR_FAILURE);
        return true;
    }

    public String controllingFaction(obj_id self) throws InterruptedException
    {
        int row = siteRow(self);
        String region = row < 0 ? null : dataTableGetString(SITES, row, "gcwRegion");
        if (region == null || region.length() == 0 || "lookup".equals(region))
        {
            region = gcw.getGcwRegion(self);
        }
        boolean resolved = region != null && region.length() > 0;
        if (!resolved)
        {
            squad_monitor.event(self, "gcwRegionUnresolved", "site=" + getStringObjVar(self, SITE)
                    + " planet=" + getLocation(self).area + " fallback=imperialTie");
        }
        int imperial = resolved ? getGcwImperialScorePercentile(region) : 50;
        String faction = imperial >= 50 ? "imperial" : "rebel";
        // Table-only test override: empty/invalid values use GCW, regardless of stale test objvars.
        String override = row < 0 ? null : dataTableGetString(SITES, row, "forceFaction");
        int after = row < 0 ? 0 : Math.max(0, dataTableGetInt(SITES, row, "forceFactionAfter"));
        int elapsed = getGameTime() - utils.getIntScriptVar(self, OVERRIDE_STARTED);
        boolean configured = "imperial".equals(override) || "rebel".equals(override);
        boolean forced = configured && elapsed >= after;
        if (forced)
        {
            faction = override;
        }
        int next = configured && !forced ? Math.min(GCW_SECONDS, after - elapsed) : GCW_SECONDS;
        setObjVar(self, NEXT_CHECK, getGameTime() + Math.max(1, next));
        setObjVar(self, DESIRED, faction);
        squad_monitor.event(self, "gcwCheck", "region=" + region + " imperial=" + imperial
                + " rebel=" + (100 - imperial) + " faction=" + faction + " forced=" + (forced ? 1 : 0)
                + " source=" + (forced ? "override" : "gcw") + " forceAfter=" + after + " elapsed=" + elapsed);
        return faction;
    }

    public int factionRow(obj_id self, String faction) throws InterruptedException
    {
        if (!dataTableOpen(FACTIONS))
        {
            return -1;
        }
        int selected = -1;
        for (int row = 0; row < dataTableGetNumRows(FACTIONS); row++)
        {
            if (getLocation(self).area.equals(dataTableGetString(FACTIONS, row, "planet"))
                    && faction.equals(dataTableGetString(FACTIONS, row, "faction")))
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

    public obj_id createActor(obj_id self, String creature, location at) throws InterruptedException
    {
        return createActor(self, creature, at, null);
    }

    public obj_id createActor(obj_id self, String creature, location at, String template) throws InterruptedException
    {
        at.y = getHeightAtLocation(at.x, at.z);
        // createNpc is the stock explicit-template entry into createCreature.
        // Keep this species' creature data, but honor its mount-capable template.
        if (template != null && (!template.startsWith("object/mobile/") || !template.endsWith(".iff")))
        {
            return obj_id.NULL_ID;
        }
        obj_id actor = template == null ? create.object(creature, at, -1)
                : create.createNpc(creature, template.substring("object/mobile/".length()), at, -1);
        if (isIdValid(actor))
        {
            create.addDestroyMessage(actor, "siteDestroyed", 3, self);
            setObjVar(actor, "SENTINEL", 1);
            ai_lib.setDefaultCalmBehavior(actor, ai_lib.BEHAVIOR_SENTINEL);
        }
        return actor;
    }

    public void spawnGroup(obj_id self) throws InterruptedException
    {
        // Every entry point must respect the unselected-route gate and existing
        // ownership. A queued callback cannot create a second group.
        if (hasObjVar(self, squad_binding.SITE_ACTORS) || !loadProfile(self))
        {
            return;
        }
        String faction = controllingFaction(self);
        int row = factionRow(self, faction);
        if (row < 0)
        {
            fail(self, "factionConfiguration");
            setObjVar(self, NEXT_SPAWN, getGameTime() + 180);
            return;
        }
        int generation = getIntObjVar(self, GROUP_GENERATION) + 1;
        setObjVar(self, GROUP_GENERATION, generation);
        setObjVar(self, FACTION, faction);
        setObjVar(self, OBJVAR_GENERATION, generation);
        setObjVar(self, OBJVAR_STATE, squad_state.ASSEMBLING);
        setObjVar(self, OBJVAR_EPOCH, getIntObjVar(self, OBJVAR_EPOCH) + 1);
        removeObjVar(self, OBJVAR_CASUALTY);
        removeObjVar(self, OBJVAR_INTERRUPTED_STATE);
        removeObjVar(self, OBJVAR_ON_FOOT_LEADER);
        removeObjVar(self, NEXT_SPAWN);
        clearFormationHold(self);
        obj_id[] actors = new obj_id[memberCount(self)];
        for (int role = 0; role < actors.length; role++)
        {
            actors[role] = obj_id.NULL_ID;
        }
        setObjVar(self, squad_binding.SITE_ACTORS, actors);
        setObjVar(self, OBJVAR_MEMBERS, actors);
        setMask(self, OBJVAR_READY_MASK, 0);
        setMask(self, OBJVAR_COMBAT_MASK, 0);
        setMask(self, OBJVAR_RECOVERY_MASK, 0);
        setMask(self, OBJVAR_ASSEMBLED_MASK, 0);
        for (int role = 0; role < actors.length; role++)
        {
            location at = new location(getLocationObjVar(self, OBJVAR_ASSEMBLY));
            if (role > 0)
            {
                location offset = formationOffset(self, role);
                at.x += offset.x;
                at.z += offset.z;
            }
            obj_id actor = createActor(self, dataTableGetString(FACTIONS, row,
                    role == 0 ? "leaderCreature" : "escortCreature"), at);
            if (!isIdValid(actor))
            {
                retireGroup(self, "spawnFailed");
                return;
            }
            actors[role] = actor;
            setObjVar(self, squad_binding.SITE_ACTORS, actors);
            setObjVar(self, OBJVAR_MEMBERS, actors);
            setObjVar(actor, squad_binding.SITE_OWNER, self);
            setObjVar(actor, GROUP_GENERATION, generation);
            setObjVar(actor, squad_member.OBJVAR_PROFILE, getStringObjVar(self, SITE));
            setObjVar(actor, squad_member.OBJVAR_COORDINATOR, self);
            setObjVar(actor, squad_member.OBJVAR_SPAWNER, self.toString());
            setObjVar(actor, squad_member.OBJVAR_ROLE, role);
        }
        location mountAt = new location(getLocationObjVar(self, OBJVAR_ASSEMBLY));
        mountAt.x += 2;
        obj_id mount = createActor(self, dataTableGetString(FACTIONS, row, "mountCreature"), mountAt,
                dataTableGetString(FACTIONS, row, "mountTemplate"));
        if (!isIdValid(mount))
        {
            retireGroup(self, "mountSpawnFailed");
            return;
        }
        setObjVar(self, MOUNT, mount);
        obj_id leader = actors[0];
        setObjVar(mount, "npcMount.mountSpawner", self.toString());
        setObjVar(mount, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER, leader);
        setObjVar(mount, mounted_sandtrooper.OBJVAR_AUXILIARY_ROLE, mounted_sandtrooper.ROLE_MOUNT);
        setObjVar(leader, mounted_sandtrooper.OBJVAR_MOUNT, mount);
        setObjVar(leader, "npcMount.riderSpawner", self.toString());
        setObjVar(leader, "npcMount.mountSpawner", self.toString());
        setObjVar(leader, "npcMount.controlDeviceTemplate", dataTableGetString(FACTIONS, row, "mountDevice"));
        setObjVar(leader, mounted_sandtrooper.OBJVAR_PATROL_ROUTE, "");
        attachScript(mount, mounted_sandtrooper.SCRIPT_MOUNT_CANDIDATE);
        for (obj_id actor : actors)
        {
            attachScript(actor, "systems.npc_mount.squad_member");
        }
        attachScript(leader, "systems.npc_mount.mounted_sandtrooper");
        squad_monitor.event(self, "siteSpawn", "faction=" + faction + " members=" + actors.length + " generation=" + generation);
    }

    public boolean groupCalm(obj_id self) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, squad_binding.SITE_ACTORS);
        if (actors != null)
        {
            for (obj_id actor : actors)
            {
                if (isIdValid(actor) && exists(actor) && !isDead(actor)
                        && (ai_lib.isInCombat(actor) || aiIsTethered(actor) || ai_lib.isIncapacitated(actor)))
                {
                    return false;
                }
            }
        }
        obj_id mount = getObjIdObjVar(self, MOUNT);
        if (isIdValid(mount) && exists(mount) && (ai_lib.isInCombat(mount) || aiIsTethered(mount)))
        {
            return false;
        }
        // OnExitedCombat clears the combat flag before stock tether completion.
        // Retain the coordinator's per-survivor recovery gate across that gap.
        obj_id[] current = members(self);
        for (int role = 0; role < current.length; role++)
        {
            if (living(current[role]) && (squad_state.contains(mask(self, OBJVAR_COMBAT_MASK), role)
                    || squad_state.contains(mask(self, OBJVAR_RECOVERY_MASK), role)))
            {
                return false;
            }
        }
        return true;
    }

    public void trackDevice(obj_id self) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, squad_binding.SITE_ACTORS);
        if (actors == null || actors.length == 0)
        {
            return;
        }
        obj_id leader = actors[0];
        obj_id mount = getObjIdObjVar(self, MOUNT);
        obj_id device = isIdValid(leader) && exists(leader)
                ? getObjIdObjVar(leader, mounted_sandtrooper.OBJVAR_CONTROL_DEVICE) : null;
        if (!isIdValid(device) && isIdValid(mount) && exists(mount)
                && getObjIdObjVar(mount, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER) == leader)
        {
            device = callable.getCallableCD(mount);
        }
        if (isIdValid(device) && exists(device) && !isPlayer(device)
                && getObjIdObjVar(device, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER) == leader
                && mounted_sandtrooper.ROLE_CONTROL_DEVICE.equals(getStringObjVar(device, mounted_sandtrooper.OBJVAR_AUXILIARY_ROLE)))
        {
            setObjVar(self, DEVICE, device);
        }
    }

    public void cleanupGroup(obj_id self) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, squad_binding.SITE_ACTORS);
        if (actors == null || actors.length == 0)
        {
            return;
        }
        trackDevice(self);
        obj_id leader = actors[0];
        obj_id mount = getObjIdObjVar(self, MOUNT);
        obj_id device = getObjIdObjVar(self, DEVICE);
        setObjVar(self, OBJVAR_EPOCH, getIntObjVar(self, OBJVAR_EPOCH) + 1);
        clearFormationHold(self);
        removeObjVar(self, squad_binding.SITE_ACTORS);
        removeObjVar(self, OBJVAR_MEMBERS);
        removeObjVar(self, MOUNT);
        removeObjVar(self, DEVICE);
        for (obj_id actor : actors)
        {
            if (isIdValid(actor) && exists(actor) && !isDead(actor) && !isPlayer(actor)
                    && getObjIdObjVar(actor, squad_binding.SITE_OWNER) == self
                    && getIntObjVar(actor, GROUP_GENERATION) == getIntObjVar(self, GROUP_GENERATION))
            {
                destroyObject(actor);
            }
        }
        if (isIdValid(mount) && exists(mount) && !isPlayer(mount)
                && getObjIdObjVar(mount, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER) == leader
                && mounted_sandtrooper.ROLE_MOUNT.equals(getStringObjVar(mount, mounted_sandtrooper.OBJVAR_AUXILIARY_ROLE)))
        {
            destroyObject(mount);
        }
        if (isIdValid(device) && exists(device) && !isPlayer(device)
                && getObjIdObjVar(device, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER) == leader
                && mounted_sandtrooper.ROLE_CONTROL_DEVICE.equals(getStringObjVar(device, mounted_sandtrooper.OBJVAR_AUXILIARY_ROLE)))
        {
            callable.setCDCallable(device, null);
            destroyObject(device);
        }
    }

    public void retireGroup(obj_id self, String reason) throws InterruptedException
    {
        cleanupGroup(self);
        int row = siteRow(self);
        int delay = row < 0 ? 180 : dataTableGetInt(SITES, row, "respawnSeconds");
        setObjVar(self, NEXT_SPAWN, getGameTime() + delay);
        setState(self, squad_state.ASSEMBLING);
        squad_monitor.event(self, "siteRetired", "reason=" + reason + " nextSpawn=" + getIntObjVar(self, NEXT_SPAWN));
    }

    public void updateSite(obj_id self) throws InterruptedException
    {
        trackDevice(self);
        if (getGameTime() >= getIntObjVar(self, NEXT_CHECK))
        {
            controllingFaction(self);
        }
        obj_id[] actors = getObjIdArrayObjVar(self, squad_binding.SITE_ACTORS);
        if (actors != null)
        {
            String desired = getStringObjVar(self, DESIRED);
            if (nonempty(desired) && !desired.equals(getStringObjVar(self, FACTION)) && groupCalm(self))
            {
                String old = getStringObjVar(self, FACTION);
                cleanupGroup(self);
                squad_monitor.event(self, "gcwFlip", "from=" + old + " to=" + desired);
                spawnGroup(self);
                activateSquad(self);
                return;
            }
            boolean alive = false;
            for (obj_id actor : actors)
            {
                alive |= isIdValid(actor) && exists(actor) && !isDead(actor);
            }
            if (!alive && groupCalm(self))
            {
                // No individual replacements. Retain the drafted full-loss
                // policy and the existing survivor/regroup/on-foot behavior.
                // Corpses and their normal loot lifetime remain stock-owned.
                retireGroup(self, "groupDestroyed");
            }
        }
        else if (getGameTime() >= getIntObjVar(self, NEXT_SPAWN))
        {
            spawnGroup(self);
            activateSquad(self);
        }
    }

    public int squadMonitorHeartbeat(obj_id self, dictionary p) throws InterruptedException
    {
        if (!squad_monitor.current(self, p))
        {
            return SCRIPT_CONTINUE;
        }
        updateSite(self);
        if (!hasObjVar(self, squad_binding.SITE_ACTORS))
        {
            messageTo(self, squad_monitor.HEARTBEAT, p, squad_monitor.HEARTBEAT_SECONDS, false);
            return SCRIPT_CONTINUE;
        }
        return super.squadMonitorHeartbeat(self, p);
    }

    public int siteDestroyed(obj_id self, dictionary p) throws InterruptedException
    {
        return SCRIPT_CONTINUE; // The existing heartbeat reconciles the owned roster.
    }

    public int OnDestroy(obj_id self) throws InterruptedException
    {
        utils.removeScriptVar(self, SCRIPTVAR_ACTIVE);
        utils.setScriptVar(self, squad_monitor.SCRIPTVAR_TOKEN,
                utils.getIntScriptVar(self, squad_monitor.SCRIPTVAR_TOKEN) + 1);
        cleanupGroup(self);
        return SCRIPT_CONTINUE;
    }

    public int OnDetach(obj_id self) throws InterruptedException
    {
        return OnDestroy(self);
    }
}
