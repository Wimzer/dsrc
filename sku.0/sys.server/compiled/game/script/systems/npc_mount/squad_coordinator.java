package script.systems.npc_mount;

import script.*;
import script.library.ai_lib;
import script.library.chat;
import script.library.utils;

// Membership/state owner inherited by the city patrol site's spawn controller.
public class squad_coordinator extends script.base_script
{
    public static final String ROUTE_TABLE = "datatables/npc_mount/patrol_routes.iff";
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
    public static final String SCRIPTVAR_SECTION_REVISION = PREFIX + "sectionRevision";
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
        return false; // Only patrol_site supplies a spawn-owned city profile.
    }

    public location[] patrolRoute(obj_id self) throws InterruptedException
    {
        location[] route = utils.getLocationArrayScriptVar(self, SCRIPTVAR_ROUTE);
        return route != null && route.length >= 3 && route.length <= 128 ? route : null;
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

    public int squadMonitorHeartbeat(obj_id self, dictionary params) throws InterruptedException
    {
        if (!squad_monitor.current(self, params))
        {
            return SCRIPT_CONTINUE;
        }
        checkDeparture(self);
        tryFormationResume(self); // Bound holds even if no escort sends a recovered notice.
        squad_member.checkPatrolRecovery(self); // Retain failed/idle patrol work across temporary guards.
        checkCalmLeaderProgress(self);
        int state = getIntObjVar(self, OBJVAR_STATE);
        if (squad_monitor.heartbeatState(state))
        {
            obj_id[] current = members(self);
            String detail = "state=" + squad_monitor.stateName(state)
                    + " mode=open"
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
                if (living(current[role]))
                {
                    detail += " gap" + role + "=" + squad_monitor.tenth(escortSlotDistance(self, current[role], role));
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

        if (!formationEvent)
        {
            squad_monitor.event(self, "member", "role=" + role + " actor=" + actor + " what=" + event);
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
        location offset = formationOffset(self, role);
        order.put("offsetX", offset.x);
        order.put("offsetZ", offset.z);
        order.put("sectionRevision", utils.getIntScriptVar(self, SCRIPTVAR_SECTION_REVISION));
        order.put("monitorFormation", "follow".equals(command)
                && getIntObjVar(self, OBJVAR_STATE) == squad_state.PATROLLING ? 1 : 0);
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
        return "formationTooFar".equals(event) || "formationRecovered".equals(event)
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
        if ("formationTooFar".equals(event) || "formationRecovered".equals(event))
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
        if (!memberMatchesRole(self, leader, squad_state.ROLE_LEADER))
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
        return isIdValid(coordinator) && exists(coordinator)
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
        return utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_HOLD_TOKEN) > 0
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

    public void advanceSectionRevision(obj_id self) throws InterruptedException
    {
        int revision = utils.getIntScriptVar(self, SCRIPTVAR_SECTION_REVISION) + 1;
        utils.setScriptVar(self, SCRIPTVAR_SECTION_REVISION, revision > 0 ? revision : 1);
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
        int pair = (role + 1) / 2;
        offset.x = role % 2 == 1 ? -lateral : lateral;
        float rowSpacing = getFloatObjVar(coordinator, PREFIX + "rowSpacing");
        offset.z = -rear - (pair - 1) * rowSpacing;
        return offset;
    }

    public int roleForActor(obj_id self, obj_id actor) throws InterruptedException
    {
        return squad_binding.siteMember(actor) && getObjIdObjVar(actor, squad_binding.SITE_OWNER) == self
                ? getIntObjVar(actor, squad_member.OBJVAR_ROLE) : squad_state.ROLE_INVALID;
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
                && squad_binding.siteMember(actor)
                    && getObjIdObjVar(actor, squad_binding.SITE_OWNER) == self
                    && getIntObjVar(actor, squad_member.OBJVAR_ROLE) == role
                && mounted_sandtrooper.isFromSpawner(actor, spawnerForRole(self, role));
    }

    public boolean roleEnabled(obj_id self, int role) throws InterruptedException
    {
        return squad_state.validRole(role) && role < memberCount(self);
    }

    public int requiredMembers(obj_id self) throws InterruptedException
    {
        return (1 << memberCount(self)) - 1;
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
        utils.removeScriptVar(self, SCRIPTVAR_SECTION_REVISION);
        utils.removeScriptVar(self, SCRIPTVAR_ACTIVE);
        return SCRIPT_CONTINUE;
    }
}
