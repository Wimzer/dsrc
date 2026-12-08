package script.systems.npc_mount;

import script.*;
import script.library.ai_lib;
import script.library.chat;
import script.library.utils;

// Membership/state owner attached additively to the existing leader exterior
// spawn egg.  The stock POI scripts remain the only creation/respawn owner.
public class squad_coordinator extends script.base_script
{
    public static final String TABLE = "datatables/npc_mount/squads.iff";
    public static final String ROUTE_TABLE = "datatables/npc_mount/patrol_routes.iff";
    public static final String SECTION_TABLE = "datatables/npc_mount/formation_sections.iff";
    public static final String PREFIX = "npcMountSquad.coordinator.";

    public static final String OBJVAR_PROFILE = PREFIX + "profile";
    public static final String OBJVAR_LEADER_SPAWNER = PREFIX + "leaderSpawner";
    public static final String OBJVAR_ESCORT_1_SPAWNER = PREFIX + "escort1Spawner";
    public static final String OBJVAR_ESCORT_2_SPAWNER = PREFIX + "escort2Spawner";
    public static final String OBJVAR_ROUTE_NAME = PREFIX + "routeName";
    public static final String OBJVAR_ROUTE = PREFIX + "route";
    public static final String OBJVAR_ASSEMBLY = PREFIX + "assembly";
    public static final String OBJVAR_ASSEMBLY_RADIUS = PREFIX + "assemblyRadius";
    public static final String OBJVAR_REAR_DISTANCE = PREFIX + "rearDistance";
    public static final String OBJVAR_LATERAL_DISTANCE = PREFIX + "lateralDistance";
    public static final String OBJVAR_EPOCH = PREFIX + "epoch";
    public static final String OBJVAR_GENERATION = PREFIX + "generation";
    public static final String OBJVAR_STATE = PREFIX + "state";
    public static final String OBJVAR_MEMBERS = PREFIX + "members";
    public static final String OBJVAR_MEMBER_COUNT = PREFIX + "memberCount";
    // Four-escort sites select trail pairs through escortCount data. The absent/
    // legacy three-member count keeps the original two-escort PoC contract.
    public static final String SHARED_TRAIL = PREFIX + "guideTrail";
    public static final String TRAIL_STAMP = PREFIX + "guideTrailStamp";
    public static final int GUIDE_TRAIL_POINTS = 512;
    public static final float GUIDE_LOOK_AHEAD = 3.0f;
    public static final float GUIDE_CRUISE_LOOK_AHEAD = 6.0f;
    public static final float GUIDE_HOLD_STEP = 1.0f;

    public static boolean usesGuideTrail(obj_id coordinator) throws InterruptedException
    {
        return isIdValid(coordinator) && exists(coordinator) && memberCount(coordinator) > 3;
    }

    public static int memberCount(obj_id coordinator) throws InterruptedException
    {
        int count = getIntObjVar(coordinator, OBJVAR_MEMBER_COUNT);
        return count >= 1 && count <= squad_state.MAX_ROLE_COUNT ? count : squad_state.ROLE_COUNT;
    }
    public static final String OBJVAR_READY_MASK = PREFIX + "readyMask";
    public static final String OBJVAR_COMBAT_MASK = PREFIX + "combatMask";
    public static final String OBJVAR_RECOVERY_MASK = PREFIX + "recoveryMask";
    public static final String OBJVAR_ASSEMBLED_MASK = PREFIX + "assembledMask";
    public static final String OBJVAR_CASUALTY = PREFIX + "casualty";
    public static final String OBJVAR_ON_FOOT_LEADER = PREFIX + "onFootLeader";
    public static final String OBJVAR_INTERRUPTED_STATE = PREFIX + "interruptedState";
    public static final String OBJVAR_FAILURE = PREFIX + "failure";

    public static final String SCRIPTVAR_ACTIVE = PREFIX + "active";
    public static final String SCRIPTVAR_ROUTE = PREFIX + "route";
    public static final String SCRIPTVAR_SECTIONS = PREFIX + "sections";
    public static final String SCRIPTVAR_SECTION_FILE = PREFIX + "sectionFile";
    public static final String SCRIPTVAR_SECTION_REVISION = PREFIX + "sectionRevision";
    // Set when the route has no single-file sections: the squad always walks in the triangle.
    public static final String SCRIPTVAR_SECTIONS_NONE = PREFIX + "sectionsNone";
    public static final String SCRIPTVAR_FORMATION_HOLD_COUNTER = PREFIX + "formationHoldCounter";
    public static final String SCRIPTVAR_FORMATION_HOLD_TOKEN = PREFIX + "formationHoldToken";
    public static final String SCRIPTVAR_FORMATION_HOLD_EPOCH = PREFIX + "formationHoldEpoch";
    public static final String SCRIPTVAR_FORMATION_HOLD_GENERATION = PREFIX + "formationHoldGeneration";
    public static final String SCRIPTVAR_FORMATION_HOLD_LEADER = PREFIX + "formationHoldLeader";
    public static final String SCRIPTVAR_FORMATION_HELD = PREFIX + "formationHeld";
    public static final String SCRIPTVAR_FORMATION_RESUMING = PREFIX + "formationResuming";
    public static final String SCRIPTVAR_FORMATION_HOLD_SINCE = PREFIX + "formationHoldSince";
    public static final String SCRIPTVAR_FORMATION_HOLD_COOLDOWN = PREFIX + "formationHoldCooldown";
    public static final int FORMATION_HOLD_SECONDS = 45;
    public static final String GUIDE_HOLD_BACK = PREFIX + "guideHoldBack";
    public static final String GUIDE_HOLD_HEAD = PREFIX + "guideHoldHead";
    public static final String GUIDE_HOLD_STAMP = PREFIX + "guideHoldStamp";
    public static final String SCRIPTVAR_DEPART_ATTEMPT = PREFIX + "departAttempt";
    public static final String SCRIPTVAR_DEPART_INDEX = PREFIX + "departIndex";
    public static final String SCRIPTVAR_DEPART_PROGRESS = PREFIX + "departProgress";
    public static final String SCRIPTVAR_DEPART_PROGRESS_TIME = PREFIX + "departProgressTime";
    public static final String SCRIPTVAR_DEPART_DEADLINE = PREFIX + "departDeadline";
    public static final String SCRIPTVAR_PATROL_START = PREFIX + "patrolStart";
    public static final int MAX_DEPART_ATTEMPTS = 3;
    public static final int DEPART_STALL_SECONDS = 15;
    public static final String SCRIPTVAR_LEADER_PROGRESS = PREFIX + "leaderProgress";
    public static final String SCRIPTVAR_LEADER_PROGRESS_STAMP = PREFIX + "leaderProgressStamp";
    public static final String SCRIPTVAR_LEADER_STILL_TICKS = PREFIX + "leaderStillTicks";
    public static final int LEADER_STALL_HEARTBEATS = 3;

    public squad_coordinator()
    {
    }

    public int OnAttach(obj_id self) throws InterruptedException
    {
        activateSquad(self);
        return SCRIPT_CONTINUE;
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        activateSquad(self);
        return SCRIPT_CONTINUE;
    }

    public void activateSquad(obj_id self) throws InterruptedException
    {
        if (!isIdValid(self) || !exists(self) || !loadProfile(self))
        {
            return;
        }
        if (!utils.hasScriptVar(self, SCRIPTVAR_ACTIVE))
        {
            int epoch = hasObjVar(self, OBJVAR_EPOCH) ? getIntObjVar(self, OBJVAR_EPOCH) + 1 : 1;
            if (epoch <= 0)
            {
                epoch = 1;
            }
            setObjVar(self, OBJVAR_EPOCH, epoch);
            if (!hasObjVar(self, OBJVAR_GENERATION) || getIntObjVar(self, OBJVAR_GENERATION) <= 0)
            {
                setObjVar(self, OBJVAR_GENERATION, 1);
            }
            if (!hasObjVar(self, OBJVAR_STATE))
            {
                setState(self, squad_state.ASSEMBLING);
            }
            utils.setScriptVar(self, SCRIPTVAR_ACTIVE, 1);
            squad_monitor.event(self, "active", "epoch=" + epoch);
            squad_monitor.start(self);
            if (!hasObjVar(self, "npcMountPatrol.site"))
            {
                squad_monitor.startCensus(self);
            }
        }
        reconcile(self);
        if (getBooleanObjVar(self, OBJVAR_CASUALTY)
                && squad_state.recoveryComplete(mask(self, OBJVAR_COMBAT_MASK), mask(self, OBJVAR_RECOVERY_MASK)))
        {
            finishRecovery(self);
        }
        else
        {
            recoverMovement(self);
        }
        tryDeparture(self);
    }

    public boolean loadProfile(obj_id self) throws InterruptedException
    {
        // A failed reload must not leave an older route available to commands.
        utils.removeScriptVar(self, SCRIPTVAR_ROUTE);
        if (!dataTableOpen(TABLE))
        {
            fail(self, "configurationTable");
            return false;
        }
        int selected = -1;
        int rows = dataTableGetNumRows(TABLE);
        for (int row = 0; row < rows; row++)
        {
            String configured = squad_binding.spawner(self, TABLE, row, "coordinatorSpawner");
            if (configured != null && configured.equals(self.toString()))
            {
                if (selected != -1)
                {
                    fail(self, "configurationAmbiguous");
                    return false;
                }
                selected = row;
            }
        }
        if (selected < 0 || !validProfileRow(self, selected))
        {
            fail(self, selected < 0 ? "configurationMissing" : "configurationInvalid");
            return false;
        }
        String profile = dataTableGetString(TABLE, selected, "name");
        String leader = squad_binding.spawner(self, TABLE, selected, "leaderSpawner");
        String escort1 = squad_binding.spawner(self, TABLE, selected, "escort1Spawner");
        String escort2 = squad_binding.spawner(self, TABLE, selected, "escort2Spawner");
        String routeName = dataTableGetString(TABLE, selected, "patrolRoute");
        location assembly = hasObjVar(self, OBJVAR_ASSEMBLY) ? getLocationObjVar(self, OBJVAR_ASSEMBLY) : getLocation(self);
        if (assembly == null || isIdValid(assembly.cell))
        {
            fail(self, "assemblyLocation");
            return false;
        }
        // The exterior egg's authored Y can be below the ground outside the city.
        // Preserve its durable X/Z origin, but assemble and regroup on the terrain,
        // just as loadRoute projects every patrol point onto the terrain.
        assembly = new location(assembly);
        assembly.y = getHeightAtLocation(assembly.x, assembly.z);
        location[] route = loadRoute(routeName, assembly);
        if (route == null)
        {
            fail(self, "patrolRoute");
            return false;
        }
        float[] sections = loadSections(routeName);
        if (sections == null)
        {
            fail(self, "formationSections");
            return false;
        }
        setObjVar(self, OBJVAR_PROFILE, profile);
        setObjVar(self, OBJVAR_LEADER_SPAWNER, leader);
        setObjVar(self, OBJVAR_ESCORT_1_SPAWNER, escort1);
        setObjVar(self, OBJVAR_ESCORT_2_SPAWNER, escort2);
        setObjVar(self, OBJVAR_ROUTE_NAME, routeName);
        setObjVar(self, OBJVAR_ASSEMBLY, assembly);
        setObjVar(self, OBJVAR_ASSEMBLY_RADIUS, dataTableGetFloat(TABLE, selected, "assemblyRadius"));
        setObjVar(self, OBJVAR_REAR_DISTANCE, dataTableGetFloat(TABLE, selected, "rearDistance"));
        setObjVar(self, OBJVAR_LATERAL_DISTANCE, dataTableGetFloat(TABLE, selected, "lateralDistance"));
        if (sections.length == 0)
        {
            utils.removeScriptVar(self, SCRIPTVAR_SECTIONS);
            utils.setScriptVar(self, SCRIPTVAR_SECTIONS_NONE, 1);
        }
        else
        {
            utils.removeScriptVar(self, SCRIPTVAR_SECTIONS_NONE);
            utils.setScriptVar(self, SCRIPTVAR_SECTIONS, sections);
        }
        // Keep only identity/origin durable. A full location array can exceed the
        // native 1000-byte objvar value limit; initialize rebuilds this cache from
        // the current route table, as loadProfile has always done.
        utils.setScriptVar(self, SCRIPTVAR_ROUTE, route);
        if (patrolRoute(self) == null)
        {
            fail(self, "patrolRouteCache");
            return false;
        }
        removeObjVar(self, OBJVAR_ROUTE); // discard a legacy shorter route only after successful reconstruction
        removeObjVar(self, OBJVAR_FAILURE);
        return true;
    }

    public location[] patrolRoute(obj_id self) throws InterruptedException
    {
        location[] route = utils.getLocationArrayScriptVar(self, SCRIPTVAR_ROUTE);
        return route != null && route.length >= 3 && route.length <= 128 ? route : null;
    }

    public boolean validProfileRow(obj_id self, int row) throws InterruptedException
    {
        String name = dataTableGetString(TABLE, row, "name");
        String coordinator = squad_binding.spawner(self, TABLE, row, "coordinatorSpawner");
        String leader = squad_binding.spawner(self, TABLE, row, "leaderSpawner");
        String escort1 = squad_binding.spawner(self, TABLE, row, "escort1Spawner");
        String escort2 = squad_binding.spawner(self, TABLE, row, "escort2Spawner");
        String route = dataTableGetString(TABLE, row, "patrolRoute");
        float radius = dataTableGetFloat(TABLE, row, "assemblyRadius");
        float rear = dataTableGetFloat(TABLE, row, "rearDistance");
        float lateral = dataTableGetFloat(TABLE, row, "lateralDistance");
        boolean solo = squad_binding.noEscorts(escort1, escort2);
        return nonempty(name) && nonempty(coordinator) && nonempty(leader) && nonempty(escort1)
                && nonempty(escort2) && nonempty(route) && coordinator.equals(leader)
                && isIdValid(squad_member.parseSpawner(coordinator)) && isIdValid(squad_member.parseSpawner(leader))
                && (solo || (!leader.equals(escort1) && !leader.equals(escort2) && !escort1.equals(escort2)
                && isIdValid(squad_member.parseSpawner(escort1)) && isIdValid(squad_member.parseSpawner(escort2))))
                && radius > 0.0f && radius <= 64.0f
                && (solo ? rear == 0.0f && lateral == 0.0f
                : rear > 0.0f && rear <= 64.0f && lateral >= 0.0f && lateral <= 64.0f);
    }

    public boolean nonempty(String value)
    {
        return value != null && value.length() > 0;
    }

    public location[] loadRoute(String routeName, location assembly) throws InterruptedException
    {
        if (!dataTableOpen(ROUTE_TABLE))
        {
            return null;
        }
        int count = 0;
        int rows = dataTableGetNumRows(ROUTE_TABLE);
        for (int row = 0; row < rows; row++)
        {
            if (routeName.equals(dataTableGetString(ROUTE_TABLE, row, "route")))
            {
                count++;
            }
        }
        if (count < 3 || count > 128)
        {
            return null;
        }
        location[] route = new location[count];
        int index = 0;
        for (int row = 0; row < rows; row++)
        {
            if (routeName.equals(dataTableGetString(ROUTE_TABLE, row, "route")))
            {
                float x = dataTableGetFloat(ROUTE_TABLE, row, "x");
                float z = dataTableGetFloat(ROUTE_TABLE, row, "z");
                if (x != x || z != z || x < -8192.0f || x > 8192.0f || z < -8192.0f || z > 8192.0f)
                {
                    return null;
                }
                location point = new location(assembly);
                point.x += x;
                point.z += z;
                point.y = getHeightAtLocation(point.x, point.z);
                route[index++] = point;
            }
        }
        return route;
    }

    public void setState(obj_id self, int state) throws InterruptedException
    {
        int previous = hasObjVar(self, OBJVAR_STATE) ? getIntObjVar(self, OBJVAR_STATE) : -1;
        setObjVar(self, OBJVAR_STATE, state);
        if (previous != state)
        {
            squad_monitor.event(self, "state", "from=" + squad_monitor.stateName(previous) + " to=" + squad_monitor.stateName(state));
        }
    }

    public int squadMonitorCensus(obj_id self, dictionary params) throws InterruptedException
    {
        squad_monitor.censusRow(self, params);
        return SCRIPT_CONTINUE;
    }

    public int squadMonitorTerrain(obj_id self, dictionary params) throws InterruptedException
    {
        squad_monitor.terrainRow(self, params);
        return SCRIPT_CONTINUE;
    }

    public int squadMonitorHeartbeat(obj_id self, dictionary params) throws InterruptedException
    {
        if (!squad_monitor.current(self, params))
        {
            return SCRIPT_CONTINUE;
        }
        checkDeparture(self);
        tryFormationResume(self); // Bound holds even if no escort sends a recovered notice.
        squad_member.checkPatrolRecovery(self); // Retain failed/idle patrol work across temporary guards.
        obj_id scout = members(self)[squad_state.ROLE_LEADER];
        if (mounted_sandtrooper.scoutRecoveryActive(scout))
        {
            messageTo(scout, "checkScoutRecovery", null, 0.0f, false);
        }
        checkCalmLeaderProgress(self);
        squad_member.observeSoloPatrol(self);
        int state = getIntObjVar(self, OBJVAR_STATE);
        boolean testBroadcast = squad_monitor.testBroadcastDue(params);
        if ((squad_monitor.COORDINATE_CHAT || testBroadcast) && hasObjVar(self, OBJVAR_MEMBERS))
        {
            obj_id leader = members(self)[squad_state.ROLE_LEADER];
            if (validMountedLeader(leader))
            {
                location at = getLocation(leader);
                if (at != null && !isIdValid(at.cell))
                {
                    String status = formationHoldActive(self) ? "holding" : squad_monitor.stateName(state);
                    if (squad_monitor.COORDINATE_CHAT)
                    {
                        chat.chat(leader, (squad_binding.soloProfile(self) ? "scout " : "patrol ") + getStringObjVar(self, OBJVAR_PROFILE)
                                + " at /way " + at.area + " " + Math.round(at.x) + " " + Math.round(at.z)
                                + " (" + status + ")");
                    }
                    if (testBroadcast)
                    {
                        String name = squad_binding.soloProfile(self) ? "Imperial Scout" : getStringObjVar(self, OBJVAR_PROFILE);
                        sendSystemMessagePlanetTestingOnly("[npc_mount] " + name + ": " + status
                                + " at /way " + at.area + " " + Math.round(at.x) + " " + Math.round(at.z));
                    }
                }
            }
        }
        if (squad_monitor.heartbeatState(state))
        {
            obj_id[] current = members(self);
            String detail = "state=" + squad_monitor.stateName(state)
                    + " mode=" + (utils.getIntScriptVar(self, SCRIPTVAR_SECTION_FILE) != 0 ? "file" : "open")
                    + " hold=" + (formationHoldActive(self) ? 1 : 0)
                    + " " + squad_monitor.where("leader", current[squad_state.ROLE_LEADER]);
            for (int role = 1; role < current.length; role++)
            {
                detail += " " + squad_monitor.where("e" + role, current[role]);
            }
            if (state == squad_state.ASSEMBLING)
            {
                location assembly = getLocationObjVar(self, OBJVAR_ASSEMBLY);
                detail += " occupied=" + occupiedMask(self) + " ready=" + mask(self, OBJVAR_READY_MASK)
                        + " assembled=" + currentAssembledMask(self)
                        + " mounted=" + (validMountedLeader(current[squad_state.ROLE_LEADER]) ? 1 : 0)
                        + " calm=" + (allMembersCalm(self) ? 1 : 0)
                        + " assembly=" + (assembly == null ? "none" : squad_monitor.tenth(assembly.x)
                        + "," + squad_monitor.tenth(assembly.y) + "," + squad_monitor.tenth(assembly.z));
            }
            for (int role = 1; role < memberCount(self); role++)
            {
                if (!squad_binding.soloProfile(self) && living(current[role]))
                {
                    detail += " gap" + role + "=" + squad_monitor.tenth(escortSlotDistance(self, current[role], role));
                    if (usesGuideTrail(self))
                    {
                        location offset = formationOffset(self, role);
                        detail += " lag" + role + "=" + squad_monitor.tenth(squad_member.formationSeparation(
                                current[0], current[role], offset.x, offset.z));
                    }
                }
            }
            squad_monitor.event(self, "heartbeat", detail);
        }
        messageTo(self, squad_monitor.HEARTBEAT, params, squad_monitor.HEARTBEAT_SECONDS, false);
        return SCRIPT_CONTINUE;
    }

    public void checkCalmLeaderProgress(obj_id self) throws InterruptedException
    {
        int state = getIntObjVar(self, OBJVAR_STATE);
        obj_id leader = members(self)[squad_state.ROLE_LEADER];
        int movement = living(leader) ? aiGetMovementState(leader) : MOVEMENT_IDLE;
        if ((state != squad_state.DEPARTING && state != squad_state.PATROLLING)
                || !validMountedLeader(leader) || !allMembersCalm(self)
                || formationHoldActive(self) || hasSuspendedMovement(leader)
                || (movement != MOVEMENT_MOVE && movement != MOVEMENT_PATROL))
        {
            utils.removeScriptVar(self, SCRIPTVAR_LEADER_PROGRESS);
            utils.removeScriptVar(self, SCRIPTVAR_LEADER_STILL_TICKS);
            return;
        }
        location at = getLocation(leader);
        if (at == null || isIdValid(at.cell))
        {
            utils.removeScriptVar(self, SCRIPTVAR_LEADER_PROGRESS);
            utils.removeScriptVar(self, SCRIPTVAR_LEADER_STILL_TICKS);
            return;
        }
        String stamp = leader + ":" + getIntObjVar(self, OBJVAR_EPOCH) + ":" + getIntObjVar(self, OBJVAR_GENERATION);
        location previous = utils.getLocationScriptVar(self, SCRIPTVAR_LEADER_PROGRESS);
        if (previous == null || !stamp.equals(utils.getStringScriptVar(self, SCRIPTVAR_LEADER_PROGRESS_STAMP))
                || !at.area.equals(previous.area)
                || (at.x - previous.x) * (at.x - previous.x) + (at.z - previous.z) * (at.z - previous.z) > 0.25f)
        {
            utils.setScriptVar(self, SCRIPTVAR_LEADER_PROGRESS, new location(at));
            utils.setScriptVar(self, SCRIPTVAR_LEADER_PROGRESS_STAMP, stamp);
            utils.setScriptVar(self, SCRIPTVAR_LEADER_STILL_TICKS, 0);
            return;
        }
        int ticks = utils.getIntScriptVar(self, SCRIPTVAR_LEADER_STILL_TICKS);
        if (ticks >= LEADER_STALL_HEARTBEATS)
        {
            return;
        }
        utils.setScriptVar(self, SCRIPTVAR_LEADER_STILL_TICKS, ++ticks);
        if (ticks == LEADER_STALL_HEARTBEATS)
        {
            // Diagnostic only. Native canMove() has no script binding: posture
            // and forceNoMovement are evidence, not an emulation of its table.
            squad_monitor.event(self, "leaderNoProgress", "actor=" + leader + " state=" + squad_monitor.stateName(state)
                    + " heartbeats=" + ticks + " movement=" + movement + " x=" + squad_monitor.tenth(at.x)
                    + " y=" + squad_monitor.tenth(at.y) + " z=" + squad_monitor.tenth(at.z)
                    + " groundY=" + squad_monitor.tenth(getHeightAtLocation(at.x, at.z))
                    + " posture=" + getPosture(leader) + " canMove=unavailable"
                    + " forceNoMovement=" + (hasObjVar(leader, "forceNoMovement") ? 1 : 0));
        }
    }

    public int squadEvent(obj_id self, dictionary params) throws InterruptedException
    {
        if (params == null || !hasObjVar(self, OBJVAR_PROFILE))
        {
            return SCRIPT_CONTINUE;
        }
        obj_id actor = params.getObjId("actor");
        String event = params.getString("event");
        if (!isIdValid(actor) || event == null)
        {
            return SCRIPT_CONTINUE;
        }
        if ("register".equals(event))
        {
            registerMember(self, actor);
            return SCRIPT_CONTINUE;
        }
        int role = roleOfMember(self, actor);
        if (!squad_state.validRole(role))
        {
            // A first callback can race its registration message.  Register only
            // through actual configured provenance, then resolve the slot again.
            registerMember(self, actor);
            role = roleOfMember(self, actor);
            if (!squad_state.validRole(role))
            {
                return SCRIPT_CONTINUE;
            }
        }
        int eventEpoch = params.getInt("epoch");
        int eventGeneration = params.getInt("generation");
        boolean formationEvent = isFormationEvent(event);
        if (formationEvent && !validFormationEnvelope(self, actor, role, event, params, eventEpoch, eventGeneration))
        {
            return SCRIPT_CONTINUE;
        }
        if ((eventEpoch != 0 && eventEpoch != getIntObjVar(self, OBJVAR_EPOCH))
                || (eventGeneration != 0 && eventGeneration != getIntObjVar(self, OBJVAR_GENERATION)))
        {
            return SCRIPT_CONTINUE;
        }

        if (!formationEvent && !"formationSectionCheck".equals(event))
        {
            squad_monitor.event(self, "member", "role=" + role + " actor=" + actor + " what=" + event);
        }
        if ("formationSectionCheck".equals(event))
        {
            if (usesGuideTrail(self) && formationHoldActive(self) && allMembersCalm(self)
                    && getIntObjVar(self, OBJVAR_STATE) == squad_state.PATROLLING
                    && !getBooleanObjVar(self, OBJVAR_CASUALTY)
                    && !guideTrailReady(self, members(self)[squad_state.ROLE_LEADER]))
            {
                // A jump/reload can invalidate a held trail. Reuse the saved
                // native patrol to open fresh history; do not wait forever for
                // slots which cannot exist while the leader remains suspended.
                clearFormationHold(self);
                restoreAfterFormationHold(self);
            }
            refreshSectionFormation(self);
            return SCRIPT_CONTINUE;
        }
        if ("formationTooFar".equals(event))
        {
            beginFormationHold(self, actor, role);
            return SCRIPT_CONTINUE;
        }
        if ("formationRecovered".equals(event))
        {
            tryFormationResume(self);
            return SCRIPT_CONTINUE;
        }
        if ("formationHeld".equals(event))
        {
            utils.setScriptVar(self, SCRIPTVAR_FORMATION_HELD, 1);
            tryFormationResume(self);
            return SCRIPT_CONTINUE;
        }
        if ("formationResumed".equals(event))
        {
            clearFormationHold(self);
            if (utils.hasScriptVar(actor, squad_member.SCRIPTVAR_PATROL_RETRY_PENDING))
            {
                restoreAfterFormationHold(self);
            }
            return SCRIPT_CONTINUE;
        }
        if ("formationResumeDeferred".equals(event))
        {
            // A member can move after the coordinator's sample but before the
            // queued resume reaches the leader. Fresh escort checks retry it.
            utils.removeScriptVar(self, SCRIPTVAR_FORMATION_RESUMING);
            return SCRIPT_CONTINUE;
        }
        if ("formationHoldFailed".equals(event))
        {
            fail(self, "formationHoldFailed");
            clearFormationHold(self);
            restoreAfterFormationHold(self);
            return SCRIPT_CONTINUE;
        }

        if ("mountedReady".equals(event))
        {
            if (role == squad_state.ROLE_LEADER && validMountedLeader(actor))
            {
                setMask(self, OBJVAR_READY_MASK, squad_state.add(mask(self, OBJVAR_READY_MASK), role));
                tryDeparture(self);
            }
            return SCRIPT_CONTINUE;
        }
        if ("combatEntered".equals(event))
        {
            clearFormationHold(self);
            int state = getIntObjVar(self, OBJVAR_STATE);
            setMask(self, OBJVAR_COMBAT_MASK, squad_state.add(mask(self, OBJVAR_COMBAT_MASK), role));
            setMask(self, OBJVAR_RECOVERY_MASK, squad_state.add(mask(self, OBJVAR_RECOVERY_MASK), role));
            if (state != squad_state.COMBAT)
            {
                advanceSectionRevision(self);
                setObjVar(self, OBJVAR_INTERRUPTED_STATE, state);
                setState(self, squad_state.COMBAT);
                sendAll(self, "combat");
            }
            return SCRIPT_CONTINUE;
        }
        if ("combatExited".equals(event))
        {
            setMask(self, OBJVAR_COMBAT_MASK, squad_state.remove(mask(self, OBJVAR_COMBAT_MASK), role));
            finishRecovery(self);
            return SCRIPT_CONTINUE;
        }
        if ("tetherComplete".equals(event))
        {
            setMask(self, OBJVAR_COMBAT_MASK, squad_state.remove(mask(self, OBJVAR_COMBAT_MASK), role));
            setMask(self, OBJVAR_RECOVERY_MASK, squad_state.remove(mask(self, OBJVAR_RECOVERY_MASK), role));
            finishRecovery(self);
            return SCRIPT_CONTINUE;
        }
        if ("terminalRetire".equals(event) || "lostPair".equals(event))
        {
            boolean interruptedFormationHold = formationHoldActive(self);
            clearFormationHold(self);
            if (role == squad_state.ROLE_LEADER && departed(self) && living(actor))
            {
                // A genuine forced dismount remains terminal for the mount pair,
                // but not for this living squad generation.
                setObjVar(self, OBJVAR_ON_FOOT_LEADER, 1);
                setMask(self, OBJVAR_READY_MASK, squad_state.add(mask(self, OBJVAR_READY_MASK), role));
                finishRecovery(self);
                if (interruptedFormationHold && getIntObjVar(self, OBJVAR_STATE) == squad_state.PATROLLING)
                {
                    recoverMovement(self);
                }
            }
            else if (role == squad_state.ROLE_LEADER)
            {
                setMask(self, OBJVAR_READY_MASK, squad_state.remove(mask(self, OBJVAR_READY_MASK), role));
            }
            return SCRIPT_CONTINUE;
        }
        if ("memberLost".equals(event))
        {
            loseMember(self, role, actor);
            return SCRIPT_CONTINUE;
        }
        if ("unloaded".equals(event))
        {
            // An unloaded object cannot remain an actionable member reference.
            // Its normal initialize handshake can reclaim the configured slot.
            loseMember(self, role, actor);
            return SCRIPT_CONTINUE;
        }
        if ("assemblyArrived".equals(event))
        {
            if (isAssembled(self, actor))
            {
                setMask(self, OBJVAR_ASSEMBLED_MASK, squad_state.add(mask(self, OBJVAR_ASSEMBLED_MASK), role));
                if (getIntObjVar(self, OBJVAR_STATE) == squad_state.REGROUPING
                        && (mask(self, OBJVAR_ASSEMBLED_MASK) & occupiedMask(self)) == occupiedMask(self))
                {
                    setState(self, squad_state.ASSEMBLING);
                    tryDeparture(self);
                }
            }
            return SCRIPT_CONTINUE;
        }
        if ("departed".equals(event))
        {
            if (role == squad_state.ROLE_LEADER && currentDepartureOrder(self, actor, params.getInt("departAttempt"), eventEpoch, eventGeneration))
            {
                utils.setScriptVar(self, SCRIPTVAR_PATROL_START, utils.getIntScriptVar(self, SCRIPTVAR_DEPART_INDEX));
                setState(self, squad_state.PATROLLING);
                sendPatrolFormation(self, false);
            }
            return SCRIPT_CONTINUE;
        }
        if ("calmReady".equals(event))
        {
            if (formationHoldActive(self) && role == squad_state.ROLE_LEADER)
            {
                if (hasSuspendedMovement(actor))
                {
                    tryFormationResume(self);
                    return SCRIPT_CONTINUE;
                }
                if (utils.hasScriptVar(self, SCRIPTVAR_FORMATION_RESUMING)
                        && !utils.hasScriptVar(actor, squad_member.SCRIPTVAR_PATROL_RETRY_PENDING))
                {
                    // Native resume clears the saved pointer before applying its
                    // pending movement. Its tokened acknowledgement settles this
                    // hold; an explicit path failure below must still override it.
                    return SCRIPT_CONTINUE;
                }
                // The script token cannot keep a vanished native patrol held.
                // This also repairs an orphaned token after an unacknowledged resume.
                squad_monitor.event(self, "formationHoldLostPatrol", "actor=" + actor
                        + " token=" + utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_TOKEN));
                clearFormationHold(self);
            }
            if (squad_state.mayRestoreMovement(getIntObjVar(self, OBJVAR_STATE), mask(self, OBJVAR_COMBAT_MASK),
                    mask(self, OBJVAR_RECOVERY_MASK), getBooleanObjVar(self, OBJVAR_CASUALTY)))
            {
                refreshSectionFormation(self);
                sendMovementForRole(self, role, true);
            }
            else if (getIntObjVar(self, OBJVAR_STATE) == squad_state.REGROUPING
                    && !ai_lib.isInCombat(actor) && !aiIsTethered(actor))
            {
                sendCommand(self, actor, role, isAssembled(self, actor) ? "hold" : "return");
            }
            else if (getIntObjVar(self, OBJVAR_STATE) == squad_state.ASSEMBLING)
            {
                tryDeparture(self);
            }
            return SCRIPT_CONTINUE;
        }
        if ("commandFailed".equals(event))
        {
            fail(self, "memberCommandFailed:" + role);
            if (role == squad_state.ROLE_LEADER && currentDepartureOrder(self, actor, params.getInt("departAttempt"), eventEpoch, eventGeneration)
                    && "departPathNotFound".equals(params.getString("failure")))
            {
                advanceDeparture(self, "pathNotFound");
            }
        }
        return SCRIPT_CONTINUE;
    }

    public void registerMember(obj_id self, obj_id actor) throws InterruptedException
    {
        int role = roleForActor(self, actor);
        if (!roleEnabled(self, role) || !living(actor))
        {
            return;
        }
        obj_id[] members = members(self);
        obj_id current = members[role];
        if (isIdValid(current) && current != actor && memberMatchesRole(self, current, role))
        {
            // Never replace a living foreign generation merely because another
            // object claims the same role.
            return;
        }
        members[role] = actor;
        setObjVar(self, OBJVAR_MEMBERS, members);
        int ready = mask(self, OBJVAR_READY_MASK);
        if (role != squad_state.ROLE_LEADER || (getBooleanObjVar(self, OBJVAR_ON_FOOT_LEADER) && departed(self)))
        {
            ready = squad_state.add(ready, role);
        }
        if (role == squad_state.ROLE_LEADER && validMountedLeader(actor))
        {
            ready = squad_state.add(ready, role);
        }
        setMask(self, OBJVAR_READY_MASK, ready);
        if (isAssembled(self, actor))
        {
            setMask(self, OBJVAR_ASSEMBLED_MASK, squad_state.add(mask(self, OBJVAR_ASSEMBLED_MASK), role));
        }
        sendCommand(self, actor, role, "bound");
        int state = getIntObjVar(self, OBJVAR_STATE);
        if (state == squad_state.PATROLLING)
        {
            if (formationHoldActive(self) && role == squad_state.ROLE_LEADER)
            {
                sendCommand(self, actor, role, "formationHold");
            }
            else
            {
                sendMovementForRole(self, role, true);
            }
        }
        else if (state == squad_state.DEPARTING)
        {
            sendCommand(self, actor, role, role == squad_state.ROLE_LEADER ? "depart" : "follow");
        }
        else if (state == squad_state.REGROUPING)
        {
            sendCommand(self, actor, role, isAssembled(self, actor) ? "hold" : "return");
        }
        tryDeparture(self);
    }

    public void loseMember(obj_id self, int role, obj_id actor) throws InterruptedException
    {
        obj_id[] members = members(self);
        if (!roleEnabled(self, role) || members[role] != actor)
        {
            return;
        }
        clearFormationHold(self);
        members[role] = obj_id.NULL_ID;
        setObjVar(self, OBJVAR_MEMBERS, members);
        setMask(self, OBJVAR_READY_MASK, squad_state.remove(mask(self, OBJVAR_READY_MASK), role));
        setMask(self, OBJVAR_ASSEMBLED_MASK, squad_state.remove(mask(self, OBJVAR_ASSEMBLED_MASK), role));
        setMask(self, OBJVAR_COMBAT_MASK, squad_state.remove(mask(self, OBJVAR_COMBAT_MASK), role));
        setMask(self, OBJVAR_RECOVERY_MASK, squad_state.remove(mask(self, OBJVAR_RECOVERY_MASK), role));
        if (role == squad_state.ROLE_LEADER)
        {
            removeObjVar(self, OBJVAR_ON_FOOT_LEADER);
        }
        if (departed(self))
        {
            setObjVar(self, OBJVAR_CASUALTY, 1);
        }
        finishRecovery(self);
    }

    public void finishRecovery(obj_id self) throws InterruptedException
    {
        if (!squad_state.recoveryComplete(mask(self, OBJVAR_COMBAT_MASK), mask(self, OBJVAR_RECOVERY_MASK)))
        {
            return;
        }
        int state = getIntObjVar(self, OBJVAR_STATE);
        int interrupted = state == squad_state.COMBAT && hasObjVar(self, OBJVAR_INTERRUPTED_STATE)
                ? getIntObjVar(self, OBJVAR_INTERRUPTED_STATE) : state;
        if (getBooleanObjVar(self, OBJVAR_CASUALTY))
        {
            if (interrupted == squad_state.REGROUPING)
            {
                setState(self, squad_state.REGROUPING);
                removeObjVar(self, OBJVAR_INTERRUPTED_STATE);
                recoverMovement(self);
            }
            else
            {
                beginRegroup(self);
            }
        }
        else if (state == squad_state.COMBAT)
        {
            setState(self, interrupted);
            removeObjVar(self, OBJVAR_INTERRUPTED_STATE);
            if (interrupted == squad_state.ASSEMBLING)
            {
                tryDeparture(self);
            }
            else
            {
                recoverMovement(self);
            }
        }
        else if (state == squad_state.ASSEMBLING)
        {
            tryDeparture(self);
        }
    }

    public void beginRegroup(obj_id self) throws InterruptedException
    {
        if (getIntObjVar(self, OBJVAR_STATE) == squad_state.REGROUPING)
        {
            return;
        }
        clearFormationHold(self);
        int generation = getIntObjVar(self, OBJVAR_GENERATION) + 1;
        if (generation <= 0)
        {
            generation = 1;
        }
        setObjVar(self, OBJVAR_GENERATION, generation);
        if (squad_binding.soloProfile(self))
        {
            // No survivors to rally: the stock POI egg supplies the next rider.
            // A new solo generation assembles without escort returns or chatter.
            setState(self, squad_state.ASSEMBLING);
            removeObjVar(self, OBJVAR_INTERRUPTED_STATE);
            removeObjVar(self, OBJVAR_CASUALTY);
            setMask(self, OBJVAR_ASSEMBLED_MASK, currentAssembledMask(self));
            sendAll(self, "bound");
            tryDeparture(self);
            return;
        }
        setState(self, squad_state.REGROUPING);
        removeObjVar(self, OBJVAR_INTERRUPTED_STATE);
        setMask(self, OBJVAR_ASSEMBLED_MASK, currentAssembledMask(self));
        obj_id[] members = members(self);
        for (int role = 0; role < memberCount(self); role++)
        {
            if (memberMatchesRole(self, members[role], role))
            {
                sendCommand(self, members[role], role, "bound");
                if (!squad_state.contains(mask(self, OBJVAR_ASSEMBLED_MASK), role))
                {
                    sendCommand(self, members[role], role, "return");
                }
                else
                {
                    sendCommand(self, members[role], role, "hold");
                }
            }
        }
        if ((mask(self, OBJVAR_ASSEMBLED_MASK) & occupiedMask(self)) == occupiedMask(self))
        {
            setState(self, squad_state.ASSEMBLING);
            tryDeparture(self);
        }
    }

    public void tryDeparture(obj_id self) throws InterruptedException
    {
        if (getIntObjVar(self, OBJVAR_STATE) != squad_state.ASSEMBLING)
        {
            return;
        }
        if (patrolRoute(self) == null)
        {
            fail(self, "departureRoute");
            return;
        }
        reconcile(self);
        int occupied = occupiedMask(self);
        int assembled = currentAssembledMask(self);
        setMask(self, OBJVAR_ASSEMBLED_MASK, assembled);
        obj_id leader = members(self)[squad_state.ROLE_LEADER];
        boolean onFoot = getBooleanObjVar(self, OBJVAR_ON_FOOT_LEADER) && living(leader);
        boolean mounted = validMountedLeader(leader);
        if (!mounted && !onFoot)
        {
            setMask(self, OBJVAR_READY_MASK, squad_state.remove(mask(self, OBJVAR_READY_MASK), squad_state.ROLE_LEADER));
        }
        if (!squad_state.canDepart(getIntObjVar(self, OBJVAR_STATE), occupied, mask(self, OBJVAR_READY_MASK), assembled,
                mounted, onFoot, requiredMembers(self)) || !allMembersCalm(self))
        {
            return;
        }
        setState(self, squad_state.DEPARTING);
        clearFormationHold(self);
        removeObjVar(self, OBJVAR_CASUALTY);
        setMask(self, OBJVAR_COMBAT_MASK, 0);
        setMask(self, OBJVAR_RECOVERY_MASK, 0);
        utils.setScriptVar(self, SCRIPTVAR_DEPART_ATTEMPT, 1);
        utils.setScriptVar(self, SCRIPTVAR_DEPART_INDEX, 0);
        utils.setScriptVar(self, SCRIPTVAR_PATROL_START, 0);
        sendDepartureAttempt(self, "initial");
        sendEscorts(self, false);
    }

    public static boolean currentDepartureOrder(obj_id coordinator, obj_id actor, int attempt, int epoch, int generation) throws InterruptedException
    {
        if (!isIdValid(coordinator) || !exists(coordinator) || attempt <= 0 || epoch <= 0 || generation <= 0
                || getIntObjVar(coordinator, OBJVAR_STATE) != squad_state.DEPARTING
                || getIntObjVar(coordinator, OBJVAR_EPOCH) != epoch || getIntObjVar(coordinator, OBJVAR_GENERATION) != generation
                || utils.getIntScriptVar(coordinator, SCRIPTVAR_DEPART_ATTEMPT) != attempt)
        {
            return false;
        }
        obj_id[] roster = getObjIdArrayObjVar(coordinator, OBJVAR_MEMBERS);
        return roster != null && roster.length == memberCount(coordinator) && roster[squad_state.ROLE_LEADER] == actor;
    }

    public void sendDepartureAttempt(obj_id self, String reason) throws InterruptedException
    {
        location[] route = patrolRoute(self);
        int index = utils.getIntScriptVar(self, SCRIPTVAR_DEPART_INDEX);
        obj_id leader = members(self)[squad_state.ROLE_LEADER];
        if (route == null || index < 0 || index >= route.length || !memberMatchesRole(self, leader, squad_state.ROLE_LEADER))
        {
            fail(self, "departureOrder");
            return;
        }
        location at = getLocation(leader);
        int now = getGameTime();
        int seconds = Math.min(120, Math.max(30, (int) Math.ceil(getDistance(at, route[index])) + 15));
        utils.setScriptVar(self, SCRIPTVAR_DEPART_PROGRESS, new location(at));
        utils.setScriptVar(self, SCRIPTVAR_DEPART_PROGRESS_TIME, now);
        utils.setScriptVar(self, SCRIPTVAR_DEPART_DEADLINE, now + seconds);
        squad_monitor.event(self, "departAttempt", "actor=" + leader + " reason=" + reason
                + " attempt=" + utils.getIntScriptVar(self, SCRIPTVAR_DEPART_ATTEMPT) + " authored=" + (index + 1)
                + " x=" + squad_monitor.tenth(at.x) + " y=" + squad_monitor.tenth(at.y) + " z=" + squad_monitor.tenth(at.z)
                + " targetX=" + squad_monitor.tenth(route[index].x) + " targetY=" + squad_monitor.tenth(route[index].y)
                + " targetZ=" + squad_monitor.tenth(route[index].z) + " distance=" + squad_monitor.tenth(getDistance(at, route[index]))
                + " movement=" + aiGetMovementState(leader) + " epoch=" + getIntObjVar(self, OBJVAR_EPOCH)
                + " generation=" + getIntObjVar(self, OBJVAR_GENERATION));
        sendCommand(self, leader, squad_state.ROLE_LEADER, "depart");
    }

    // Uses the existing five-second monitor chain, only while departing.
    public void checkDeparture(obj_id self) throws InterruptedException
    {
        if (getIntObjVar(self, OBJVAR_STATE) != squad_state.DEPARTING || !allMembersCalm(self)
                || mask(self, OBJVAR_COMBAT_MASK) != 0 || mask(self, OBJVAR_RECOVERY_MASK) != 0
                || getBooleanObjVar(self, OBJVAR_CASUALTY) || occupiedMask(self) != requiredMembers(self))
        {
            return;
        }
        obj_id leader = members(self)[squad_state.ROLE_LEADER];
        location[] route = patrolRoute(self);
        int index = utils.getIntScriptVar(self, SCRIPTVAR_DEPART_INDEX);
        if (route == null || index < 0 || index >= route.length || !utils.hasScriptVar(self, SCRIPTVAR_DEPART_DEADLINE))
        {
            return;
        }
        location at = getLocation(leader);
        if (squad_member.sameSpace(at, route[index]) && getDistance(at, route[index]) <= 1.5f)
        {
            sendCommand(self, leader, squad_state.ROLE_LEADER, "depart");
            return;
        }
        int now = getGameTime();
        location last = utils.getLocationScriptVar(self, SCRIPTVAR_DEPART_PROGRESS);
        if (last == null || !squad_member.sameSpace(at, last) || squad_member.groundFormationDistance(at, last) > 0.5f)
        {
            utils.setScriptVar(self, SCRIPTVAR_DEPART_PROGRESS, new location(at));
            utils.setScriptVar(self, SCRIPTVAR_DEPART_PROGRESS_TIME, now);
        }
        if (now >= utils.getIntScriptVar(self, SCRIPTVAR_DEPART_DEADLINE))
        {
            advanceDeparture(self, "deadline");
        }
        else if (now - utils.getIntScriptVar(self, SCRIPTVAR_DEPART_PROGRESS_TIME) >= DEPART_STALL_SECONDS)
        {
            advanceDeparture(self, aiGetMovementState(leader) == MOVEMENT_IDLE ? "noStartOrStopped" : "noProgress");
        }
    }

    public void advanceDeparture(obj_id self, String reason) throws InterruptedException
    {
        location[] route = patrolRoute(self);
        if (getIntObjVar(self, OBJVAR_STATE) != squad_state.DEPARTING || route == null || !allMembersCalm(self)
                || mask(self, OBJVAR_COMBAT_MASK) != 0 || mask(self, OBJVAR_RECOVERY_MASK) != 0
                || getBooleanObjVar(self, OBJVAR_CASUALTY))
        {
            return;
        }
        int attempt = utils.getIntScriptVar(self, SCRIPTVAR_DEPART_ATTEMPT);
        int next = (utils.getIntScriptVar(self, SCRIPTVAR_DEPART_INDEX) + 1) % route.length;
        utils.setScriptVar(self, SCRIPTVAR_DEPART_INDEX, next);
        if (attempt >= MAX_DEPART_ATTEMPTS)
        {
            utils.setScriptVar(self, SCRIPTVAR_PATROL_START, next);
            squad_monitor.event(self, "departFallback", "reason=" + reason + " attempts=" + attempt + " startAuthored=" + (next + 1));
            fail(self, "departureFallback:" + reason);
            setState(self, squad_state.PATROLLING);
            sendPatrolFormation(self, false);
            return;
        }
        utils.setScriptVar(self, SCRIPTVAR_DEPART_ATTEMPT, attempt + 1);
        squad_monitor.event(self, "departRetry", "reason=" + reason + " attempt=" + (attempt + 1));
        sendDepartureAttempt(self, reason);
    }

    public void sendPatrolFormation(obj_id self, boolean resume) throws InterruptedException
    {
        refreshSectionFormation(self);
        sendMovementForRole(self, squad_state.ROLE_LEADER, resume);
        sendEscorts(self, resume);
    }

    public void sendEscorts(obj_id self, boolean resume) throws InterruptedException
    {
        for (int role = 1; role < memberCount(self); role++)
        {
            sendMovementForRole(self, role, resume);
        }
    }

    public void sendMovementForRole(obj_id self, int role, boolean resume) throws InterruptedException
    {
        obj_id[] current = members(self);
        if (!squad_state.validRole(role) || role >= current.length || !memberMatchesRole(self, current[role], role))
        {
            return;
        }
        sendCommand(self, current[role], role, role == squad_state.ROLE_LEADER ? (resume ? "resume" : "patrol") : "follow");
    }

    public void sendAll(obj_id self, String command) throws InterruptedException
    {
        obj_id[] current = members(self);
        for (int role = 0; role < memberCount(self); role++)
        {
            if (memberMatchesRole(self, current[role], role))
            {
                sendCommand(self, current[role], role, command);
            }
        }
    }

    public void sendCommand(obj_id self, obj_id actor, int role, String command) throws InterruptedException
    {
        if (!isIdValid(actor) || !exists(actor))
        {
            return;
        }
        location[] route = patrolRoute(self);
        if (route == null)
        {
            fail(self, "commandRoute");
            return;
        }
        dictionary order = new dictionary();
        order.put("coordinator", self);
        order.put("command", command);
        order.put("epoch", getIntObjVar(self, OBJVAR_EPOCH));
        order.put("generation", getIntObjVar(self, OBJVAR_GENERATION));
        order.put("leader", members(self)[squad_state.ROLE_LEADER]);
        int departIndex = utils.getIntScriptVar(self, SCRIPTVAR_DEPART_INDEX);
        order.put("target", "depart".equals(command) ? route[departIndex] : getLocationObjVar(self, OBJVAR_ASSEMBLY));
        order.put("departAttempt", utils.getIntScriptVar(self, SCRIPTVAR_DEPART_ATTEMPT));
        order.put("patrolStart", utils.getIntScriptVar(self, SCRIPTVAR_PATROL_START));
        order.put("route", route);
        location offset = squad_binding.soloProfile(self) ? new location() : formationOffset(self, role);
        order.put("offsetX", offset.x);
        order.put("offsetZ", offset.z);
        order.put("sectionRevision", utils.getIntScriptVar(self, SCRIPTVAR_SECTION_REVISION));
        order.put("monitorFormation", "follow".equals(command)
                && (getIntObjVar(self, OBJVAR_STATE) == squad_state.PATROLLING
                || usesGuideTrail(self) && getIntObjVar(self, OBJVAR_STATE) == squad_state.DEPARTING) ? 1 : 0);
        order.put("formationHoldToken", formationHoldActive(self) ? utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_TOKEN) : 0);
        messageTo(actor, "squadCommand", order, 0.0f, false);
    }

    public void reconcile(obj_id self) throws InterruptedException
    {
        obj_id[] current = members(self);
        int ready = mask(self, OBJVAR_READY_MASK);
        int combat = mask(self, OBJVAR_COMBAT_MASK);
        int recovery = mask(self, OBJVAR_RECOVERY_MASK);
        boolean missingAfterDeparture = false;
        for (int role = 0; role < memberCount(self); role++)
        {
            if (!roleEnabled(self, role))
            {
                current[role] = obj_id.NULL_ID;
                ready = squad_state.remove(ready, role);
                combat = squad_state.remove(combat, role);
                recovery = squad_state.remove(recovery, role);
                continue;
            }
            if (!memberMatchesRole(self, current[role], role))
            {
                if (departed(self))
                {
                    missingAfterDeparture = true;
                }
                current[role] = obj_id.NULL_ID;
                ready = squad_state.remove(ready, role);
                combat = squad_state.remove(combat, role);
                recovery = squad_state.remove(recovery, role);
                if (role == squad_state.ROLE_LEADER)
                {
                    removeObjVar(self, OBJVAR_ON_FOOT_LEADER);
                }
            }
            else
            {
                if (role != squad_state.ROLE_LEADER || getBooleanObjVar(self, OBJVAR_ON_FOOT_LEADER))
                {
                    ready = squad_state.add(ready, role);
                }
                if (role == squad_state.ROLE_LEADER && validMountedLeader(current[role]))
                {
                    ready = squad_state.add(ready, role);
                }
                sendCommand(self, current[role], role, "bound");
            }
        }
        setObjVar(self, OBJVAR_MEMBERS, current);
        setMask(self, OBJVAR_READY_MASK, ready);
        setMask(self, OBJVAR_COMBAT_MASK, combat);
        setMask(self, OBJVAR_RECOVERY_MASK, recovery);
        if (missingAfterDeparture)
        {
            clearFormationHold(self);
            setObjVar(self, OBJVAR_CASUALTY, 1);
        }
    }

    public void recoverMovement(obj_id self) throws InterruptedException
    {
        int state = getIntObjVar(self, OBJVAR_STATE);
        if (state == squad_state.PATROLLING)
        {
            refreshSectionFormation(self);
            if (formationHoldActive(self))
            {
                sendCommand(self, members(self)[squad_state.ROLE_LEADER], squad_state.ROLE_LEADER, "formationHold");
                sendEscorts(self, true);
            }
            else
            {
                sendPatrolFormation(self, true);
            }
        }
        else if (state == squad_state.DEPARTING)
        {
            sendDepartureAttempt(self, "recovery");
            sendEscorts(self, false);
        }
        else if (state == squad_state.REGROUPING)
        {
            obj_id[] current = members(self);
            for (int role = 0; role < memberCount(self); role++)
            {
                if (memberMatchesRole(self, current[role], role))
                {
                    sendCommand(self, current[role], role, isAssembled(self, current[role]) ? "hold" : "return");
                }
            }
        }
    }

    public boolean validMountedLeader(obj_id leader) throws InterruptedException
    {
        if (!living(leader) || !hasObjVar(leader, mounted_sandtrooper.OBJVAR_SETUP_COMPLETE)
                || hasObjVar(leader, mounted_sandtrooper.OBJVAR_RETIRED))
        {
            return false;
        }
        obj_id mount = getMountId(leader);
        if (!isIdValid(mount) || !exists(mount) || getRiderId(mount) != leader
                || getObjIdObjVar(leader, mounted_sandtrooper.OBJVAR_MOUNT) != mount)
        {
            return false;
        }
        obj_id controlDevice = getObjIdObjVar(leader, mounted_sandtrooper.OBJVAR_CONTROL_DEVICE);
        return mounted_sandtrooper.isPreparedAuxiliaryPair(leader, mount, controlDevice);
    }

    public boolean allMembersCalm(obj_id self) throws InterruptedException
    {
        obj_id[] current = members(self);
        for (int role = 0; role < memberCount(self); role++)
        {
            if (!roleEnabled(self, role))
            {
                continue;
            }
            if (!memberMatchesRole(self, current[role], role) || ai_lib.isInCombat(current[role]) || aiIsTethered(current[role]))
            {
                return false;
            }
        }
        return true;
    }

    public boolean isFormationEvent(String event)
    {
        return "formationSectionCheck".equals(event) || "formationTooFar".equals(event) || "formationRecovered".equals(event)
                || "formationHeld".equals(event) || "formationResumed".equals(event)
                || "formationHoldFailed".equals(event) || "formationResumeDeferred".equals(event);
    }

    public boolean validFormationEnvelope(obj_id self, obj_id actor, int role, String event, dictionary params,
            int epoch, int generation) throws InterruptedException
    {
        if (epoch <= 0 || generation <= 0 || epoch != getIntObjVar(self, OBJVAR_EPOCH)
                || generation != getIntObjVar(self, OBJVAR_GENERATION) || params.getInt("role") != role
                || !memberMatchesRole(self, actor, role))
        {
            return false;
        }
        if ("formationSectionCheck".equals(event) || "formationTooFar".equals(event) || "formationRecovered".equals(event))
        {
            int sequence = params.getInt("sequence");
            int episode = params.getInt("episode");
            return role > 0 && role < memberCount(self)
                    && params.getInt("sectionRevision") == utils.getIntScriptVar(self, SCRIPTVAR_SECTION_REVISION)
                    && sequence > 0
                    && sequence == utils.getIntScriptVar(actor, squad_member.SCRIPTVAR_FORMATION_ACTIVE_SEQUENCE)
                    && episode == utils.getIntScriptVar(actor, squad_member.SCRIPTVAR_FORMATION_EPISODE)
                    && (!"formationTooFar".equals(event) || episode > 0);
        }
        // Leader acknowledgements settle the hold token, not an escort layout
        // sample. A newer section revision must not discard a completed resume.
        return role == squad_state.ROLE_LEADER && formationHoldActive(self)
                && params.getInt("formationHoldToken") == utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_TOKEN)
                && actor == utils.getObjIdScriptVar(self, SCRIPTVAR_FORMATION_HOLD_LEADER);
    }

    public void beginFormationHold(obj_id self, obj_id actor, int role) throws InterruptedException
    {
        if (formationHoldActive(self) || getGameTime() < utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_COOLDOWN))
        {
            return;
        }
        location offset = formationOffset(self, role);
        obj_id leader = members(self)[squad_state.ROLE_LEADER];
        if (getIntObjVar(self, OBJVAR_STATE) != squad_state.PATROLLING || getBooleanObjVar(self, OBJVAR_CASUALTY)
                || occupiedMask(self) != requiredMembers(self) || !allMembersCalm(self)
                || squad_member.formationSeparation(leader, actor, offset.x, offset.z)
                        <= squad_member.formationAlertDistance(self, offset.z))
        {
            return;
        }
        if (!memberMatchesRole(self, leader, squad_state.ROLE_LEADER)
                || usesGuideTrail(self) && !guideTrailReady(self, leader))
        {
            return;
        }
        int token = utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_COUNTER) + 1;
        if (token <= 0)
        {
            token = 1;
        }
        utils.setScriptVar(self, SCRIPTVAR_FORMATION_HOLD_COUNTER, token);
        utils.setScriptVar(self, SCRIPTVAR_FORMATION_HOLD_TOKEN, token);
        utils.setScriptVar(self, SCRIPTVAR_FORMATION_HOLD_EPOCH, getIntObjVar(self, OBJVAR_EPOCH));
        utils.setScriptVar(self, SCRIPTVAR_FORMATION_HOLD_GENERATION, getIntObjVar(self, OBJVAR_GENERATION));
        utils.setScriptVar(self, SCRIPTVAR_FORMATION_HOLD_LEADER, leader);
        utils.setScriptVar(self, SCRIPTVAR_FORMATION_HOLD_SINCE, getGameTime());
        utils.removeScriptVar(self, SCRIPTVAR_FORMATION_HELD);
        utils.removeScriptVar(self, SCRIPTVAR_FORMATION_RESUMING);
        // The first valid escort report owns the single squad-wide callout.
        // Later reports still participate in recovery, but do not repeat speech.
        chat.chat(actor, squad_member.FORMATION_SPEECH);
        squad_monitor.event(self, "formationHold", "role=" + role + " gap=" + squad_monitor.tenth(escortSlotDistance(self, actor, role))
                + " lag=" + squad_monitor.tenth(squad_member.formationSeparation(leader, actor, offset.x, offset.z))
                + " limit=" + squad_member.formationAlertDistance(self, offset.z));
        sendCommand(self, leader, squad_state.ROLE_LEADER, "formationHold");
    }

    public void tryFormationResume(obj_id self) throws InterruptedException
    {
        if (!formationHoldActive(self) || getIntObjVar(self, OBJVAR_STATE) != squad_state.PATROLLING
                || getBooleanObjVar(self, OBJVAR_CASUALTY) || occupiedMask(self) != requiredMembers(self)
                || mask(self, OBJVAR_COMBAT_MASK) != 0 || mask(self, OBJVAR_RECOVERY_MASK) != 0
                || !allMembersCalm(self))
        {
            return;
        }
        if (getGameTime() - utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_SINCE) >= FORMATION_HOLD_SECONDS
                && (!utils.hasScriptVar(self, SCRIPTVAR_FORMATION_HELD)
                    || utils.hasScriptVar(self, SCRIPTVAR_FORMATION_RESUMING) || !allEscortsInFormation(self)))
        {
            // Column precedent: release a blocked formation, then allow 30s of
            // progress before another hold. Never bypass combat/recovery/casualty.
            String detail = "seconds=" + FORMATION_HOLD_SECONDS
                    + " token=" + utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_TOKEN);
            obj_id[] heldMembers = members(self);
            for (int role = 1; role < heldMembers.length; role++)
            {
                if (!roleEnabled(self, role))
                {
                    continue;
                }
                detail += " gap" + role + "=" + squad_monitor.tenth(escortSlotDistance(self, heldMembers[role], role));
                location offset = formationOffset(self, role);
                if (usesGuideTrail(self) && squad_member.formationSeparation(heldMembers[0], heldMembers[role], offset.x, offset.z)
                        > squad_member.formationRecoverDistance(self, offset.z))
                {
                    squad_member.escortRecoveryEvent(heldMembers[role], self, "escortLost", "holdTimeout", "stillSeparated",
                            guideTrailSlot(self, heldMembers[0], -offset.z, offset.x));
                }
            }
            squad_monitor.event(self, "formationHoldTimeout", detail);
            utils.setScriptVar(self, SCRIPTVAR_FORMATION_HOLD_COOLDOWN, getGameTime() + 30);
            clearFormationHold(self);
            restoreAfterFormationHold(self);
            return;
        }
        if (!utils.hasScriptVar(self, SCRIPTVAR_FORMATION_HELD) || utils.hasScriptVar(self, SCRIPTVAR_FORMATION_RESUMING))
        {
            return;
        }
        obj_id leader = utils.getObjIdScriptVar(self, SCRIPTVAR_FORMATION_HOLD_LEADER);
        if (!memberMatchesRole(self, leader, squad_state.ROLE_LEADER))
        {
            clearFormationHold(self);
            return;
        }
        if (!hasSuspendedMovement(leader))
        {
            squad_monitor.event(self, "formationHoldLostPatrol", "actor=" + leader
                    + " token=" + utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_TOKEN));
            clearFormationHold(self);
            restoreAfterFormationHold(self);
            return;
        }
        if (!allEscortsInFormation(self))
        {
            return;
        }
        utils.setScriptVar(self, SCRIPTVAR_FORMATION_RESUMING, 1);
        squad_monitor.event(self, "formationResume", "");
        sendCommand(self, leader, squad_state.ROLE_LEADER, "formationResume");
    }

    public void restoreAfterFormationHold(obj_id self) throws InterruptedException
    {
        if (squad_state.mayRestoreMovement(getIntObjVar(self, OBJVAR_STATE), mask(self, OBJVAR_COMBAT_MASK),
                mask(self, OBJVAR_RECOVERY_MASK), getBooleanObjVar(self, OBJVAR_CASUALTY)) && allMembersCalm(self))
        {
            sendMovementForRole(self, squad_state.ROLE_LEADER, true);
        }
    }

    public boolean allEscortsInFormation(obj_id self) throws InterruptedException
    {
        return squad_member.escortsWithinFormation(self, members(self)[squad_state.ROLE_LEADER]);
    }

    public static boolean currentFormationOrder(obj_id coordinator, obj_id leader, int token, int epoch, int generation) throws InterruptedException
    {
        return isIdValid(coordinator) && exists(coordinator) && !squad_binding.soloProfile(coordinator)
                && token > 0 && epoch > 0 && generation > 0
                && getIntObjVar(coordinator, OBJVAR_STATE) == squad_state.PATROLLING
                && !getBooleanObjVar(coordinator, OBJVAR_CASUALTY)
                && getIntObjVar(coordinator, OBJVAR_EPOCH) == epoch && getIntObjVar(coordinator, OBJVAR_GENERATION) == generation
                && utils.getIntScriptVar(coordinator, SCRIPTVAR_FORMATION_HOLD_EPOCH) == epoch
                && utils.getIntScriptVar(coordinator, SCRIPTVAR_FORMATION_HOLD_GENERATION) == generation
                && utils.getIntScriptVar(coordinator, SCRIPTVAR_FORMATION_HOLD_TOKEN) == token
                && utils.getObjIdScriptVar(coordinator, SCRIPTVAR_FORMATION_HOLD_LEADER) == leader;
    }

    public float escortSlotDistance(obj_id self, obj_id escort, int role) throws InterruptedException
    {
        obj_id leader = members(self)[squad_state.ROLE_LEADER];
        if (!memberMatchesRole(self, leader, squad_state.ROLE_LEADER) || !memberMatchesRole(self, escort, role))
        {
            return Float.MAX_VALUE;
        }
        location offset = formationOffset(self, role);
        return squad_member.formationGap(leader, escort, offset.x, offset.z);
    }

    public boolean formationHoldActive(obj_id self) throws InterruptedException
    {
        return !squad_binding.soloProfile(self) && utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_TOKEN) > 0
                && utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_EPOCH) == getIntObjVar(self, OBJVAR_EPOCH)
                && utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_GENERATION) == getIntObjVar(self, OBJVAR_GENERATION)
                && isIdValid(utils.getObjIdScriptVar(self, SCRIPTVAR_FORMATION_HOLD_LEADER));
    }

    public void clearFormationHold(obj_id self) throws InterruptedException
    {
        utils.removeScriptVar(self, SCRIPTVAR_FORMATION_HOLD_TOKEN);
        utils.removeScriptVar(self, SCRIPTVAR_FORMATION_HOLD_EPOCH);
        utils.removeScriptVar(self, SCRIPTVAR_FORMATION_HOLD_GENERATION);
        utils.removeScriptVar(self, SCRIPTVAR_FORMATION_HOLD_LEADER);
        utils.removeScriptVar(self, SCRIPTVAR_FORMATION_HELD);
        utils.removeScriptVar(self, SCRIPTVAR_FORMATION_RESUMING);
        utils.removeScriptVar(self, SCRIPTVAR_FORMATION_HOLD_SINCE);
    }

    public boolean living(obj_id actor) throws InterruptedException
    {
        return isIdValid(actor) && exists(actor) && !isPlayer(actor) && !isDead(actor) && !ai_lib.isIncapacitated(actor);
    }

    public float[] loadSections(String routeName) throws InterruptedException
    {
        if (!dataTableOpen(SECTION_TABLE))
        {
            return null;
        }
        int count = 0;
        int rows = dataTableGetNumRows(SECTION_TABLE);
        for (int row = 0; row < rows; row++)
        {
            if (routeName.equals(dataTableGetString(SECTION_TABLE, row, "route")))
            {
                count++;
            }
        }
        if (count == 0)
        {
            return new float[0]; // no single-file sections: always the triangle (user, 2026-12-01)
        }
        if (count > 64)
        {
            return null;
        }
        float[] sections = new float[count * 6];
        String[] columns = {"x1", "z1", "x2", "z2", "enterRadius", "exitRadius"};
        int index = 0;
        for (int row = 0; row < rows; row++)
        {
            if (!routeName.equals(dataTableGetString(SECTION_TABLE, row, "route")))
            {
                continue;
            }
            for (int column = 0; column < columns.length; column++)
            {
                float value = dataTableGetFloat(SECTION_TABLE, row, columns[column]);
                if (value != value || value < -8192.0f || value > 8192.0f)
                {
                    return null;
                }
                sections[index + column] = value;
            }
            if (sections[index + 4] <= 0.0f || sections[index + 5] <= sections[index + 4]
                    || sections[index + 5] > 64.0f)
            {
                return null;
            }
            index += 6;
        }
        return sections;
    }

    // Authored spatial capsules select formation, NOT the route or native cursor.
    // Exit uses a larger radius and all three actors so the tail cannot spread early.
    public boolean insideFormationSection(obj_id self, obj_id actor, boolean exiting) throws InterruptedException
    {
        location origin = getLocationObjVar(self, OBJVAR_ASSEMBLY);
        location position = living(actor) ? getLocation(actor) : null;
        if (!squad_member.sameSpace(origin, position))
        {
            return true; // Unknown/foreign-cell tail is not evidence it is clear.
        }
        if (utils.getIntScriptVar(self, SCRIPTVAR_SECTIONS_NONE) != 0)
        {
            return false;
        }
        float[] sections = utils.getFloatArrayScriptVar(self, SCRIPTVAR_SECTIONS);
        if (sections == null || sections.length == 0 || sections.length % 6 != 0)
        {
            return true;
        }
        float x = position.x - origin.x;
        float z = position.z - origin.z;
        for (int index = 0; index < sections.length; index += 6)
        {
            float dx = sections[index + 2] - sections[index];
            float dz = sections[index + 3] - sections[index + 1];
            float lengthSquared = dx * dx + dz * dz;
            float fraction = lengthSquared > 0.0f
                    ? ((x - sections[index]) * dx + (z - sections[index + 1]) * dz) / lengthSquared : 0.0f;
            fraction = Math.max(0.0f, Math.min(1.0f, fraction));
            float errorX = x - sections[index] - fraction * dx;
            float errorZ = z - sections[index + 1] - fraction * dz;
            float radius = sections[index + (exiting ? 5 : 4)];
            if (errorX * errorX + errorZ * errorZ <= radius * radius)
            {
                return true;
            }
        }
        return false;
    }

    public void advanceSectionRevision(obj_id self) throws InterruptedException
    {
        int revision = utils.getIntScriptVar(self, SCRIPTVAR_SECTION_REVISION) + 1;
        utils.setScriptVar(self, SCRIPTVAR_SECTION_REVISION, revision > 0 ? revision : 1);
    }

    public void refreshSectionFormation(obj_id self) throws InterruptedException
    {
        if (squad_binding.soloProfile(self) || getIntObjVar(self, OBJVAR_STATE) != squad_state.PATROLLING
                || getBooleanObjVar(self, OBJVAR_CASUALTY) || occupiedMask(self) != requiredMembers(self)
                || !allMembersCalm(self) || utils.hasScriptVar(self, SCRIPTVAR_FORMATION_RESUMING))
        {
            return;
        }
        obj_id[] current = members(self);
        boolean wasFile = utils.getIntScriptVar(self, SCRIPTVAR_SECTION_FILE) != 0;
        boolean file = insideFormationSection(self, current[squad_state.ROLE_LEADER], wasFile);
        if (wasFile)
        {
            for (int role = 1; role < current.length; role++)
            {
                if (roleEnabled(self, role))
                {
                    file = file || insideFormationSection(self, current[role], true);
                }
            }
        }
        if (file == wasFile)
        {
            return;
        }
        utils.setScriptVar(self, SCRIPTVAR_SECTION_FILE, file ? 1 : 0);
        squad_monitor.event(self, "formationMode", "mode=" + (file ? "file" : "open"));
        advanceSectionRevision(self);
        sendEscorts(self, false);
        if (formationHoldActive(self) && !utils.hasScriptVar(self, SCRIPTVAR_FORMATION_HELD))
        {
            // Refresh an in-flight hold acknowledgement after the mode revision.
            sendCommand(self, current[squad_state.ROLE_LEADER], squad_state.ROLE_LEADER, "formationHold");
        }
    }

    public static location formationOffset(obj_id coordinator, int role) throws InterruptedException
    {
        // Compact physical slots, never actor roles/identity or ownership.
        if (role > 0 && hasObjVar(coordinator, "npcMountPatrol.site"))
        {
            int slot = 1;
            for (int previous = 1; previous < role; previous++)
            {
                if (squad_binding.siteRolePresent(coordinator, previous))
                {
                    slot++;
                }
            }
            role = slot;
        }
        location offset = new location();
        float rear = getFloatObjVar(coordinator, OBJVAR_REAR_DISTANCE);
        float lateral = getFloatObjVar(coordinator, OBJVAR_LATERAL_DISTANCE);
        if (utils.getIntScriptVar(coordinator, SCRIPTVAR_SECTION_FILE) != 0)
        {
            offset.x = 0.0f;
            offset.z = -rear - (role - 1) * 2.0f * lateral;
        }
        else
        {
            int pair = (role + 1) / 2;
            offset.x = (role % 2 == 1 ? -lateral : lateral) * (usesGuideTrail(coordinator) ? 1 : pair);
            float rowSpacing = hasObjVar(coordinator, PREFIX + "rowSpacing")
                    ? getFloatObjVar(coordinator, PREFIX + "rowSpacing") : rear;
            offset.z = -rear - (pair - 1) * rowSpacing;
        }
        return offset;
    }

    // Column guide-trail precedent: one oldest-first history, cumulative X/Z
    // arclength and bounded constant look-ahead. This owner uses its existing
    // versioned one-second formation checks, not a new heartbeat or native follow.
    public static location[] recordFormationTrail(obj_id coordinator, obj_id leader) throws InterruptedException
    {
        location here = getLocation(leader);
        if (!usesGuideTrail(coordinator) || here == null || isIdValid(here.cell))
        {
            return null;
        }
        String stamp = leader + ":" + getIntObjVar(coordinator, OBJVAR_EPOCH)
                + ":" + getIntObjVar(coordinator, OBJVAR_GENERATION);
        location[] trail = utils.getLocationArrayScriptVar(coordinator, SHARED_TRAIL);
        location last = trail != null && trail.length > 0 ? trail[trail.length - 1] : null;
        if (!stamp.equals(utils.getStringScriptVar(coordinator, TRAIL_STAMP)) || last == null
                || !squad_member.sameSpace(last, here) || squad_member.groundFormationDistance(last, here) > 15.0f)
        {
            trail = new location[]{new location(here)};
            utils.setScriptVar(coordinator, TRAIL_STAMP, stamp);
        }
        else if (squad_member.groundFormationDistance(last, here) >= 1.0f)
        {
            float distance = squad_member.groundFormationDistance(last, here);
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
        utils.setScriptVar(coordinator, SHARED_TRAIL, trail);
        // Keep the stored one-metre history, but include the actual live head
        // in this sample. Otherwise sub-metre movement leaves every slot frozen
        // until the next history point, then jumps it by a full metre.
        location head = trail[trail.length - 1];
        if (squad_member.groundFormationDistance(head, here) > 0.001f)
        {
            location[] live = new location[trail.length + 1];
            System.arraycopy(trail, 0, live, 0, trail.length);
            live[trail.length] = new location(here);
            return live;
        }
        return trail;
    }

    public static location trailSlot(location[] trail, float back, float side) throws InterruptedException
    {
        if (trail == null || trail.length < 2 || back < 0.0f)
        {
            return null;
        }
        location previous = trail[trail.length - 1];
        for (int i = trail.length - 2; i >= 0; i--)
        {
            location older = trail[i];
            float step = squad_member.groundFormationDistance(previous, older);
            if (step > 0.0001f && step >= back)
            {
                location result = new location(previous);
                result.x += (older.x - previous.x) * back / step + (previous.z - older.z) * side / step;
                result.z += (older.z - previous.z) * back / step - (previous.x - older.x) * side / step;
                result.y = getHeightAtLocation(result.x, result.z);
                return result;
            }
            back -= step;
            previous = older;
        }
        return null;
    }

    public static float trailProjection(location[] trail, location at, float back, float side)
    {
        float best = Float.MAX_VALUE, bestPhase = Float.MAX_VALUE, result = back;
        // First find the closest OFFSET rail, then choose the phase nearest this
        // role's slot among near-equal candidates. A centreline crossing is not
        // evidence that an escort standing on its own slot is a lap behind.
        for (int pass = 0; pass < 2; pass++)
        {
            float along = 0;
            for (int i = trail.length - 1; i > 0; i--)
            {
                location a = trail[i], b = trail[i - 1];
                float dx = b.x - a.x, dz = b.z - a.z, squared = dx * dx + dz * dz;
                float step = (float)Math.sqrt(squared);
                float ax = a.x - (step > 0 ? dz * side / step : 0);
                float az = a.z + (step > 0 ? dx * side / step : 0);
                float fraction = squared > 0 ? Math.max(0, Math.min(1,
                        ((at.x - ax) * dx + (at.z - az) * dz) / squared)) : 0;
                float x = at.x - ax - fraction * dx, z = at.z - az - fraction * dz;
                float error = (float)Math.sqrt(x * x + z * z);
                float projected = along + step * fraction;
                if (pass == 0)
                {
                    best = Math.min(best, error);
                }
                else if (error <= best + 0.25f && Math.abs(projected - back) < bestPhase)
                {
                    bestPhase = Math.abs(projected - back);
                    result = projected;
                }
                along += step;
            }
        }
        return result;
    }

    public static location guideTrailSlot(obj_id coordinator, obj_id leader, float back, float side) throws InterruptedException
    {
        return trailSlot(recordFormationTrail(coordinator, leader), back, side);
    }

    public static boolean guideTrailReady(obj_id coordinator, obj_id leader) throws InterruptedException
    {
        location[] trail = recordFormationTrail(coordinator, leader);
        for (int role = 1; role < memberCount(coordinator); role++)
        {
            if (hasObjVar(coordinator, "npcMountPatrol.site") && !squad_binding.siteRolePresent(coordinator, role))
            {
                continue;
            }
            location offset = formationOffset(coordinator, role);
            if (trailSlot(trail, -offset.z, offset.x) == null)
            {
                return false;
            }
        }
        return true;
    }

    public static final class GuideTrailGoal
    {
        public final location target;
        public final float refreshDistance;

        public GuideTrailGoal(location target, float refreshDistance)
        {
            this.target = target;
            this.refreshDistance = refreshDistance;
        }
    }

    public static boolean guideChordFits(location[] trail, float start, float end, float side,
            float maxDeviation, boolean inwardOnly) throws InterruptedException
    {
        location first = trailSlot(trail, start, side);
        location last = trailSlot(trail, end, side);
        if (first == null || last == null)
        {
            return false;
        }
        float dx = last.x - first.x, dz = last.z - first.z;
        float length = squad_member.groundFormationDistance(first, last);
        if (length <= 0.001f)
        {
            return false;
        }
        for (float phase = end + 0.5f; phase < start; phase += 0.5f)
        {
            location point = trailSlot(trail, phase, side);
            if (point == null || Math.abs((point.x - first.x) * dz
                    - (point.z - first.z) * dx) > maxDeviation * length)
            {
                return false;
            }
            if (inwardOnly)
            {
                location center = trailSlot(trail, phase, 0.0f);
                float along = ((point.x - first.x) * dx + (point.z - first.z) * dz) / (length * length);
                if (center == null || along < 0.0f || along > 1.0f
                        || (first.x + along * dx - point.x) * (point.x - center.x)
                        + (first.z + along * dz - point.z) * (point.z - center.z) > 0.01f)
                {
                    return false;
                }
            }
        }
        return true;
    }

    public static GuideTrailGoal guideTrailGoal(obj_id coordinator, obj_id leader, obj_id escort, float back, float side) throws InterruptedException
    {
        location[] trail = recordFormationTrail(coordinator, leader);
        location at = getLocation(escort);
        location ideal = trailSlot(trail, back, side);
        if (ideal == null || !squad_member.sameSpace(at, getLocation(leader)))
        {
            return null; // Warm-up after departure/reload/jump: let real history open.
        }
        int token = utils.getIntScriptVar(coordinator, SCRIPTVAR_FORMATION_HOLD_TOKEN);
        boolean held = token > 0;
        if (held && squad_member.groundFormationDistance(at, ideal) <= squad_member.formationRecoverDistance(coordinator, -back))
        {
            return new GuideTrailGoal(ideal, GUIDE_LOOK_AHEAD); // Never steer a recovered escort around old history.
        }
        float projected = trailProjection(trail, at, back, side);
        float lookAhead = held ? GUIDE_LOOK_AHEAD : GUIDE_CRUISE_LOOK_AHEAD;
        if (!held && projected < back - GUIDE_LOOK_AHEAD)
        {
            return null; // Ahead: let the leader open the gap, do not turn around.
        }
        // Cruise goals leave room to retain a native path across checks, rather
        // than replacing its async path search every second. Held/recovery
        // cursors retain the short steps and exact slot below.
        // The old three-metre cruise lead deliberately walked past the actual
        // two-pair slots. Keep long native paths for catch-up, but cap their
        // endpoint only half a metre ahead of the continuously moving slot.
        float cruiseLead = held ? GUIDE_LOOK_AHEAD : 0.5f;
        float refreshDistance = GUIDE_LOOK_AHEAD;
        float targetBack = Math.max(back - cruiseLead, projected - lookAhead);
        if (!held)
        {
            if (!guideChordFits(trail, projected, targetBack, side, 0.05f, false))
            {
                // Give the outside walker time to catch up on a gentle bend
                // without cutting across the inside of a sharp corner.
                float bendTarget = Math.max(back - 1.5f, projected - 3.5f);
                targetBack = guideChordFits(trail, projected, bendTarget, side, 0.25f, true)
                        ? bendTarget : Math.max(back - cruiseLead, projected - GUIDE_LOOK_AHEAD);
                // A short chord on a bend can still have useful walking left.
                // Don't replace it at every check and repeatedly pay for a path search.
                refreshDistance = 1.25f;
            }
        }
        if (held)
        {
            // A frozen leader trail cannot advance a nearest-point projection
            // out of a bend's local minimum. Keep this escort's goal cursor and
            // advance it toward its slot once within the SAME recovery tolerance.
            // The token/stamp/head invalidate old holds, reloads and jumps.
            String stamp = utils.getStringScriptVar(coordinator, TRAIL_STAMP) + ":" + token;
            location head = trail[trail.length - 1];
            location previousHead = utils.getLocationScriptVar(escort, GUIDE_HOLD_HEAD);
            if (stamp.equals(utils.getStringScriptVar(escort, GUIDE_HOLD_STAMP))
                    && squad_member.sameSpace(head, previousHead)
                    && squad_member.groundFormationDistance(head, previousHead) <= 15.0f)
            {
                targetBack = utils.getFloatScriptVar(escort, GUIDE_HOLD_BACK)
                        + squad_member.groundFormationDistance(head, previousHead);
            }
            else
            {
                targetBack = projected;
            }
            location goal = trailSlot(trail, targetBack, side);
            for (int i = 0; i < GUIDE_TRAIL_POINTS && goal != null && Math.abs(targetBack - back) > 0.001f
                    && squad_member.groundFormationDistance(at, goal) <= squad_member.FORMATION_RECOVER_DISTANCE; i++)
            {
                targetBack = targetBack > back ? Math.max(back, targetBack - GUIDE_HOLD_STEP)
                        : Math.min(back, targetBack + GUIDE_HOLD_STEP);
                goal = trailSlot(trail, targetBack, side);
            }
            utils.setScriptVar(escort, GUIDE_HOLD_STAMP, stamp);
            utils.setScriptVar(escort, GUIDE_HOLD_HEAD, new location(head));
            utils.setScriptVar(escort, GUIDE_HOLD_BACK, targetBack);
            return new GuideTrailGoal(goal, refreshDistance);
        }
        return new GuideTrailGoal(trailSlot(trail, targetBack, side), refreshDistance);
    }

    public int roleForActor(obj_id self, obj_id actor) throws InterruptedException
    {
        if (hasObjVar(actor, squad_binding.SITE_OWNER))
        {
            return squad_binding.siteMember(actor) && getObjIdObjVar(actor, squad_binding.SITE_OWNER) == self
                    ? getIntObjVar(actor, squad_member.OBJVAR_ROLE) : squad_state.ROLE_INVALID;
        }
        int found = squad_state.ROLE_INVALID;
        for (int role = 0; role < memberCount(self); role++)
        {
            if (mounted_sandtrooper.isFromSpawner(actor, spawnerForRole(self, role)))
            {
                if (squad_state.validRole(found))
                {
                    return squad_state.ROLE_INVALID;
                }
                found = role;
            }
        }
        return found;
    }

    public int roleOfMember(obj_id self, obj_id actor) throws InterruptedException
    {
        obj_id[] current = members(self);
        for (int role = 0; role < memberCount(self); role++)
        {
            if (current[role] == actor)
            {
                return role;
            }
        }
        return squad_state.ROLE_INVALID;
    }

    public boolean memberMatchesRole(obj_id self, obj_id actor, int role) throws InterruptedException
    {
        return roleEnabled(self, role) && living(actor)
                && (!hasObjVar(self, "npcMountPatrol.site") || (squad_binding.siteMember(actor)
                    && getObjIdObjVar(actor, squad_binding.SITE_OWNER) == self
                    && getIntObjVar(actor, squad_member.OBJVAR_ROLE) == role))
                && mounted_sandtrooper.isFromSpawner(actor, spawnerForRole(self, role));
    }

    public boolean roleEnabled(obj_id self, int role) throws InterruptedException
    {
        return squad_state.validRole(role) && role < memberCount(self)
                && (role == squad_state.ROLE_LEADER || !squad_binding.soloProfile(self));
    }

    public int requiredMembers(obj_id self) throws InterruptedException
    {
        return squad_binding.soloProfile(self) ? squad_state.bit(squad_state.ROLE_LEADER) : (1 << memberCount(self)) - 1;
    }

    public String spawnerForRole(obj_id self, int role) throws InterruptedException
    {
        if (role == squad_state.ROLE_LEADER)
        {
            return getStringObjVar(self, OBJVAR_LEADER_SPAWNER);
        }
        if (role > 0 && role < memberCount(self))
        {
            return getStringObjVar(self, PREFIX + "escort" + role + "Spawner");
        }
        return "";
    }

    public obj_id[] members(obj_id self) throws InterruptedException
    {
        obj_id[] current = hasObjVar(self, OBJVAR_MEMBERS) ? getObjIdArrayObjVar(self, OBJVAR_MEMBERS) : null;
        if (current == null || current.length != memberCount(self))
        {
            current = new obj_id[memberCount(self)];
            for (int role = 0; role < memberCount(self); role++)
            {
                current[role] = obj_id.NULL_ID;
            }
        }
        else
        {
            for (int role = 0; role < memberCount(self); role++)
            {
                if (current[role] == null)
                {
                    current[role] = obj_id.NULL_ID;
                }
            }
        }
        return current;
    }

    public int occupiedMask(obj_id self) throws InterruptedException
    {
        int occupied = 0;
        obj_id[] current = members(self);
        for (int role = 0; role < memberCount(self); role++)
        {
            if (memberMatchesRole(self, current[role], role))
            {
                occupied = squad_state.add(occupied, role);
            }
        }
        return occupied;
    }

    public int currentAssembledMask(obj_id self) throws InterruptedException
    {
        int assembled = 0;
        obj_id[] current = members(self);
        for (int role = 0; role < memberCount(self); role++)
        {
            if (memberMatchesRole(self, current[role], role) && isAssembled(self, current[role]))
            {
                assembled = squad_state.add(assembled, role);
            }
        }
        return assembled;
    }

    public boolean isAssembled(obj_id self, obj_id actor) throws InterruptedException
    {
        location assembly = getLocationObjVar(self, OBJVAR_ASSEMBLY);
        location current = living(actor) ? getLocation(actor) : null;
        return assembly != null && current != null && assembly.area.equals(current.area)
                && assembly.cell == current.cell && getDistance(current, assembly) <= getFloatObjVar(self, OBJVAR_ASSEMBLY_RADIUS);
    }

    public int mask(obj_id self, String key) throws InterruptedException
    {
        return hasObjVar(self, key) ? getIntObjVar(self, key) : 0;
    }

    public void setMask(obj_id self, String key, int value) throws InterruptedException
    {
        setObjVar(self, key, value & requiredMembers(self));
    }

    public boolean departed(obj_id self) throws InterruptedException
    {
        int state = getIntObjVar(self, OBJVAR_STATE);
        if (state == squad_state.COMBAT && hasObjVar(self, OBJVAR_INTERRUPTED_STATE))
        {
            state = getIntObjVar(self, OBJVAR_INTERRUPTED_STATE);
        }
        return state == squad_state.DEPARTING || state == squad_state.PATROLLING
                || state == squad_state.COMBAT || state == squad_state.REGROUPING;
    }

    public void fail(obj_id self, String stage) throws InterruptedException
    {
        setObjVar(self, OBJVAR_FAILURE, stage);
    }

    public int OnUnloadedFromMemory(obj_id self) throws InterruptedException
    {
        clearFormationHold(self);
        utils.removeScriptVar(self, SCRIPTVAR_ROUTE);
        utils.removeScriptVar(self, SCRIPTVAR_SECTIONS);
        utils.removeScriptVar(self, SCRIPTVAR_SECTIONS_NONE);
        utils.removeScriptVar(self, SCRIPTVAR_SECTION_FILE);
        utils.removeScriptVar(self, SCRIPTVAR_SECTION_REVISION);
        utils.removeScriptVar(self, SCRIPTVAR_ACTIVE);
        return SCRIPT_CONTINUE;
    }
}
