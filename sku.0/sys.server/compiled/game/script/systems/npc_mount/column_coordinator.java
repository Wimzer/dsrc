package script.systems.npc_mount;

import script.*;
import script.library.ai_lib;
import script.library.callable;
import script.library.chat;
import script.library.create;
import script.library.utils;

// One persistent egg owns one force. Separate column roster/state keeps the
// established three-role squads and solo scout out of this lifecycle.
public class column_coordinator extends script.base_script
{
    public static final float COLUMN_PACE = 0.65f;
    public static final String TABLE = "datatables/npc_mount/columns.iff";
    public static final String COMPOSITION = "datatables/npc_mount/column_members.iff";
    public static final String PREFIX = "npcMountColumn.coordinator.";
    public static final String MEMBERS = PREFIX + "members";
    public static final String MOUNTS = PREFIX + "mounts";
    public static final String DEVICES = PREFIX + "devices";
    public static final String DEPARTED = PREFIX + "departed";
    public static final String GENERATION = PREFIX + "generation";
    public static final String DEAD = PREFIX + "dead";
    public static final String GUIDE = PREFIX + "guide";
    public static final String COMMANDER = PREFIX + "commander";
    public static final String STATE = PREFIX + "state";
    public static final String NEXT_SPAWN = PREFIX + "nextSpawn";
    public static final String SERIAL = PREFIX + "serial";
    public static final String EPOCH = PREFIX + "epoch";
    public static final String ROWS = PREFIX + "rows";
    public static final String ROUTE = PREFIX + "route";
    public static final String PROFILE = PREFIX + "profile";
    public static final String CONFIG = PREFIX + "config";
    public static final int COUNT = 30;
    public static final int WAITING = 0, ASSEMBLING = 1, MARCHING = 2, COMBAT = 3;
    public static final int RESPAWN_SECONDS = 900;
    public static final int HOLD_SECONDS = 45;
    public static final String SHARED_TRAIL = PREFIX + "guideTrail";
    public static final String TRAIL_GUIDE = PREFIX + "trailGuide";
    public static final int GUIDE_TRAIL_POINTS = 512;
    public static final float LOOK_AHEAD = 12.0f;
    // Excess separation beyond each link's nominal centre gap, not unsigned
    // distance from its trail slot. Run 39's harmless residuals reached 5.8 m.
    public static final float HOLD_GAP = 12.0f, RECOVER_GAP = 6.0f;

    public column_coordinator()
    {
    }

    public int OnAttach(obj_id self) throws InterruptedException
    {
        initializeColumn(self);
        return SCRIPT_CONTINUE;
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        initializeColumn(self);
        return SCRIPT_CONTINUE;
    }

    public void initializeColumn(obj_id self) throws InterruptedException
    {
        // Explicit ownership transfer on THIS egg only. POP=0 is not a disable
        // switch: stock interior_spawner substitutes 5. Do not run two factories.
        if (hasScript(self, "poi.exterior_spawner.exterior_spawner"))
        {
            detachScript(self, "poi.exterior_spawner.exterior_spawner");
        }
        if (!loadColumn(self))
        {
            return;
        }
        // The coordinator is a spawn egg, not a creature: setHibernationDelay(self) throws
        // "Unable to resolve ... to a CreatureObject" (run 38). Members set their own delay.
        utils.setScriptVar(self, PREFIX + "setupDeadline", getGameTime() + 30);
        setObjVar(self, EPOCH, getIntObjVar(self, EPOCH) + 1);
        int serial = getIntObjVar(self, SERIAL) + 1;
        setObjVar(self, SERIAL, serial);
        dictionary p = new dictionary();
        p.put("token", serial);
        messageTo(self, squad_monitor.HEARTBEAT, p, squad_monitor.HEARTBEAT_SECONDS, false);
        if (!hasObjVar(self, MEMBERS) && !hasObjVar(self, NEXT_SPAWN))
        {
            spawnColumn(self, false);
        }
    }

    public int spawnNpcs(obj_id self, dictionary p) throws InterruptedException
    {
        // Discard a stock factory message queued before the ownership transfer.
        return SCRIPT_OVERRIDE;
    }

    public boolean loadColumn(obj_id self) throws InterruptedException
    {
        if (!dataTableOpen(TABLE) || !dataTableOpen(COMPOSITION))
        {
            return false;
        }
        int selected = -1;
        for (int row = 0; row < dataTableGetNumRows(TABLE); row++)
        {
            if (self.toString().equals(dataTableGetString(TABLE, row, "coordinatorSpawner")))
            {
                if (selected >= 0)
                {
                    return false;
                }
                selected = row;
            }
        }
        if (selected < 0)
        {
            return false;
        }
        String name = dataTableGetString(TABLE, selected, "name");
        int[] rows = new int[COUNT];
        for (int i = 0; i < rows.length; i++)
        {
            rows[i] = -1;
        }
        int riders = 0, matched = 0;
        for (int row = 0; row < dataTableGetNumRows(COMPOSITION); row++)
        {
            if (!name.equals(dataTableGetString(COMPOSITION, row, "column")))
            {
                continue;
            }
            int index = dataTableGetInt(COMPOSITION, row, "index");
            String role = dataTableGetString(COMPOSITION, row, "role");
            if (index < 0 || index >= COUNT || rows[index] != -1 || (!"foot".equals(role) && !"rider".equals(role))
                    || !("rider".equals(role) == (index >= 12 && index < 18))
                    || dataTableGetFloat(COMPOSITION, row, "bodyLength") <= 0
                    || dataTableGetFloat(COMPOSITION, row, "gap") <= 0)
            {
                return false;
            }
            if ("rider".equals(role))
            {
                float scale = dataTableGetFloat(COMPOSITION, row, "mountScale");
                if (scale < 0.6f || scale > 2.0f
                        || !"object/intangible/pet/bantha_hue.iff".equals(dataTableGetString(COMPOSITION, row, "mountDevice")))
                {
                    return false;
                }
                riders++;
            }
            rows[index] = row;
            matched++;
        }
        if (matched != COUNT || riders != 6)
        {
            return false;
        }
        String routeName = dataTableGetString(TABLE, selected, "patrolRoute");
        if (!dataTableOpen(squad_coordinator.ROUTE_TABLE))
        {
            return false;
        }
        int points = 0;
        for (int row = 0; row < dataTableGetNumRows(squad_coordinator.ROUTE_TABLE); row++)
        {
            if (routeName.equals(dataTableGetString(squad_coordinator.ROUTE_TABLE, row, "route")))
            {
                points++;
            }
        }
        if (points < 3 || points > 128)
        {
            return false;
        }
        location origin = getLocation(self);
        location[] route = new location[points];
        int at = 0;
        for (int row = 0; row < dataTableGetNumRows(squad_coordinator.ROUTE_TABLE); row++)
        {
            if (routeName.equals(dataTableGetString(squad_coordinator.ROUTE_TABLE, row, "route")))
            {
                location p = new location(origin);
                p.x += dataTableGetFloat(squad_coordinator.ROUTE_TABLE, row, "x");
                p.z += dataTableGetFloat(squad_coordinator.ROUTE_TABLE, row, "z");
                p.y = getHeightAtLocation(p.x, p.z);
                route[at++] = p;
            }
        }
        utils.setScriptVar(self, PROFILE, name);
        utils.setScriptVar(self, ROWS, rows);
        utils.setScriptVar(self, ROUTE, route);
        return true;
    }

    public obj_id[] members(obj_id self) throws InterruptedException
    {
        obj_id[] result = getObjIdArrayObjVar(self, MEMBERS);
        return result != null && result.length == COUNT ? result : new obj_id[COUNT];
    }

    public boolean living(obj_id actor) throws InterruptedException
    {
        return isIdValid(actor) && exists(actor) && !isDead(actor) && !ai_lib.isIncapacitated(actor);
    }

    public boolean current(obj_id self, obj_id actor, int index, int generation) throws InterruptedException
    {
        return index >= 0 && index < COUNT && generation == getIntObjVar(self, GENERATION)
                && members(self)[index] == actor;
    }

    public boolean dead(obj_id self, int index) throws InterruptedException
    {
        return (getIntObjVar(self, DEAD) & (1 << index)) != 0;
    }

    public float length(int row) throws InterruptedException
    {
        return dataTableGetFloat(COMPOSITION, row, "bodyLength");
    }

    public float gap(int previous, int row) throws InterruptedException
    {
        return length(previous) / 2.0f + length(row) / 2.0f + dataTableGetFloat(COMPOSITION, row, "gap");
    }

    // Same backwards arclength interpolation as squad_member.trailTarget. Here
    // it seeds the spawn formation on the clear authored loop, not a straight ray.
    public location behind(location[] route, float distance) throws InterruptedException
    {
        location previous = route[0];
        for (int lap = 0; lap < 2; lap++)
        {
            for (int index = route.length - 1; index >= 0; index--)
            {
                float step = squad_member.groundFormationDistance(previous, route[index]);
                if (step >= distance && step > 0)
                {
                    location result = new location(previous);
                    float fraction = distance / step;
                    result.x += (route[index].x - previous.x) * fraction;
                    result.z += (route[index].z - previous.z) * fraction;
                    result.y = getHeightAtLocation(result.x, result.z);
                    return result;
                }
                distance -= step;
                previous = route[index];
            }
        }
        return null;
    }

    public obj_id createMember(obj_id self, String creature, location at) throws InterruptedException
    {
        dictionary row = utils.dataTableGetRow(create.CREATURE_TABLE, creature);
        if (row == null)
        {
            return null;
        }
        obj_id actor = create.object(creature, at, row.getInt("BaseLevel"));
        if (!isIdValid(actor))
        {
            return null;
        }
        create.addDestroyMessage(actor, "columnDestroyed", 3, self);
        setHibernationDelay(actor, squad_monitor.HIBERNATION_DELAY);
        setObjVar(actor, "SENTINEL", 1);
        ai_lib.setDefaultCalmBehavior(actor, ai_lib.BEHAVIOR_SENTINEL);
        return actor;
    }

    public void spawnColumn(obj_id self, boolean respawn) throws InterruptedException
    {
        int generation = getIntObjVar(self, GENERATION) + 1;
        setObjVar(self, GENERATION, generation);
        setObjVar(self, EPOCH, getIntObjVar(self, EPOCH) + 1);
        setObjVar(self, DEAD, 0);
        setObjVar(self, GUIDE, 0);
        setObjVar(self, COMMANDER, 12);
        setObjVar(self, STATE, ASSEMBLING);
        setObjVar(self, DEPARTED, 0);
        removeObjVar(self, NEXT_SPAWN);
        obj_id[] actors = new obj_id[COUNT];
        for (int index = 0; index < actors.length; index++)
        {
            actors[index] = obj_id.NULL_ID;
        }
        setObjVar(self, MEMBERS, actors);
        obj_id[] mounts = new obj_id[COUNT], devices = new obj_id[COUNT];
        for (int index = 0; index < COUNT; index++)
        {
            mounts[index] = obj_id.NULL_ID;
            devices[index] = obj_id.NULL_ID;
        }
        setObjVar(self, MOUNTS, mounts);
        setObjVar(self, DEVICES, devices);
        int[] rows = utils.getIntArrayScriptVar(self, ROWS);
        location[] route = utils.getLocationArrayScriptVar(self, ROUTE);
        float distance = 0;
        for (int index = 0; index < COUNT; index++)
        {
            if (index > 0)
            {
                distance += gap(rows[index - 1], rows[index]);
            }
            location at = behind(route, distance);
            if (at == null)
            {
                collapse(self, "spawnRouteTooShort");
                return;
            }
            obj_id actor = createMember(self, dataTableGetString(COMPOSITION, rows[index], "creature"), at);
            if (!isIdValid(actor))
            {
                collapse(self, "spawnFailed");
                return;
            }
            actors[index] = actor;
            setObjVar(self, MEMBERS, actors);
            setObjVar(actor, column_member.OWNER, self);
            setObjVar(actor, column_member.INDEX, index);
            setObjVar(actor, column_member.GENERATION, generation);
            attachScript(actor, "systems.npc_mount.column_member");
            if ("rider".equals(dataTableGetString(COMPOSITION, rows[index], "role")))
            {
                location mountAt = new location(at);
                mountAt.x += 1.0f;
                mountAt.y = getHeightAtLocation(mountAt.x, mountAt.z);
                obj_id mount = createMember(self, dataTableGetString(COMPOSITION, rows[index], "mountCreature"), mountAt);
                if (!isIdValid(mount))
                {
                    collapse(self, "mountSpawnFailed");
                    return;
                }
                setScale(mount, dataTableGetFloat(COMPOSITION, rows[index], "mountScale"));
                mounts[index] = mount;
                setObjVar(self, MOUNTS, mounts);
                setObjVar(mount, "npcMount.mountSpawner", self.toString());
                setObjVar(mount, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER, actor);
                setObjVar(mount, mounted_sandtrooper.OBJVAR_AUXILIARY_ROLE, mounted_sandtrooper.ROLE_MOUNT);
                setObjVar(actor, mounted_sandtrooper.OBJVAR_MOUNT, mount);
                setObjVar(actor, "npcMount.riderSpawner", self.toString());
                setObjVar(actor, "npcMount.mountSpawner", self.toString());
                setObjVar(actor, "npcMount.controlDeviceTemplate", dataTableGetString(COMPOSITION, rows[index], "mountDevice"));
                setObjVar(actor, mounted_sandtrooper.OBJVAR_PATROL_ROUTE, "");
                attachScript(mount, mounted_sandtrooper.SCRIPT_MOUNT_CANDIDATE);
                attachScript(actor, "systems.npc_mount.mounted_sandtrooper");
            }
        }
        utils.setScriptVar(self, PREFIX + "setupDeadline", getGameTime() + 30);
        utils.removeScriptVar(self, PREFIX + "holdSince");
        utils.removeScriptVar(self, PREFIX + "holdCooldown");
        utils.removeScriptVar(self, PREFIX + "retryCount");
        utils.removeScriptVar(self, PREFIX + "retryAfter");
        utils.removeScriptVar(self, PREFIX + "started");
        utils.removeScriptVar(self, PREFIX + "pathFailed");
        utils.removeScriptVar(self, PREFIX + "progress");
        utils.setScriptVar(self, PREFIX + "tailGap", 0.0f);
        utils.removeScriptVar(self, PREFIX + "gapDetails");
        utils.removeScriptVar(self, SHARED_TRAIL);
        utils.removeScriptVar(self, TRAIL_GUIDE);
        squad_monitor.event(self, respawn ? "columnRespawn" : "columnSpawned",
                "members=30 riders=6 generation=" + generation);
    }

    public void markDead(obj_id self, int index) throws InterruptedException
    {
        markDead(self, index, index >= 0 && index < COUNT ? members(self)[index] : null);
    }

    public void markDead(obj_id self, int index, obj_id actor) throws InterruptedException
    {
        if (index < 0 || index >= COUNT || dead(self, index) || getIntObjVar(self, STATE) == WAITING)
        {
            return;
        }
        setObjVar(self, DEAD, getIntObjVar(self, DEAD) | (1 << index));
        squad_monitor.event(self, "columnMemberDied", "index=" + index + " actor=" + actor
                + " generation=" + getIntObjVar(self, GENERATION));
        if (getIntObjVar(self, GUIDE) == index)
        {
            setObjVar(self, GUIDE, -1);
        }
    }

    public int columnEvent(obj_id self, dictionary p) throws InterruptedException
    {
        if (p == null || !current(self, p.getObjId("actor"), p.getInt("index"), p.getInt("generation")))
        {
            return SCRIPT_CONTINUE;
        }
        String event = p.getString("event");
        if ("died".equals(event))
        {
            markDead(self, p.getInt("index"));
        }
        else if ("combatEntered".equals(event))
        {
            boolean entering = getIntObjVar(self, STATE) != COMBAT;
            setObjVar(self, EPOCH, getIntObjVar(self, EPOCH) + 1);
            setObjVar(self, STATE, COMBAT);
            holdGuide(self);
            if (entering)
            {
                pauseFollowers(self);
            }
        }
        else if ("pathFailed".equals(event) && p.getInt("index") == getIntObjVar(self, GUIDE))
        {
            utils.setScriptVar(self, PREFIX + "pathFailed", 1);
        }
        else if ("terminalRetire".equals(event))
        {
            squad_monitor.event(self, "columnMountLost", "index=" + p.getInt("index"));
        }
        return SCRIPT_CONTINUE;
    }

    public int columnDestroyed(obj_id self, dictionary p) throws InterruptedException
    {
        if (p != null)
        {
            obj_id actor = p.getObjId("object");
            obj_id[] roster = members(self);
            for (int index = 0; index < roster.length; index++)
            {
                if (isIdValid(actor) && roster[index] == actor)
                {
                    markDead(self, index);
                    break;
                }
            }
        }
        return SCRIPT_CONTINUE;
    }

    public void cleanup(obj_id self) throws InterruptedException
    {
        obj_id[] actors = members(self);
        obj_id[] mounts = getObjIdArrayObjVar(self, MOUNTS);
        obj_id[] devices = getObjIdArrayObjVar(self, DEVICES);
        removeObjVar(self, MEMBERS);
        removeObjVar(self, MOUNTS);
        removeObjVar(self, DEVICES);
        for (int index = 0; index < actors.length; index++)
        {
            obj_id actor = actors[index];
            obj_id mount = mounts != null && index < mounts.length ? mounts[index] : null;
            obj_id device = devices != null && index < devices.length ? devices[index] : null;
            if (isIdValid(actor) && exists(actor))
            {
                column_member.restorePace(actor);
                obj_id recorded = getObjIdObjVar(actor, mounted_sandtrooper.OBJVAR_CONTROL_DEVICE);
                if (isIdValid(recorded))
                {
                    device = recorded;
                }
            }
            if (!isIdValid(device) && isIdValid(mount) && exists(mount))
            {
                device = callable.getCallableCD(mount);
            }
            // Preserve ordinary dead NPC corpses/loot. Destroy surviving force
            // members, then only auxiliaries still demonstrably owned by them.
            if (living(actor))
            {
                destroyObject(actor);
            }
            if (isIdValid(mount) && exists(mount) && !isPlayer(mount)
                    && mounted_sandtrooper.isFromSpawner(mount, self.toString())
                    && (!isIdValid(getObjIdObjVar(mount, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER))
                        || getObjIdObjVar(mount, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER) == actor)
                    && (!isIdValid(getRiderId(mount)) || getRiderId(mount) == actor))
            {
                destroyObject(mount);
            }
            if (isIdValid(device) && exists(device) && !isPlayer(device)
                    && getObjIdObjVar(device, mounted_sandtrooper.OBJVAR_AUXILIARY_OWNER) == actor
                    && mounted_sandtrooper.ROLE_CONTROL_DEVICE.equals(getStringObjVar(device, mounted_sandtrooper.OBJVAR_AUXILIARY_ROLE)))
            {
                callable.setCDCallable(device, null);
                destroyObject(device);
            }
        }
    }

    public void collapse(obj_id self, String reason) throws InterruptedException
    {
        setObjVar(self, STATE, WAITING);
        setObjVar(self, EPOCH, getIntObjVar(self, EPOCH) + 1);
        setObjVar(self, NEXT_SPAWN, getGameTime() + RESPAWN_SECONDS);
        cleanup(self);
        squad_monitor.event(self, "columnCollapse", "reason=" + reason + " nextSpawn=" + getIntObjVar(self, NEXT_SPAWN));
    }

    public int promoteGuide(obj_id self, obj_id[] actors) throws InterruptedException
    {
        int chosen = -1;
        for (int index = 0; index < actors.length; index++)
        {
            if (!dead(self, index) && living(actors[index]))
            {
                chosen = index;
                break;
            }
        }
        setObjVar(self, GUIDE, chosen);
        setObjVar(self, EPOCH, getIntObjVar(self, EPOCH) + 1);
        if (chosen >= 0)
        {
            obj_id actor = actors[chosen];
            utils.removeScriptVar(self, PREFIX + "holdSince");
            utils.removeScriptVar(self, PREFIX + "pathFailed");
            utils.removeScriptVar(self, PREFIX + "retryCount");
            utils.removeScriptVar(self, PREFIX + "progress");
            // Do not send a departed guide back to the assembly point.
            squad_monitor.event(self, "columnGuidePromoted", "index=" + chosen + " actor=" + actor);
        }
        return chosen;
    }

    public void holdGuide(obj_id self) throws InterruptedException
    {
        int index = getIntObjVar(self, GUIDE);
        obj_id guide = index >= 0 && index < COUNT ? members(self)[index] : null;
        if (living(guide) && !ai_lib.isInCombat(guide) && !aiIsTethered(guide))
        {
            column_member.restorePace(guide);
            if (hasSuspendedMovement(guide))
            {
                return;
            }
            if (aiGetMovementState(guide) == MOVEMENT_PATROL)
            {
                suspendMovement(guide);
            }
            else if (aiGetMovementState(guide) != MOVEMENT_PATROL)
            {
                stop(guide);
            }
        }
    }

    public void capGuide(obj_id guide, float slowest) throws InterruptedException
    {
        capWalk(guide, COLUMN_PACE * slowest);
    }

    public static void capWalk(obj_id guide, float desiredSpeed) throws InterruptedException
    {
        float current = getMovementPercent(guide);
        float baseline = hasObjVar(guide, column_member.BASE_PERCENT)
                ? getFloatObjVar(guide, column_member.BASE_PERCENT) : current;
        float written = getFloatObjVar(guide, column_member.WRITTEN_PERCENT);
        if (hasObjVar(guide, column_member.WRITTEN_PERCENT) && Math.abs(current - written) > 0.0001f)
        {
            baseline = current; // A stock effect changed the percent; do not erase it.
        }
        float speed = current > 0 ? getWalkSpeed(guide) * baseline / current : 0;
        if (!(speed > 0) || !(desiredSpeed > 0))
        {
            return;
        }
        float percent = baseline * Math.min(1.0f, desiredSpeed / speed);
        // Persist only this reversible modifier, so reload cannot compound it.
        setObjVar(guide, column_member.BASE_PERCENT, baseline);
        setObjVar(guide, column_member.WRITTEN_PERCENT, percent);
        setMovementPercent(guide, percent);
    }

    public void pauseFollowers(obj_id self) throws InterruptedException
    {
        obj_id[] actors = members(self);
        int guide = getIntObjVar(self, GUIDE);
        for (int i = 0; i < actors.length; i++)
        {
            if (i != guide && living(actors[i]) && !ai_lib.isInCombat(actors[i]) && !aiIsTethered(actors[i]))
            {
                if (hasSuspendedMovement(actors[i]))
                {
                    resumeMovement(actors[i]);
                }
                stop(actors[i]);
                column_member.restorePace(actors[i]);
                utils.removeScriptVar(actors[i], column_member.GOAL);
            }
        }
    }

    // Rotate the approved route at the guide's current projected segment.
    // Only near the approved corridor may the front members' look-ahead extend
    // beyond recorded history. There is no unbounded heading extrapolation.
    public location[] guideRoute(obj_id self, obj_id guide) throws InterruptedException
    {
        location[] route = utils.getLocationArrayScriptVar(self, ROUTE);
        location here = getLocation(guide);
        int segment = -1;
        float best = Float.MAX_VALUE;
        for (int i = 0; i < route.length; i++)
        {
            location a = route[i], b = route[(i + 1) % route.length];
            float dx = b.x - a.x, dz = b.z - a.z, squared = dx * dx + dz * dz;
            float f = squared > 0 ? Math.max(0, Math.min(1, ((here.x - a.x) * dx + (here.z - a.z) * dz) / squared)) : 0;
            float x = here.x - a.x - f * dx, z = here.z - a.z - f * dz;
            float distance = x * x + z * z;
            if (distance < best)
            {
                best = distance;
                segment = i;
            }
        }
        if (segment < 0 || best > 49.0f)
        {
            return null;
        }
        location[] result = new location[route.length + 1];
        result[0] = new location(here);
        for (int i = 1; i < result.length; i++)
        {
            result[i] = new location(route[(segment + i) % route.length]);
        }
        return result;
    }

    public location[] recordGuideTrail(obj_id self, obj_id guide, location[] forward) throws InterruptedException
    {
        location here = getLocation(guide);
        location[] trail = utils.getLocationArrayScriptVar(self, SHARED_TRAIL);
        location last = trail != null && trail.length > 0 ? trail[trail.length - 1] : null;
        if (utils.getObjIdScriptVar(self, TRAIL_GUIDE) != guide || last == null
                || !squad_member.sameSpace(last, here) || squad_member.groundFormationDistance(last, here) > 15)
        {
            // Initial/reloaded/rebased history uses the approved path near the
            // guide, never a return to spawn and never a teleport.
            trail = forward == null ? new location[]{new location(here)} : new location[GUIDE_TRAIL_POINTS];
            if (forward != null)
            {
                for (int i = 0; i < trail.length; i++)
                {
                    trail[i] = behind(forward, trail.length - 1 - i);
                }
            }
            utils.setScriptVar(self, TRAIL_GUIDE, guide);
        }
        else
        {
            float distance = squad_member.groundFormationDistance(last, here);
            if (distance >= 1)
            {
                int count = (int)Math.ceil(distance);
                int keep = Math.min(trail.length, GUIDE_TRAIL_POINTS - count);
                location[] grown = new location[keep + count];
                System.arraycopy(trail, trail.length - keep, grown, 0, keep);
                for (int i = 1; i <= count; i++)
                {
                    location point = new location(here);
                    point.x = last.x + (here.x - last.x) * i / count;
                    point.z = last.z + (here.z - last.z) * i / count;
                    grown[keep + i - 1] = point;
                }
                trail = grown;
            }
        }
        utils.setScriptVar(self, SHARED_TRAIL, trail);
        return trail;
    }

    public location guideTrailPoint(location[] trail, location[] forward, float back) throws InterruptedException
    {
        location previous = trail[trail.length - 1];
        if (back < 0)
        {
            if (forward == null)
            {
                return new location(previous);
            }
            float distance = -back;
            for (int i = 1; i < forward.length; i++)
            {
                float step = squad_member.groundFormationDistance(previous, forward[i]);
                if (step >= distance && step > 0)
                {
                    location result = new location(previous);
                    result.x += (forward[i].x - previous.x) * distance / step;
                    result.z += (forward[i].z - previous.z) * distance / step;
                    return result;
                }
                distance -= step;
                previous = forward[i];
            }
            return null;
        }
        for (int i = trail.length - 2; i >= 0; i--)
        {
            float step = squad_member.groundFormationDistance(previous, trail[i]);
            if (step >= back && step > 0)
            {
                location result = new location(previous);
                result.x += (trail[i].x - previous.x) * back / step;
                result.z += (trail[i].z - previous.z) * back / step;
                return result;
            }
            back -= step;
            previous = trail[i];
        }
        return null;
    }

    public float[] guideTrailProjection(location[] trail, location at) throws InterruptedException
    {
        float along = 0, best = Float.MAX_VALUE, result = 0;
        for (int i = trail.length - 1; i > 0; i--)
        {
            location a = trail[i], b = trail[i - 1];
            float dx = b.x - a.x, dz = b.z - a.z, squared = dx * dx + dz * dz;
            float f = squared > 0 ? Math.max(0, Math.min(1, ((at.x - a.x) * dx + (at.z - a.z) * dz) / squared)) : 0;
            float x = at.x - a.x - f * dx, z = at.z - a.z - f * dz;
            if (x * x + z * z < best)
            {
                best = x * x + z * z;
                result = along + (float)Math.sqrt(squared) * f;
            }
            along += (float)Math.sqrt(squared);
        }
        return new float[]{result, (float)Math.sqrt(best)};
    }

    public void marchGuide(obj_id self, obj_id guide) throws InterruptedException
    {
        location[] route = utils.getLocationArrayScriptVar(self, ROUTE);
        if (hasSuspendedMovement(guide) && hasObjVar(guide, PREFIX + "patrol")
                && !utils.hasScriptVar(self, PREFIX + "pathFailed"))
        {
            resumeMovement(guide);
            return;
        }
        if (aiGetMovementState(guide) == MOVEMENT_PATROL && !utils.hasScriptVar(self, PREFIX + "pathFailed"))
        {
            return;
        }
        int now = getGameTime();
        if (now < utils.getIntScriptVar(self, PREFIX + "retryAfter"))
        {
            return;
        }
        location at = getLocation(guide);
        location progress = utils.getLocationScriptVar(self, PREFIX + "progress");
        if (progress == null || squad_member.groundFormationDistance(at, progress) > 0.5f)
        {
            utils.setScriptVar(self, PREFIX + "progress", new location(at));
            utils.setScriptVar(self, PREFIX + "retryCount", 0);
        }
        int tries = utils.getIntScriptVar(self, PREFIX + "retryCount");
        if (tries >= squad_member.MAX_PATROL_RETRIES)
        {
            // Bounded burst, not a callback retry loop or permanent latch.
            // The force remains visible and retries after a logged 60 s pause.
            utils.setScriptVar(self, PREFIX + "retryAfter", now + 60);
            utils.setScriptVar(self, PREFIX + "retryCount", 0);
            squad_monitor.event(self, "columnRouteBlocked", "actor=" + guide + " retryAfter=" + (now + 60));
            return;
        }
        int nearest = squad_member.nearestPatrolPoint(guide, route);
        if (nearest < 0)
        {
            return;
        }
        int start = (nearest + (utils.hasScriptVar(self, PREFIX + "started") ? 1 + tries : 0)) % route.length;
        if (hasSuspendedMovement(guide))
        {
            resumeMovement(guide);
        }
        stop(guide);
        setMovementWalk(guide);
        squad_member.startPatrolAt(guide, route, start);
        setObjVar(guide, PREFIX + "patrol", 1);
        utils.setScriptVar(self, PREFIX + "started", 1);
        utils.setScriptVar(self, PREFIX + "retryCount", tries + 1);
        utils.removeScriptVar(self, PREFIX + "pathFailed");
    }

    public int squadMonitorHeartbeat(obj_id self, dictionary p) throws InterruptedException
    {
        if (p == null || p.getInt("token") != getIntObjVar(self, SERIAL))
        {
            return SCRIPT_CONTINUE;
        }
        if (getIntObjVar(self, STATE) == WAITING)
        {
            if (getGameTime() >= getIntObjVar(self, NEXT_SPAWN))
            {
                spawnColumn(self, true);
            }
        }
        else
        {
            updateColumn(self);
        }
        boolean broadcast = squad_monitor.testBroadcastDue(p);
        if (squad_monitor.COORDINATE_CHAT || broadcast)
        {
            int leader = getIntObjVar(self, COMMANDER);
            if (leader < 0 || leader >= COUNT)
            {
                leader = getIntObjVar(self, GUIDE);
            }
            obj_id actor = leader >= 0 && leader < COUNT ? members(self)[leader] : null;
            if (living(actor) && getIntObjVar(self, STATE) != WAITING)
            {
                location at = getLocation(actor);
                String locator = "Tusken column: " + stateName(getIntObjVar(self, STATE))
                        + " at /way " + at.area + " " + Math.round(at.x) + " " + Math.round(at.z);
                if (squad_monitor.COORDINATE_CHAT)
                {
                    chat.chat(actor, locator);
                }
                if (broadcast)
                {
                    sendSystemMessagePlanetTestingOnly("[npc_mount] " + locator);
                }
            }
        }
        messageTo(self, squad_monitor.HEARTBEAT, p, squad_monitor.HEARTBEAT_SECONDS, false);
        return SCRIPT_CONTINUE;
    }

    public String stateName(int state)
    {
        return state == WAITING ? "waiting" : state == COMBAT ? "combat" : state == ASSEMBLING ? "forming" : "marching";
    }

    public String gapDetails(obj_id self) throws InterruptedException
    {
        String detail = utils.getStringScriptVar(self, PREFIX + "gapDetails");
        return detail != null ? detail : "tailGap=0.0 tailLag=0.0 worstGap=0.0 worstIndex=-1 worstRole=none"
                + " worstNominalGap=0.0 worstLag=0.0 lagIndex=-1 lagRole=none";
    }

    public void updateColumn(obj_id self) throws InterruptedException
    {
        obj_id[] actors = members(self);
        obj_id[] devices = getObjIdArrayObjVar(self, DEVICES);
        boolean devicesChanged = false;
        int[] rows = utils.getIntArrayScriptVar(self, ROWS);
        int alive = 0, fighting = 0, mounted = 0, commander = -1;
        boolean calm = true, ready = true;
        float slowest = Float.MAX_VALUE;
        // One census of the roster; no member performs another roster scan.
        for (int index = 0; index < actors.length; index++)
        {
            obj_id actor = actors[index];
            if (dead(self, index))
            {
                continue;
            }
            if (!living(actor))
            {
                markDead(self, index, actor);
                continue;
            }
            alive++;
            if (ai_lib.isInCombat(actor))
            {
                fighting++;
            }
            calm &= !ai_lib.isInCombat(actor) && !aiIsTethered(actor);
            float speed = column_member.uncappedWalk(actor);
            if (!(speed > 0) || speed >= Float.MAX_VALUE)
            {
                ready = false;
            }
            else
            {
                slowest = Math.min(slowest, speed);
            }
            if ("rider".equals(dataTableGetString(COMPOSITION, rows[index], "role")))
            {
                obj_id device = getObjIdObjVar(actor, mounted_sandtrooper.OBJVAR_CONTROL_DEVICE);
                if (devices != null && isIdValid(device) && devices[index] != device)
                {
                    devices[index] = device;
                    devicesChanged = true;
                }
                if (commander < 0)
                {
                    commander = index;
                }
                obj_id mount = getMountId(actor);
                if (isIdValid(mount) && exists(mount) && getRiderId(mount) == actor)
                {
                    mounted++;
                    slowest = Math.min(slowest, getWalkSpeed(mount));
                }
                else if (getIntObjVar(self, DEPARTED) == 0 || !hasObjVar(actor, mounted_sandtrooper.OBJVAR_RETIRED))
                {
                    ready = false;
                }
            }
        }
        if (devicesChanged)
        {
            setObjVar(self, DEVICES, devices);
        }
        setObjVar(self, COMMANDER, commander);
        if (alive * 4 <= COUNT && fighting == 0)
        {
            collapse(self, "casualties");
            return;
        }
        int guideIndex = getIntObjVar(self, GUIDE);
        if (guideIndex < 0 || guideIndex >= COUNT || dead(self, guideIndex) || !living(actors[guideIndex]))
        {
            guideIndex = promoteGuide(self, actors);
        }
        if (guideIndex < 0)
        {
            return;
        }
        obj_id guide = actors[guideIndex];
        String positions = squad_monitor.where("guide", guide) + " guideIndex=" + guideIndex + " "
                + squad_monitor.where("commander", commander >= 0 ? actors[commander] : null)
                + " commanderIndex=" + commander;
        if (!calm)
        {
            if (getIntObjVar(self, STATE) != COMBAT)
            {
                setObjVar(self, EPOCH, getIntObjVar(self, EPOCH) + 1);
                pauseFollowers(self);
            }
            setObjVar(self, STATE, COMBAT);
            holdGuide(self);
            squad_monitor.event(self, "columnHeartbeat", "state=combat members=" + alive + " fighting=" + fighting
                    + " mounted=" + mounted + " " + gapDetails(self) + " gapSample=lastCalm " + positions);
            return;
        }
        if (!ready && getIntObjVar(self, DEPARTED) == 0)
        {
            setObjVar(self, STATE, ASSEMBLING);
            squad_monitor.event(self, "columnHeartbeat", "state=assembling members=" + alive + " mounted=" + mounted
                    + " " + gapDetails(self) + " gapSample=spawn " + positions);
            if (getGameTime() >= utils.getIntScriptVar(self, PREFIX + "setupDeadline"))
            {
                collapse(self, "setupFailed");
            }
            return;
        }
        setObjVar(self, DEPARTED, 1);
        if (getIntObjVar(self, STATE) == COMBAT)
        {
            utils.setScriptVar(self, PREFIX + "holdSince", getGameTime());
        }
        setObjVar(self, STATE, MARCHING);
        location[] forward = guideRoute(self, guide);
        location[] trail = recordGuideTrail(self, guide, forward);
        location[] ideals = new location[COUNT];
        float[] backs = new float[COUNT], lags = new float[COUNT];
        float cruise = COLUMN_PACE * slowest;
        float worst = 0, tailGap = 0, worstLag = 0, tailLag = 0, worstNominal = 0;
        float back = 0;
        int worstIndex = -1, lagIndex = -1;
        String worstRole = "none", lagRole = "none";
        int previous = guideIndex;
        for (int index = guideIndex + 1; index < actors.length; index++)
        {
            if (dead(self, index) || !living(actors[index]))
            {
                continue;
            }
            float desired = gap(rows[previous], rows[index]);
            back += desired;
            backs[index] = back;
            location target = guideTrailPoint(trail, forward, back);
            ideals[index] = target;
            if (target == null)
            {
                previous = index;
                continue;
            }
            float error = squad_member.groundFormationDistance(getLocation(actors[index]), target);
            // Every member measures phase against ONE guide trajectory. A
            // predecessor's heading or lateral deviation cannot move this goal.
            float[] projection = guideTrailProjection(trail, getLocation(actors[index]));
            float phase = projection[0] - back;
            float lag = Math.max(Math.max(0, phase), projection[1]);
            lags[index] = phase;
            String role = dataTableGetString(COMPOSITION, rows[index], "role");
            if (worstIndex < 0 || error > worst + 0.001f)
            {
                worst = error;
                worstIndex = index;
                worstRole = role;
                worstNominal = desired;
            }
            if (lagIndex < 0 || Math.max(0, lag) > worstLag + 0.001f)
            {
                worstLag = Math.max(0, lag);
                lagIndex = index;
                lagRole = role;
            }
            tailGap = error;
            tailLag = Math.max(0, lag);
            previous = index;
        }
        utils.setScriptVar(self, PREFIX + "tailGap", tailGap);
        utils.setScriptVar(self, PREFIX + "gapDetails", "tailGap=" + squad_monitor.tenth(tailGap)
                + " tailLag=" + squad_monitor.tenth(tailLag) + " worstGap=" + squad_monitor.tenth(worst)
                + " worstIndex=" + worstIndex + " worstRole=" + worstRole
                + " worstNominalGap=" + squad_monitor.tenth(worstNominal)
                + " worstLag=" + squad_monitor.tenth(worstLag) + " lagIndex=" + lagIndex + " lagRole=" + lagRole
                + " trailMode=sharedGuide lagMode=phaseOrCrossTrack lookAhead=" + LOOK_AHEAD
                + " worstTrailBack=" + (worstIndex >= 0 ? squad_monitor.tenth(backs[worstIndex]) : 0));
        int now = getGameTime();
        if (worstLag > HOLD_GAP && now >= utils.getIntScriptVar(self, PREFIX + "holdCooldown")
                && !utils.hasScriptVar(self, PREFIX + "holdSince"))
        {
            utils.setScriptVar(self, PREFIX + "holdSince", now);
        }
        boolean held = utils.hasScriptVar(self, PREFIX + "holdSince");
        if (held && (worstLag <= RECOVER_GAP || now - utils.getIntScriptVar(self, PREFIX + "holdSince") >= HOLD_SECONDS))
        {
            if (worstLag > RECOVER_GAP)
            {
                squad_monitor.event(self, "columnHoldTimeout", "gap=" + worstLag + " " + gapDetails(self) + " " + positions);
                utils.setScriptVar(self, PREFIX + "holdCooldown", now + 30);
            }
            utils.removeScriptVar(self, PREFIX + "holdSince");
            held = false;
        }
        if (held || !ready)
        {
            holdGuide(self);
        }
        else
        {
            capGuide(guide, slowest);
            marchGuide(self, guide);
        }
        for (int index = guideIndex + 1; index < actors.length; index++)
        {
            if (ideals[index] == null)
            {
                continue;
            }
            boolean paused = held || !ready;
            location goal = paused ? new location(ideals[index]) : guideTrailPoint(trail, forward, backs[index] - LOOK_AHEAD);
            if (goal == null)
            {
                continue;
            }
            goal.y = getHeightAtLocation(goal.x, goal.z);
            dictionary order = new dictionary();
            order.put("owner", self);
            order.put("generation", getIntObjVar(self, GENERATION));
            order.put("epoch", getIntObjVar(self, EPOCH));
            order.put("guide", guide);
            order.put("target", goal);
            // Match cruise near the correct phase; retained native walk-speed
            // headroom is used only to close a real longitudinal gap.
            order.put("speed", Math.max(0.1f, cruise + Math.max(-0.4f, Math.min(0.7f, lags[index] * 0.15f))));
            order.put("held", paused ? 1 : 0);
            order.put("ahead", lags[index] < -LOOK_AHEAD + 2.0f ? 1 : 0);
            messageTo(actors[index], "columnOrder", order, 0.0f, false);
        }
        squad_monitor.event(self, "columnHeartbeat", "state=" + (held ? "holding" : "marching")
                + " members=" + alive + " mounted=" + mounted + " " + gapDetails(self) + " gapSample=current "
                + "slowestWalk=" + squad_monitor.tenth(slowest) + " guideWalk=" + squad_monitor.tenth(getWalkSpeed(guide))
                + " guidePercent=" + getMovementPercent(guide) + " " + positions);
    }

    public int OnUnloadedFromMemory(obj_id self) throws InterruptedException
    {
        setObjVar(self, SERIAL, getIntObjVar(self, SERIAL) + 1);
        return SCRIPT_CONTINUE;
    }

    public int OnDestroy(obj_id self) throws InterruptedException
    {
        setObjVar(self, SERIAL, getIntObjVar(self, SERIAL) + 1);
        cleanup(self);
        return SCRIPT_CONTINUE;
    }

    public int OnDetach(obj_id self) throws InterruptedException
    {
        return OnDestroy(self);
    }
}
