package script.systems.npc_mount;

import script.*;
import script.library.ai_lib;
import script.library.utils;

// Actor-local adapter only.  It validates real spawn provenance, registers with
// the egg-hosted coordinator, and is the squad's sole patrol/follow/path command
// recipient.  It does not replace ai.creature_combat or own actor spawning.
public class squad_member extends script.base_script
{
    public static final String TABLE = "datatables/npc_mount/squads.iff";

    public static final String PREFIX = "npcMountSquad.";
    public static final String OBJVAR_PROFILE = PREFIX + "profile";
    public static final String OBJVAR_COORDINATOR = PREFIX + "coordinator";
    public static final String OBJVAR_SPAWNER = PREFIX + "spawner";
    public static final String OBJVAR_ROLE = PREFIX + "role";
    public static final String OBJVAR_EPOCH = PREFIX + "epoch";
    public static final String OBJVAR_GENERATION = PREFIX + "generation";
    public static final String OBJVAR_PERMISSION = PREFIX + "patrolPermission";
    public static final String OBJVAR_MOUNT_READY = PREFIX + "mountedReady";
    public static final String OBJVAR_PATROL_EPOCH = PREFIX + "patrolEpoch";
    public static final String OBJVAR_PATROL_GENERATION = PREFIX + "patrolGeneration";
    public static final String OBJVAR_FOLLOW_TARGET = PREFIX + "followTarget";
    public static final String OBJVAR_FOLLOW_X = PREFIX + "followX";
    public static final String OBJVAR_FOLLOW_Z = PREFIX + "followZ";
    public static final String OBJVAR_FAILURE = PREFIX + "memberFailure";
    public static final String OBJVAR_DISPLAY_NAME = PREFIX + "displayName";

    public static final String SCRIPTVAR_HANDSHAKE = PREFIX + "handshake";
    public static final String SCRIPTVAR_ATTEMPTS = PREFIX + "handshakeAttempts";
    public static final String SCRIPTVAR_ACK = PREFIX + "handshakeAck";
    public static final String SCRIPTVAR_MOVE_KIND = PREFIX + "moveKind";
    public static final String SCRIPTVAR_MOVE_EPOCH = PREFIX + "moveEpoch";
    public static final String SCRIPTVAR_MOVE_GENERATION = PREFIX + "moveGeneration";
    public static final String SCRIPTVAR_MOVE_TARGET = PREFIX + "moveTarget";
    public static final String SCRIPTVAR_DEPART_ATTEMPT = PREFIX + "departAttempt";
    public static final String SCRIPTVAR_PATROL_RETRY_PENDING = PREFIX + "patrolRetryPending";
    public static final String SCRIPTVAR_PATROL_RETRY_COUNT = PREFIX + "patrolRetryCount";
    public static final String SCRIPTVAR_PATROL_RETRY_INDEX = PREFIX + "patrolRetryIndex";
    public static final String SCRIPTVAR_PATROL_RETRY_ORIGIN = PREFIX + "patrolRetryOrigin";
    public static final String SCRIPTVAR_PATROL_RETRY_EXHAUSTED = PREFIX + "patrolRetryExhausted";
    public static final int MAX_PATROL_RETRIES = 3;
    public static final int PATROL_RETRY_COOLDOWN = 30;
    public static final String SCRIPTVAR_SOLO_SAMPLE = PREFIX + "soloPatrolSample";
    public static final String SCRIPTVAR_SOLO_DIRECTION = PREFIX + "soloPatrolDirection";
    public static final String SCRIPTVAR_SOLO_INDEX = PREFIX + "soloPatrolIndex";
    public static final String SCRIPTVAR_FORMATION_SEQUENCE = PREFIX + "formationSequence";
    public static final String SCRIPTVAR_FORMATION_ACTIVE_SEQUENCE = PREFIX + "formationActiveSequence";
    public static final String SCRIPTVAR_FORMATION_EPOCH = PREFIX + "formationEpoch";
    public static final String SCRIPTVAR_FORMATION_GENERATION = PREFIX + "formationGeneration";
    public static final String SCRIPTVAR_FORMATION_LEADER = PREFIX + "formationLeader";
    public static final String SCRIPTVAR_FORMATION_FAR_SINCE = PREFIX + "formationFarSince";
    public static final String SCRIPTVAR_FORMATION_ALERTED = PREFIX + "formationAlerted";
    public static final String SCRIPTVAR_FORMATION_IN_SLOT = PREFIX + "formationInSlot";
    public static final String SCRIPTVAR_FORMATION_EPISODE = PREFIX + "formationEpisode";
    public static final String SCRIPTVAR_FORMATION_HOLD_EPOCH = PREFIX + "formationHoldEpoch";
    public static final String SCRIPTVAR_FORMATION_HOLD_GENERATION = PREFIX + "formationHoldGeneration";
    public static final String SCRIPTVAR_FORMATION_HOLD_TOKEN = PREFIX + "formationHoldToken";
    public static final String SCRIPTVAR_FORMATION_LAST_HOLD_TOKEN = PREFIX + "formationLastHoldToken";
    public static final String SCRIPTVAR_SECTION_REVISION = PREFIX + "sectionRevision";

    public static final int MAX_HANDSHAKE_ATTEMPTS = 8;
    public static final float HANDSHAKE_DELAY = 1.0f;
    public static final float FORMATION_CHECK_DELAY = 1.0f;
    public static final float FORMATION_ALERT_DISTANCE = 3.0f;
    // Single file walks the leader's actual trail (user, 2026-11-16) instead of a slot fixed
    // to the leader's current heading, which swings through walls on every turn.
    public static final String SCRIPTVAR_TRAIL = PREFIX + "trail";
    public static final String SCRIPTVAR_TRAIL_OFFSET = PREFIX + "trailOffset";
    public static final String SCRIPTVAR_GUIDE_GOAL = PREFIX + "guideGoal";
    public static final String ESCORT_RECOVERY = PREFIX + "escortRecovery";
    public static final String ESCORT_PATH_FAILED = PREFIX + "escortPathFailed";
    public static final int ESCORT_TRAIL_SECONDS = 10;
    public static final int ESCORT_RECOVERY_SECONDS = 40;
    public static final int TRAIL_POINTS = 48;
    public static final float TRAIL_SPACING = 1.0f;
    public static final float TRAIL_RESET_JUMP = 15.0f;
    public static final float TRAIL_RESTEER = 0.75f;
    // Escorts break into a run to regain their slot behind a full-walk leader,
    // then walk again once close. The gap between the two avoids toggling.
    public static final String SCRIPTVAR_CATCHUP_RUN = PREFIX + "catchupRun";
    public static final float CATCHUP_RUN_DISTANCE = 2.0f;
    public static final float CATCHUP_WALK_DISTANCE = 1.25f;
    public static final float FORMATION_RECOVER_DISTANCE = 1.5f;
    public static final int FORMATION_ALERT_SECONDS = 2;
    public static final String FORMATION_SPEECH = "Out of formation, regroup";

    public squad_member()
    {
    }

    public int OnAttach(obj_id self) throws InterruptedException
    {
        configureAndRegister(self);
        return SCRIPT_CONTINUE;
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        configureAndRegister(self);
        return SCRIPT_CONTINUE;
    }

    public static boolean managed(obj_id actor) throws InterruptedException
    {
        if (!isIdValid(actor) || !exists(actor) || isPlayer(actor)
                || !hasObjVar(actor, OBJVAR_PROFILE) || !hasObjVar(actor, OBJVAR_COORDINATOR)
                || !hasObjVar(actor, OBJVAR_SPAWNER) || !hasObjVar(actor, OBJVAR_ROLE))
        {
            return false;
        }
        int role = getIntObjVar(actor, OBJVAR_ROLE);
        String spawner = getStringObjVar(actor, OBJVAR_SPAWNER);
        return squad_state.validRole(role)
                && (!hasObjVar(actor, squad_binding.SITE_OWNER) || squad_binding.siteMember(actor))
                && mounted_sandtrooper.isFromSpawner(actor, spawner);
    }

    public static boolean patrolAllowed(obj_id actor) throws InterruptedException
    {
        if (!managed(actor))
        {
            return true;
        }
        int generation = getIntObjVar(actor, OBJVAR_GENERATION);
        return generation > 0 && getIntObjVar(actor, OBJVAR_PERMISSION) == generation;
    }

    public static void signal(obj_id actor, String event) throws InterruptedException
    {
        if (column_member.managed(actor))
        {
            column_member.signal(actor, event);
            return;
        }
        if (event == null || event.length() == 0 || !managed(actor))
        {
            return;
        }
        if ("mountedReady".equals(event))
        {
            setObjVar(actor, OBJVAR_MOUNT_READY, 1);
        }
        else if ("terminalRetire".equals(event) || "lostPair".equals(event))
        {
            removeObjVar(actor, OBJVAR_MOUNT_READY);
        }
        notifyCoordinator(actor, event);
    }

    public void configureAndRegister(obj_id self) throws InterruptedException
    {
        if (hasObjVar(self, squad_binding.SITE_OWNER))
        {
            if (eligible(self) && managed(self))
            {
                squad_monitor.prepareMember(self);
                squad_monitor.applyPatrolView(self);
                startHandshake(self);
            }
            return;
        }
        if (!eligible(self) || !dataTableOpen(TABLE))
        {
            return;
        }
        int selected = -1;
        int selectedRole = squad_state.ROLE_INVALID;
        int rows = dataTableGetNumRows(TABLE);
        for (int row = 0; row < rows; row++)
        {
            int role = roleFromRow(self, row);
            if (squad_state.validRole(role))
            {
                if (selected != -1)
                {
                    setObjVar(self, OBJVAR_FAILURE, "configurationAmbiguous");
                    return;
                }
                selected = row;
                selectedRole = role;
            }
        }
        if (selected < 0 || !validProfileRow(self, selected))
        {
            setObjVar(self, OBJVAR_FAILURE, selected < 0 ? "configurationMissing" : "configurationInvalid");
            return;
        }

        String profile = dataTableGetString(TABLE, selected, "name");
        String coordinatorSpawner = squad_binding.spawner(self, TABLE, selected, "coordinatorSpawner");
        String actorSpawner = spawnerForRole(self, selected, selectedRole);
        obj_id coordinator = parseSpawner(coordinatorSpawner);
        if (!isIdValid(coordinator) || !mounted_sandtrooper.isFromSpawner(self, actorSpawner)
                || !matches(self, OBJVAR_PROFILE, profile) || !matches(self, OBJVAR_COORDINATOR, coordinator)
                || !matches(self, OBJVAR_SPAWNER, actorSpawner)
                || (hasObjVar(self, OBJVAR_ROLE) && getIntObjVar(self, OBJVAR_ROLE) != selectedRole))
        {
            setObjVar(self, OBJVAR_FAILURE, "configurationConflict");
            return;
        }
        setObjVar(self, OBJVAR_PROFILE, profile);
        setObjVar(self, OBJVAR_COORDINATOR, coordinator);
        setObjVar(self, OBJVAR_SPAWNER, actorSpawner);
        setObjVar(self, OBJVAR_ROLE, selectedRole);
        if (selectedRole == squad_state.ROLE_LEADER && hasObjVar(self, OBJVAR_DISPLAY_NAME))
        {
            String displayName = getStringObjVar(self, OBJVAR_DISPLAY_NAME);
            if (nonempty(displayName))
            {
                setName(self, displayName);
            }
        }
        removeObjVar(self, OBJVAR_FAILURE);
        squad_monitor.prepareMember(self);
        squad_monitor.applyPatrolView(self);
        startHandshake(self);
    }

    public boolean eligible(obj_id actor) throws InterruptedException
    {
        return isIdValid(actor) && exists(actor) && !isPlayer(actor) && !isDead(actor)
                && !ai_lib.isIncapacitated(actor);
    }

    public boolean matches(obj_id actor, String key, String value) throws InterruptedException
    {
        return !hasObjVar(actor, key) || value.equals(getStringObjVar(actor, key));
    }

    public boolean matches(obj_id actor, String key, obj_id value) throws InterruptedException
    {
        return !hasObjVar(actor, key) || value == getObjIdObjVar(actor, key);
    }

    public int roleFromRow(obj_id actor, int row) throws InterruptedException
    {
        int role = squad_state.ROLE_INVALID;
        for (int candidate = 0; candidate < squad_state.ROLE_COUNT; candidate++)
        {
            if (mounted_sandtrooper.isFromSpawner(actor, spawnerForRole(actor, row, candidate)))
            {
                if (squad_state.validRole(role))
                {
                    return squad_state.ROLE_INVALID;
                }
                role = candidate;
            }
        }
        return role;
    }

    public String spawnerForRole(obj_id actor, int row, int role) throws InterruptedException
    {
        if (role == squad_state.ROLE_LEADER)
        {
            return squad_binding.spawner(actor, TABLE, row, "leaderSpawner");
        }
        if (role == squad_state.ROLE_ESCORT_1)
        {
            return squad_binding.spawner(actor, TABLE, row, "escort1Spawner");
        }
        if (role == squad_state.ROLE_ESCORT_2)
        {
            return squad_binding.spawner(actor, TABLE, row, "escort2Spawner");
        }
        return "";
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
                && nonempty(escort2) && nonempty(route) && leader.equals(coordinator)
                && isIdValid(parseSpawner(coordinator)) && isIdValid(parseSpawner(leader))
                && (solo || (!leader.equals(escort1) && !leader.equals(escort2) && !escort1.equals(escort2)
                && isIdValid(parseSpawner(escort1)) && isIdValid(parseSpawner(escort2))))
                && radius > 0.0f && radius <= 64.0f
                && (solo ? rear == 0.0f && lateral == 0.0f
                : rear > 0.0f && rear <= 64.0f && lateral >= 0.0f && lateral <= 64.0f);
    }

    public boolean nonempty(String value)
    {
        return value != null && value.length() > 0;
    }

    public static obj_id parseSpawner(String value)
    {
        if (value == null || value.length() == 0)
        {
            return null;
        }
        try
        {
            return obj_id.getObjId(Long.parseLong(value));
        }
        catch (NumberFormatException ignored)
        {
            return null;
        }
    }

    public void startHandshake(obj_id actor) throws InterruptedException
    {
        int sequence = utils.getIntScriptVar(actor, SCRIPTVAR_HANDSHAKE) + 1;
        utils.setScriptVar(actor, SCRIPTVAR_HANDSHAKE, sequence);
        utils.setScriptVar(actor, SCRIPTVAR_ATTEMPTS, 1);
        utils.removeScriptVar(actor, SCRIPTVAR_ACK);
        notifyCoordinator(actor, "register");
        dictionary retry = new dictionary();
        retry.put("sequence", sequence);
        messageTo(actor, "squadRegistrationRetry", retry, HANDSHAKE_DELAY, false);
    }

    public int squadRegistrationRetry(obj_id self, dictionary params) throws InterruptedException
    {
        if (params == null || !managed(self) || utils.hasScriptVar(self, SCRIPTVAR_ACK)
                || params.getInt("sequence") != utils.getIntScriptVar(self, SCRIPTVAR_HANDSHAKE))
        {
            return SCRIPT_CONTINUE;
        }
        int attempts = utils.getIntScriptVar(self, SCRIPTVAR_ATTEMPTS);
        if (attempts >= MAX_HANDSHAKE_ATTEMPTS)
        {
            setObjVar(self, OBJVAR_FAILURE, "registrationTimeout");
            return SCRIPT_CONTINUE;
        }
        utils.setScriptVar(self, SCRIPTVAR_ATTEMPTS, attempts + 1);
        notifyCoordinator(self, "register");
        messageTo(self, "squadRegistrationRetry", params, HANDSHAKE_DELAY, false);
        return SCRIPT_CONTINUE;
    }

    public static void notifyCoordinator(obj_id actor, String event) throws InterruptedException
    {
        if (!isIdValid(actor) || !hasObjVar(actor, OBJVAR_COORDINATOR))
        {
            return;
        }
        obj_id coordinator = getObjIdObjVar(actor, OBJVAR_COORDINATOR);
        if (!isIdValid(coordinator))
        {
            return;
        }
        dictionary notice = new dictionary();
        notice.put("actor", actor);
        notice.put("event", event);
        notice.put("role", hasObjVar(actor, OBJVAR_ROLE) ? getIntObjVar(actor, OBJVAR_ROLE) : squad_state.ROLE_INVALID);
        notice.put("epoch", hasObjVar(actor, OBJVAR_EPOCH) ? getIntObjVar(actor, OBJVAR_EPOCH) : 0);
        notice.put("generation", hasObjVar(actor, OBJVAR_GENERATION) ? getIntObjVar(actor, OBJVAR_GENERATION) : 0);
        notice.put("departAttempt", utils.getIntScriptVar(actor, SCRIPTVAR_DEPART_ATTEMPT));
        notice.put("failure", hasObjVar(actor, OBJVAR_FAILURE) ? getStringObjVar(actor, OBJVAR_FAILURE) : "");
        messageTo(coordinator, "squadEvent", notice, 0.0f, false);
    }

    public int squadCommand(obj_id self, dictionary params) throws InterruptedException
    {
        if (params == null || !managed(self) || params.getObjId("coordinator") != getObjIdObjVar(self, OBJVAR_COORDINATOR))
        {
            return SCRIPT_CONTINUE;
        }
        String command = params.getString("command");
        int epoch = params.getInt("epoch");
        int generation = params.getInt("generation");
        if ("bound".equals(command))
        {
            if (epoch <= 0 || generation <= 0)
            {
                return SCRIPT_CONTINUE;
            }
            int currentEpoch = getIntObjVar(self, OBJVAR_EPOCH);
            int currentGeneration = getIntObjVar(self, OBJVAR_GENERATION);
            if (epoch < currentEpoch || (epoch == currentEpoch && generation < currentGeneration))
            {
                return SCRIPT_CONTINUE;
            }
            boolean changed = epoch != currentEpoch || generation != currentGeneration;
            boolean unacknowledged = !utils.hasScriptVar(self, SCRIPTVAR_ACK);
            setObjVar(self, OBJVAR_EPOCH, epoch);
            setObjVar(self, OBJVAR_GENERATION, generation);
            if (changed)
            {
                clearPatrolRetry(self);
                clearSoloPatrolHint(self);
                removeObjVar(self, OBJVAR_PERMISSION);
                clearMoveCommand(self);
                stopFormationChecks(self);
                clearFormationHold(self);
                utils.removeScriptVar(self, SCRIPTVAR_FORMATION_LAST_HOLD_TOKEN);
                utils.removeScriptVar(self, SCRIPTVAR_SECTION_REVISION);
            }
            utils.setScriptVar(self, SCRIPTVAR_ACK, 1);
            removeObjVar(self, OBJVAR_FAILURE);
            if (hasObjVar(self, OBJVAR_MOUNT_READY) && (changed || unacknowledged))
            {
                notifyCoordinator(self, "mountedReady");
            }
            return SCRIPT_CONTINUE;
        }
        if (epoch != getIntObjVar(self, OBJVAR_EPOCH) || generation != getIntObjVar(self, OBJVAR_GENERATION))
        {
            return SCRIPT_CONTINUE;
        }
        if ("combat".equals(command))
        {
            if (getIntObjVar(self, OBJVAR_ROLE) == squad_state.ROLE_LEADER)
            {
                utils.removeScriptVar(getObjIdObjVar(self, OBJVAR_COORDINATOR), squad_coordinator.SHARED_TRAIL);
            }
            utils.removeScriptVar(self, SCRIPTVAR_PATROL_RETRY_PENDING);
            removeObjVar(self, OBJVAR_PERMISSION);
            stopFormationChecks(self);
            clearFormationHold(self);
            return SCRIPT_CONTINUE;
        }
        if (mounted_sandtrooper.scoutRecoveryActive(self))
        {
            // Stock combat/tether and then the bike return own this actor until
            // remount validation. A queued squad move cannot steal that path.
            return SCRIPT_CONTINUE;
        }
        if ("formationHold".equals(command))
        {
            holdFormationPatrol(self, params, epoch, generation);
            return SCRIPT_CONTINUE;
        }
        if ("formationResume".equals(command))
        {
            resumeFormationPatrol(self, params, epoch, generation);
            return SCRIPT_CONTINUE;
        }
        if ("hold".equals(command))
        {
            removeObjVar(self, OBJVAR_PERMISSION);
            stopFormationChecks(self);
            clearFormationHold(self);
            clearMoveCommand(self);
            if (!ai_lib.isInCombat(self) && !aiIsTethered(self))
            {
                stop(self);
            }
            return SCRIPT_CONTINUE;
        }
        if ("depart".equals(command))
        {
            int attempt = params.getInt("departAttempt");
            if (!squad_coordinator.currentDepartureOrder(getObjIdObjVar(self, OBJVAR_COORDINATOR), self, attempt, epoch, generation))
            {
                return SCRIPT_CONTINUE;
            }
            utils.setScriptVar(self, SCRIPTVAR_DEPART_ATTEMPT, attempt);
            stopFormationChecks(self);
            clearFormationHold(self);
            beginPath(self, params.getLocation("target"), "depart", epoch, generation);
            return SCRIPT_CONTINUE;
        }
        if ("return".equals(command))
        {
            stopFormationChecks(self);
            clearFormationHold(self);
            beginPath(self, params.getLocation("target"), "return", epoch, generation);
            return SCRIPT_CONTINUE;
        }
        if ("patrol".equals(command) || "resume".equals(command))
        {
            if (getIntObjVar(self, OBJVAR_ROLE) == squad_state.ROLE_LEADER)
            {
                clearFormationHold(self);
                clearMoveCommand(self);
                restorePatrol(self, params.getLocationArray("route"), epoch, generation, params.getInt("patrolStart"));
            }
            return SCRIPT_CONTINUE;
        }
        if ("follow".equals(command))
        {
            obj_id coordinator = getObjIdObjVar(self, OBJVAR_COORDINATOR);
            int state = getIntObjVar(coordinator, squad_coordinator.OBJVAR_STATE);
            int revision = params.getInt("sectionRevision");
            if ((state != squad_state.DEPARTING && state != squad_state.PATROLLING)
                    || getBooleanObjVar(coordinator, squad_coordinator.OBJVAR_CASUALTY)
                    || revision != utils.getIntScriptVar(coordinator, squad_coordinator.SCRIPTVAR_SECTION_REVISION))
            {
                return SCRIPT_CONTINUE;
            }
            if (revision != utils.getIntScriptVar(self, SCRIPTVAR_SECTION_REVISION))
            {
                // Keep the one scheduled check chain. Mode revisions reject old
                // reports; only lag/readiness sampled for the old slot is reset.
                utils.removeScriptVar(self, SCRIPTVAR_FORMATION_FAR_SINCE);
                utils.removeScriptVar(self, SCRIPTVAR_FORMATION_ALERTED);
                utils.removeScriptVar(self, SCRIPTVAR_FORMATION_IN_SLOT);
                utils.setScriptVar(self, SCRIPTVAR_SECTION_REVISION, revision);
            }
            restoreFollow(self, params.getObjId("leader"), params.getFloat("offsetX"), params.getFloat("offsetZ"), epoch, generation);
            if (params.getInt("monitorFormation") != 0)
            {
                startFormationChecks(self, params.getObjId("leader"), epoch, generation);
            }
            else
            {
                stopFormationChecks(self);
            }
        }
        return SCRIPT_CONTINUE;
    }

    public void holdFormationPatrol(obj_id actor, dictionary params, int epoch, int generation) throws InterruptedException
    {
        int token = params.getInt("formationHoldToken");
        if (getIntObjVar(actor, OBJVAR_ROLE) != squad_state.ROLE_LEADER || token <= 0
                || ai_lib.isInCombat(actor) || aiIsTethered(actor)
                || !squad_coordinator.currentFormationOrder(getObjIdObjVar(actor, OBJVAR_COORDINATOR), actor, token, epoch, generation))
        {
            return;
        }
        if (formationHoldMatches(actor, epoch, generation, token))
        {
            if (hasSuspendedMovement(actor))
            {
                notifyFormationCoordinator(actor, "formationHeld", 0, 0, token);
            }
            else
            {
                clearFormationHold(actor);
                notifyFormationCoordinator(actor, "formationHoldFailed", 0, 0, token);
            }
            return;
        }
        if (token <= utils.getIntScriptVar(actor, SCRIPTVAR_FORMATION_LAST_HOLD_TOKEN))
        {
            return;
        }
        utils.setScriptVar(actor, SCRIPTVAR_FORMATION_LAST_HOLD_TOKEN, token);
        if (hasSuspendedMovement(actor) || aiGetMovementState(actor) != MOVEMENT_PATROL
                || !suspendMovement(actor))
        {
            notifyFormationCoordinator(actor, "formationHoldFailed", 0, 0, token);
            return;
        }
        utils.setScriptVar(actor, SCRIPTVAR_FORMATION_HOLD_EPOCH, epoch);
        utils.setScriptVar(actor, SCRIPTVAR_FORMATION_HOLD_GENERATION, generation);
        utils.setScriptVar(actor, SCRIPTVAR_FORMATION_HOLD_TOKEN, token);
        notifyFormationCoordinator(actor, "formationHeld", 0, 0, token);
    }

    public void resumeFormationPatrol(obj_id actor, dictionary params, int epoch, int generation) throws InterruptedException
    {
        int token = params.getInt("formationHoldToken");
        if (getIntObjVar(actor, OBJVAR_ROLE) != squad_state.ROLE_LEADER
                || !formationHoldMatches(actor, epoch, generation, token)
                || ai_lib.isInCombat(actor) || aiIsTethered(actor)
                || !squad_coordinator.currentFormationOrder(getObjIdObjVar(actor, OBJVAR_COORDINATOR), actor, token, epoch, generation))
        {
            return;
        }
        if (params.getInt("sectionRevision") != utils.getIntScriptVar(getObjIdObjVar(actor, OBJVAR_COORDINATOR), squad_coordinator.SCRIPTVAR_SECTION_REVISION))
        {
            notifyFormationCoordinator(actor, "formationResumeDeferred", 0, 0, token);
            return;
        }
        if (!hasSuspendedMovement(actor))
        {
            clearFormationHold(actor);
            notifyFormationCoordinator(actor, "formationHoldFailed", 0, 0, token);
            return;
        }
        if (!escortsWithinFormation(getObjIdObjVar(actor, OBJVAR_COORDINATOR), actor))
        {
            notifyFormationCoordinator(actor, "formationResumeDeferred", 0, 0, token);
            return;
        }
        if (resumeMovement(actor))
        {
            clearFormationHold(actor);
            notifyFormationCoordinator(actor, "formationResumed", 0, 0, token);
        }
        else
        {
            clearFormationHold(actor);
            notifyFormationCoordinator(actor, "formationHoldFailed", 0, 0, token);
        }
    }

    public boolean formationHoldMatches(obj_id actor, int epoch, int generation, int token) throws InterruptedException
    {
        return token > 0 && utils.getIntScriptVar(actor, SCRIPTVAR_FORMATION_HOLD_EPOCH) == epoch
                && utils.getIntScriptVar(actor, SCRIPTVAR_FORMATION_HOLD_GENERATION) == generation
                && utils.getIntScriptVar(actor, SCRIPTVAR_FORMATION_HOLD_TOKEN) == token;
    }

    public void clearFormationHold(obj_id actor) throws InterruptedException
    {
        utils.removeScriptVar(actor, SCRIPTVAR_FORMATION_HOLD_EPOCH);
        utils.removeScriptVar(actor, SCRIPTVAR_FORMATION_HOLD_GENERATION);
        utils.removeScriptVar(actor, SCRIPTVAR_FORMATION_HOLD_TOKEN);
    }

    public void beginPath(obj_id actor, location target, String kind, int epoch, int generation) throws InterruptedException
    {
        if (target == null || ai_lib.isInCombat(actor) || aiIsTethered(actor))
        {
            return;
        }
        if ("depart".equals(kind) && sameSpace(getLocation(actor), target) && getDistance(actor, target) <= 1.5f)
        {
            if (hasSuspendedMovement(actor))
            {
                resumeMovement(actor);
            }
            stop(actor);
            clearMoveCommand(actor);
            removeObjVar(actor, OBJVAR_PERMISSION);
            squad_monitor.event(getObjIdObjVar(actor, OBJVAR_COORDINATOR), "departAlreadyArrived", "actor=" + actor);
            notifyCoordinator(actor, "departed");
            return;
        }
        boolean same = moveCommandMatches(actor, kind, epoch, generation, target);
        setObjVar(actor, OBJVAR_PERMISSION, generation);
        setPatrolPace(actor);
        if (same)
        {
            if (getDistance(actor, target) <= 1.5f)
            {
                clearMoveCommand(actor);
                removeObjVar(actor, OBJVAR_PERMISSION);
                notifyCoordinator(actor, "depart".equals(kind) ? "departed" : "assemblyArrived");
                return;
            }
            if (hasSuspendedMovement(actor))
            {
                resumeMovement(actor);
                return;
            }
            if (aiGetMovementState(actor) != MOVEMENT_IDLE)
            {
                return;
            }
        }
        if (!same && hasSuspendedMovement(actor))
        {
            resumeMovement(actor);
        }
        if ("return".equals(kind))
        {
            if (!same)
            {
                stop(actor);
                ai_lib.clearPatrolPath(actor);
            }
            if (getDistance(actor, target) <= 1.5f)
            {
                clearMoveCommand(actor);
                removeObjVar(actor, OBJVAR_PERMISSION);
                notifyCoordinator(actor, "assemblyArrived");
                return;
            }
        }
        else
        {
            stop(actor);
        }
        utils.setScriptVar(actor, SCRIPTVAR_MOVE_KIND, kind);
        utils.setScriptVar(actor, SCRIPTVAR_MOVE_EPOCH, epoch);
        utils.setScriptVar(actor, SCRIPTVAR_MOVE_GENERATION, generation);
        utils.setScriptVar(actor, SCRIPTVAR_MOVE_TARGET, target);
        if ("depart".equals(kind))
        {
            squad_monitor.event(getObjIdObjVar(actor, OBJVAR_COORDINATOR), "departCommand", "actor=" + actor
                    + " attempt=" + utils.getIntScriptVar(actor, SCRIPTVAR_DEPART_ATTEMPT)
                    + " targetX=" + squad_monitor.tenth(target.x) + " targetY=" + squad_monitor.tenth(target.y)
                    + " targetZ=" + squad_monitor.tenth(target.z) + " distance=" + squad_monitor.tenth(getDistance(actor, target)));
        }
        pathTo(actor, target);
    }

    public void restorePatrol(obj_id actor, location[] route, int epoch, int generation) throws InterruptedException
    {
        restorePatrol(actor, route, epoch, generation, 0);
    }

    public void restorePatrol(obj_id actor, location[] route, int epoch, int generation, int start) throws InterruptedException
    {
        if (route == null || route.length < 3 || route.length > 128 || start < 0 || start >= route.length
                || ai_lib.isInCombat(actor) || aiIsTethered(actor))
        {
            return;
        }
        setObjVar(actor, OBJVAR_PERMISSION, generation);
        setPatrolPace(actor);
        if (aiGetMovementState(actor) == MOVEMENT_PATROL
                && !utils.hasScriptVar(actor, SCRIPTVAR_PATROL_RETRY_PENDING))
        {
            return;
        }
        if (hasSuspendedMovement(actor))
        {
            ai_lib.resumePatrol(actor);
            return;
        }
        if (getIntObjVar(actor, OBJVAR_PATROL_EPOCH) == epoch
                && getIntObjVar(actor, OBJVAR_PATROL_GENERATION) == generation)
        {
            // A healthy/saved native patrol above keeps its exact cursor. Only a
            // lost/failed patrol uses the authored forward-recovery contract.
            patrolDiagnostic(actor, "patrolInterrupted");
            retryInterruptedPatrol(actor, route, epoch, generation);
            return;
        }
        clearPatrolRetry(actor);
        clearSoloPatrolHint(actor);
        stop(actor);
        startPatrolAt(actor, route, start);
        setObjVar(actor, OBJVAR_PATROL_EPOCH, epoch);
        setObjVar(actor, OBJVAR_PATROL_GENERATION, generation);
    }

    public static void clearPatrolRetry(obj_id actor) throws InterruptedException
    {
        utils.removeScriptVar(actor, SCRIPTVAR_PATROL_RETRY_PENDING);
        utils.removeScriptVar(actor, SCRIPTVAR_PATROL_RETRY_COUNT);
        utils.removeScriptVar(actor, SCRIPTVAR_PATROL_RETRY_INDEX);
        utils.removeScriptVar(actor, SCRIPTVAR_PATROL_RETRY_ORIGIN);
        utils.removeScriptVar(actor, SCRIPTVAR_PATROL_RETRY_EXHAUSTED);
    }

    public static void startPatrolAt(obj_id actor, location[] route, int start) throws InterruptedException
    {
        // base_class.patrol(location[], ..., startPoint) forwards zero to native.
        // Only a NEW patrol needs a cyclic reorder. Never rotate/replace an
        // existing or suspended native patrol; those retain their real cursor.
        location[] ordered = route;
        if (start != 0)
        {
            ordered = new location[route.length];
            for (int i = 0; i < route.length; i++)
            {
                ordered[i] = route[(start + i) % route.length];
            }
        }
        ai_lib.setPatrolPath(actor, ordered, 0);
    }

    public static void setPatrolPace(obj_id actor) throws InterruptedException
    {
        if (getIntObjVar(actor, OBJVAR_ROLE) == squad_state.ROLE_LEADER
                && squad_binding.soloProfile(getObjIdObjVar(actor, OBJVAR_COORDINATOR))
                && isIdValid(getMountId(actor)) && !hasObjVar(actor, mounted_sandtrooper.OBJVAR_RETIRED))
        {
            setMovementRun(actor);
        }
        else
        {
            setMovementWalk(actor);
        }
    }

    public static void clearSoloPatrolHint(obj_id actor) throws InterruptedException
    {
        utils.removeScriptVar(actor, SCRIPTVAR_SOLO_SAMPLE);
        utils.removeScriptVar(actor, SCRIPTVAR_SOLO_DIRECTION);
        utils.removeScriptVar(actor, SCRIPTVAR_SOLO_INDEX);
    }

    public static void observeSoloPatrol(obj_id coordinator) throws InterruptedException
    {
        // Recovery hint only, on the existing heartbeat. Never steer/restart a
        // healthy native patrol or infer its cursor from the first spatial tie.
        if (!squad_binding.soloProfile(coordinator)
                || getIntObjVar(coordinator, squad_coordinator.OBJVAR_STATE) != squad_state.PATROLLING)
        {
            return;
        }
        obj_id[] roster = getObjIdArrayObjVar(coordinator, squad_coordinator.OBJVAR_MEMBERS);
        obj_id actor = roster == null || roster.length != squad_coordinator.memberCount(coordinator) ? null : roster[squad_state.ROLE_LEADER];
        if (!managed(actor) || ai_lib.isInCombat(actor) || aiIsTethered(actor)
                || hasSuspendedMovement(actor) || aiGetMovementState(actor) != MOVEMENT_PATROL)
        {
            return;
        }
        nearestPatrolPoint(actor, utils.getLocationArrayScriptVar(coordinator, squad_coordinator.SCRIPTVAR_ROUTE));
    }

    public static int nearestPatrolPoint(obj_id actor, location[] route) throws InterruptedException
    {
        location at = getLocation(actor);
        if (at == null || route == null || route.length == 0)
        {
            return -1;
        }
        boolean solo = squad_binding.soloProfile(getObjIdObjVar(actor, OBJVAR_COORDINATOR));
        location direction = null;
        int anchor = -1;
        if (solo)
        {
            location previous = utils.getLocationScriptVar(actor, SCRIPTVAR_SOLO_SAMPLE);
            direction = utils.getLocationScriptVar(actor, SCRIPTVAR_SOLO_DIRECTION);
            if (sameSpace(at, previous) && groundFormationDistance(at, previous) > 0.5f)
            {
                direction = new location(at);
                float distance = groundFormationDistance(at, previous);
                direction.x = (at.x - previous.x) / distance;
                direction.z = (at.z - previous.z) / distance;
                utils.setScriptVar(actor, SCRIPTVAR_SOLO_DIRECTION, direction);
            }
            if (utils.hasScriptVar(actor, SCRIPTVAR_SOLO_INDEX))
            {
                anchor = utils.getIntScriptVar(actor, SCRIPTVAR_SOLO_INDEX);
            }
        }
        int nearest = -1;
        float bestDistance = Float.MAX_VALUE, bestDirection = -2.0f;
        for (int index = 0; index < route.length; index++)
        {
            if (!sameSpace(at, route[index]))
            {
                continue;
            }
            float distance = groundFormationDistance(at, route[index]);
            float alignment = -1.0f;
            location incoming = route[(index + route.length - 1) % route.length];
            float length = groundFormationDistance(incoming, route[index]);
            if (direction != null && length > 0.01f)
            {
                alignment = (direction.x * (route[index].x - incoming.x)
                        + direction.z * (route[index].z - incoming.z)) / length;
            }
            boolean tied = solo && Math.abs(distance - bestDistance) <= 0.25f;
            boolean forwardTie = anchor >= 0 && nearest >= 0 && Math.abs(alignment - bestDirection) < 0.01f
                    && (index - anchor + route.length) % route.length < (nearest - anchor + route.length) % route.length;
            if ((!tied && distance < bestDistance) || (tied && (alignment > bestDirection + 0.01f || forwardTie)))
            {
                nearest = index;
                bestDistance = distance;
                bestDirection = alignment;
            }
        }
        if (solo && nearest >= 0)
        {
            if (direction == null && anchor < 0)
            {
                for (int index = 0; index < route.length; index++)
                {
                    if (index != nearest && sameSpace(at, route[index])
                            && Math.abs(groundFormationDistance(at, route[index]) - bestDistance) <= 0.25f)
                    {
                        // After lost script state, a duplicate coordinate alone
                        // cannot identify the leg. Wait for physical direction;
                        // never guess outbound and bounce back to the far end.
                        utils.setScriptVar(actor, SCRIPTVAR_SOLO_SAMPLE, new location(at));
                        return -1;
                    }
                }
            }
            utils.setScriptVar(actor, SCRIPTVAR_SOLO_SAMPLE, new location(at));
            utils.setScriptVar(actor, SCRIPTVAR_SOLO_INDEX, nearest);
        }
        return nearest;
    }

    public boolean patrolRetryEligible(obj_id actor, int epoch, int generation) throws InterruptedException
    {
        obj_id coordinator = getObjIdObjVar(actor, OBJVAR_COORDINATOR);
        return currentPatrolOwner(actor, epoch, generation) && !hasSuspendedMovement(actor)
                && utils.getIntScriptVar(coordinator, squad_coordinator.SCRIPTVAR_FORMATION_HOLD_TOKEN) <= 0;
    }

    public static boolean currentPatrolOwner(obj_id actor, int epoch, int generation) throws InterruptedException
    {
        if (!currentPatrolBinding(actor, epoch, generation) || isDead(actor) || ai_lib.isIncapacitated(actor)
                || ai_lib.isInCombat(actor) || aiIsTethered(actor))
        {
            return false;
        }
        obj_id coordinator = getObjIdObjVar(actor, OBJVAR_COORDINATOR);
        return !getBooleanObjVar(coordinator, squad_coordinator.OBJVAR_CASUALTY)
                && getIntObjVar(coordinator, squad_coordinator.OBJVAR_COMBAT_MASK) == 0
                && getIntObjVar(coordinator, squad_coordinator.OBJVAR_RECOVERY_MASK) == 0;
    }

    public static boolean currentPatrolBinding(obj_id actor, int epoch, int generation) throws InterruptedException
    {
        // Ownership and permission to move are separate. A temporary recovery
        // guard must defer an explicit native failure, not erase it.
        if (!managed(actor)
                || getIntObjVar(actor, OBJVAR_ROLE) != squad_state.ROLE_LEADER
                || epoch != getIntObjVar(actor, OBJVAR_PATROL_EPOCH)
                || generation != getIntObjVar(actor, OBJVAR_PATROL_GENERATION))
        {
            return false;
        }
        obj_id coordinator = getObjIdObjVar(actor, OBJVAR_COORDINATOR);
        if (!isIdValid(coordinator) || !exists(coordinator)
                || getIntObjVar(coordinator, squad_coordinator.OBJVAR_EPOCH) != epoch
                || getIntObjVar(coordinator, squad_coordinator.OBJVAR_GENERATION) != generation
                || getIntObjVar(coordinator, squad_coordinator.OBJVAR_STATE) != squad_state.PATROLLING)
        {
            return false;
        }
        obj_id[] roster = getObjIdArrayObjVar(coordinator, squad_coordinator.OBJVAR_MEMBERS);
        return roster != null && roster.length == squad_coordinator.memberCount(coordinator) && roster[squad_state.ROLE_LEADER] == actor;
    }

    public static void checkPatrolRecovery(obj_id coordinator) throws InterruptedException
    {
        obj_id[] roster = getObjIdArrayObjVar(coordinator, squad_coordinator.OBJVAR_MEMBERS);
        if (roster == null || roster.length == 0)
        {
            return;
        }
        obj_id leader = roster[squad_state.ROLE_LEADER];
        if (!currentPatrolOwner(leader, getIntObjVar(coordinator, squad_coordinator.OBJVAR_EPOCH),
                getIntObjVar(coordinator, squad_coordinator.OBJVAR_GENERATION)))
        {
            return;
        }
        if (utils.hasScriptVar(leader, SCRIPTVAR_PATROL_RETRY_EXHAUSTED)
                && getGameTime() < utils.getIntScriptVar(leader, SCRIPTVAR_PATROL_RETRY_EXHAUSTED))
        {
            return;
        }
        if (utils.hasScriptVar(leader, SCRIPTVAR_PATROL_RETRY_PENDING)
                || (aiGetMovementState(leader) == MOVEMENT_IDLE && !hasSuspendedMovement(leader)
                && utils.getIntScriptVar(coordinator, squad_coordinator.SCRIPTVAR_FORMATION_HOLD_TOKEN) <= 0))
        {
            // Reuse the coordinator's tokened commands and hold reconciliation.
            // No second timer chain, inline native restart, teleport or respawn.
            notifyCoordinator(leader, "calmReady");
        }
    }

    public void retryInterruptedPatrol(obj_id actor, location[] route, int epoch, int generation) throws InterruptedException
    {
        if (!patrolRetryEligible(actor, epoch, generation))
        {
            return;
        }
        location at = getLocation(actor);
        int nearest = nearestPatrolPoint(actor, route);
        if (nearest < 0)
        {
            return;
        }
        location origin = utils.getLocationScriptVar(actor, SCRIPTVAR_PATROL_RETRY_ORIGIN);
        // Actual progress, not merely accepting a path request, ends a failure episode.
        if (origin == null || !sameSpace(at, origin) || groundFormationDistance(at, origin) > 0.5f)
        {
            clearPatrolRetry(actor);
            utils.setScriptVar(actor, SCRIPTVAR_PATROL_RETRY_ORIGIN, new location(at));
            utils.setScriptVar(actor, SCRIPTVAR_PATROL_RETRY_INDEX, nearest);
        }
        int count = utils.getIntScriptVar(actor, SCRIPTVAR_PATROL_RETRY_COUNT);
        utils.removeScriptVar(actor, SCRIPTVAR_PATROL_RETRY_PENDING);
        if (count >= Math.min(MAX_PATROL_RETRIES, route.length - 1))
        {
            utils.setScriptVar(actor, SCRIPTVAR_PATROL_RETRY_PENDING, 1);
            if (!utils.hasScriptVar(actor, SCRIPTVAR_PATROL_RETRY_EXHAUSTED))
            {
                utils.setScriptVar(actor, SCRIPTVAR_PATROL_RETRY_EXHAUSTED, getGameTime() + PATROL_RETRY_COOLDOWN);
                commandFailure(actor, "patrolRetryExhausted");
            }
            if (getGameTime() < utils.getIntScriptVar(actor, SCRIPTVAR_PATROL_RETRY_EXHAUSTED))
            {
                return;
            }
            // A new bounded batch continues forward from the last attempted
            // authored point, even if native never emitted another callback.
            count = 0;
            utils.removeScriptVar(actor, SCRIPTVAR_PATROL_RETRY_PENDING);
            utils.removeScriptVar(actor, SCRIPTVAR_PATROL_RETRY_EXHAUSTED);
        }
        int next = (utils.getIntScriptVar(actor, SCRIPTVAR_PATROL_RETRY_INDEX) + 1) % route.length;
        utils.setScriptVar(actor, SCRIPTVAR_PATROL_RETRY_INDEX, next);
        utils.setScriptVar(actor, SCRIPTVAR_PATROL_RETRY_COUNT, count + 1);
        removeObjVar(actor, OBJVAR_FAILURE);
        squad_monitor.event(getObjIdObjVar(actor, OBJVAR_COORDINATOR), "patrolRetry",
                "actor=" + actor + " attempt=" + (count + 1) + " nearestAuthored=" + (nearest + 1)
                + " startAuthored=" + (next + 1) + " epoch=" + epoch + " generation=" + generation);
        stop(actor);
        setPatrolPace(actor);
        startPatrolAt(actor, route, next);
    }

    public void restoreFollow(obj_id actor, obj_id leader, float offsetX, float offsetZ, int epoch, int generation) throws InterruptedException
    {
        if (!isIdValid(leader) || !exists(leader) || isDead(leader) || ai_lib.isIncapacitated(leader)
                || ai_lib.isInCombat(actor) || aiIsTethered(actor) || ai_lib.isInCombat(leader) || aiIsTethered(leader))
        {
            return;
        }
        boolean same = getObjIdObjVar(actor, OBJVAR_FOLLOW_TARGET) == leader
                && getIntObjVar(actor, OBJVAR_EPOCH) == epoch
                && getIntObjVar(actor, OBJVAR_GENERATION) == generation
                && getFloatObjVar(actor, OBJVAR_FOLLOW_X) == offsetX
                && getFloatObjVar(actor, OBJVAR_FOLLOW_Z) == offsetZ;
        setObjVar(actor, OBJVAR_PERMISSION, generation);
        setCatchupPace(actor, false);
        obj_id coordinator = getObjIdObjVar(actor, OBJVAR_COORDINATOR);
        if (squad_coordinator.usesGuideTrail(coordinator))
        {
            clearMoveCommand(actor); // Trail completions must not acknowledge an old regroup return.
            if (!same)
            {
                utils.removeScriptVar(actor, SCRIPTVAR_GUIDE_GOAL);
            }
            setObjVar(actor, OBJVAR_FOLLOW_TARGET, leader);
            setObjVar(actor, OBJVAR_FOLLOW_X, offsetX);
            setObjVar(actor, OBJVAR_FOLLOW_Z, offsetZ);
            steerGuideTrail(actor, coordinator, leader, offsetX, offsetZ);
            return;
        }
        if (same && hasSuspendedMovement(actor))
        {
            resumeMovement(actor);
            return;
        }
        if (same && aiGetMovementState(actor) == MOVEMENT_FOLLOW)
        {
            return;
        }
        location offset = new location();
        offset.x = offsetX;
        offset.z = offsetZ;
        if (!follow(actor, leader, offset))
        {
            removeObjVar(actor, OBJVAR_PERMISSION);
            commandFailure(actor, "followRejected");
            return;
        }
        setObjVar(actor, OBJVAR_FOLLOW_TARGET, leader);
        setObjVar(actor, OBJVAR_FOLLOW_X, offsetX);
        setObjVar(actor, OBJVAR_FOLLOW_Z, offsetZ);
        utils.removeScriptVar(actor, SCRIPTVAR_TRAIL_OFFSET); // a fresh nominal follow; re-aim from it
    }

    public void startFormationChecks(obj_id actor, obj_id leader, int epoch, int generation) throws InterruptedException
    {
        obj_id coordinator = getObjIdObjVar(actor, OBJVAR_COORDINATOR);
        int role = getIntObjVar(actor, OBJVAR_ROLE);
        if ((role <= 0 || role >= squad_coordinator.memberCount(coordinator))
                || epoch <= 0 || generation <= 0 || !isIdValid(leader) || !exists(leader)
                || getIntObjVar(actor, OBJVAR_PERMISSION) != generation)
        {
            stopFormationChecks(actor);
            return;
        }
        if (utils.hasScriptVar(actor, SCRIPTVAR_FORMATION_ACTIVE_SEQUENCE)
                && utils.getIntScriptVar(actor, SCRIPTVAR_FORMATION_EPOCH) == epoch
                && utils.getIntScriptVar(actor, SCRIPTVAR_FORMATION_GENERATION) == generation
                && utils.getObjIdScriptVar(actor, SCRIPTVAR_FORMATION_LEADER) == leader)
        {
            return;
        }
        stopFormationChecks(actor);
        int sequence = utils.getIntScriptVar(actor, SCRIPTVAR_FORMATION_SEQUENCE) + 1;
        if (sequence <= 0)
        {
            sequence = 1;
        }
        utils.setScriptVar(actor, SCRIPTVAR_FORMATION_SEQUENCE, sequence);
        utils.setScriptVar(actor, SCRIPTVAR_FORMATION_ACTIVE_SEQUENCE, sequence);
        utils.setScriptVar(actor, SCRIPTVAR_FORMATION_EPOCH, epoch);
        utils.setScriptVar(actor, SCRIPTVAR_FORMATION_GENERATION, generation);
        utils.setScriptVar(actor, SCRIPTVAR_FORMATION_LEADER, leader);
        scheduleFormationCheck(actor, sequence, epoch, generation);
    }

    public void scheduleFormationCheck(obj_id actor, int sequence, int epoch, int generation) throws InterruptedException
    {
        dictionary check = new dictionary();
        check.put("sequence", sequence);
        check.put("epoch", epoch);
        check.put("generation", generation);
        messageTo(actor, "squadFormationCheck", check, FORMATION_CHECK_DELAY, false);
    }

    public int squadFormationCheck(obj_id self, dictionary params) throws InterruptedException
    {
        if (params == null || !currentFormationCheck(self, params))
        {
            return SCRIPT_CONTINUE;
        }
        int sequence = params.getInt("sequence");
        int epoch = params.getInt("epoch");
        int generation = params.getInt("generation");
        obj_id leader = utils.getObjIdScriptVar(self, SCRIPTVAR_FORMATION_LEADER);
        if (!formationCheckEligible(self, leader, generation))
        {
            stopFormationChecks(self);
            return SCRIPT_CONTINUE;
        }
        // Reuse this bounded check chain; the coordinator alone selects the mode.
        notifyFormationCoordinator(self, "formationSectionCheck", sequence,
                utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_EPISODE), 0);
        float offsetX = getFloatObjVar(self, OBJVAR_FOLLOW_X);
        float offsetZ = getFloatObjVar(self, OBJVAR_FOLLOW_Z);
        obj_id coordinator = getObjIdObjVar(self, OBJVAR_COORDINATOR);
        boolean guideTrail = squad_coordinator.usesGuideTrail(coordinator);
        if (guideTrail)
        {
            steerGuideTrail(self, coordinator, leader, offsetX, offsetZ);
            if (getIntObjVar(coordinator, squad_coordinator.OBJVAR_STATE) != squad_state.PATROLLING
                    || !squad_coordinator.guideTrailReady(coordinator, leader))
            {
                // Departure steers but cannot arm a patrol-only lag episode.
                // Do not hold the leader before enough actual trail exists for
                // BOTH pairs. Otherwise a 17m history can never finish warming.
                scheduleFormationCheck(self, sequence, epoch, generation);
                return SCRIPT_CONTINUE;
            }
        }
        else if (offsetX == 0.0f)
        {
            // Single file: steer along the leader's trail; the gap rule below is shared
            // with the coordinator so neither side waits on a point the other ignores.
            location along = trailTarget(self, leader, -offsetZ);
            if (along != null)
            {
                steerToTrail(self, leader, along);
            }
        }
        else
        {
            utils.removeScriptVar(self, SCRIPTVAR_TRAIL);
            utils.removeScriptVar(self, SCRIPTVAR_TRAIL_OFFSET);
        }
        float distance = formationSeparation(leader, self, offsetX, offsetZ);
        boolean inSlot = distance <= formationRecoverDistance(coordinator, offsetZ);
        boolean wasInSlot = utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_IN_SLOT) != 0;
        boolean wasAlerted = utils.hasScriptVar(self, SCRIPTVAR_FORMATION_ALERTED);
        utils.setScriptVar(self, SCRIPTVAR_FORMATION_IN_SLOT, inSlot ? 1 : 0);
        if (inSlot)
        {
            int episode = utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_EPISODE);
            if (wasAlerted)
            {
                episode++;
                if (episode <= 0)
                {
                    episode = 1;
                }
                utils.setScriptVar(self, SCRIPTVAR_FORMATION_EPISODE, episode);
            }
            utils.removeScriptVar(self, SCRIPTVAR_FORMATION_FAR_SINCE);
            utils.removeScriptVar(self, SCRIPTVAR_FORMATION_ALERTED);
            if (!wasInSlot || utils.hasScriptVar(leader, SCRIPTVAR_FORMATION_HOLD_TOKEN))
            {
                notifyFormationCoordinator(self, "formationRecovered", sequence, episode, 0);
            }
        }
        else if (distance > formationAlertDistance(coordinator, offsetZ))
        {
            int now = getGameTime();
            if (!utils.hasScriptVar(self, SCRIPTVAR_FORMATION_FAR_SINCE))
            {
                utils.setScriptVar(self, SCRIPTVAR_FORMATION_FAR_SINCE, now);
            }
            else if (!utils.hasScriptVar(self, SCRIPTVAR_FORMATION_ALERTED)
                    && now - utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_FAR_SINCE) >= FORMATION_ALERT_SECONDS)
            {
                int episode = utils.getIntScriptVar(self, SCRIPTVAR_FORMATION_EPISODE) + 1;
                if (episode <= 0)
                {
                    episode = 1;
                }
                utils.setScriptVar(self, SCRIPTVAR_FORMATION_EPISODE, episode);
                utils.setScriptVar(self, SCRIPTVAR_FORMATION_ALERTED, 1);
                notifyFormationCoordinator(self, "formationTooFar", sequence, episode, 0);
            }
        }
        else if (!utils.hasScriptVar(self, SCRIPTVAR_FORMATION_ALERTED))
        {
            utils.removeScriptVar(self, SCRIPTVAR_FORMATION_FAR_SINCE);
        }
        if (currentFormationCheck(self, params))
        {
            scheduleFormationCheck(self, sequence, epoch, generation);
        }
        return SCRIPT_CONTINUE;
    }

    public boolean currentFormationCheck(obj_id actor, dictionary params) throws InterruptedException
    {
        int epoch = params.getInt("epoch");
        int generation = params.getInt("generation");
        return epoch > 0 && generation > 0 && params.getInt("sequence") > 0
                && params.getInt("sequence") == utils.getIntScriptVar(actor, SCRIPTVAR_FORMATION_ACTIVE_SEQUENCE)
                && epoch == getIntObjVar(actor, OBJVAR_EPOCH) && generation == getIntObjVar(actor, OBJVAR_GENERATION)
                && epoch == utils.getIntScriptVar(actor, SCRIPTVAR_FORMATION_EPOCH)
                && generation == utils.getIntScriptVar(actor, SCRIPTVAR_FORMATION_GENERATION);
    }

    public boolean formationCheckEligible(obj_id actor, obj_id leader, int generation) throws InterruptedException
    {
        obj_id coordinator = getObjIdObjVar(actor, OBJVAR_COORDINATOR);
        int role = getIntObjVar(actor, OBJVAR_ROLE);
        return managed(actor) && role > 0 && role < squad_coordinator.memberCount(coordinator)
                && livingForFormation(actor) && livingForFormation(leader) && !ai_lib.isInCombat(actor)
                && !aiIsTethered(actor) && getIntObjVar(actor, OBJVAR_PERMISSION) == generation
                && getObjIdObjVar(actor, OBJVAR_FOLLOW_TARGET) == leader;
    }

    public boolean livingForFormation(obj_id actor) throws InterruptedException
    {
        return isIdValid(actor) && exists(actor) && !isDead(actor) && !ai_lib.isIncapacitated(actor);
    }

    // Records where the leader has been (oldest first, one point per TRAIL_SPACING metres) and
    // returns the point `back` metres behind the leader along that trail, or null while the
    // trail is still shorter than that.  A leader jump (teleport) restarts the trail.
    public static location trailTarget(obj_id self, obj_id leader, float back) throws InterruptedException
    {
        location here = getLocation(leader);
        if (here == null || isIdValid(here.cell) || back <= 0.0f)
        {
            return null;
        }
        location[] trail = utils.getLocationArrayScriptVar(self, SCRIPTVAR_TRAIL);
        location last = trail != null && trail.length > 0 ? trail[trail.length - 1] : null;
        if (last == null || !sameSpace(last, here) || getDistance(last, here) > TRAIL_RESET_JUMP)
        {
            trail = new location[]{new location(here)};
        }
        else if (getDistance(last, here) >= TRAIL_SPACING)
        {
            int keep = Math.min(trail.length, TRAIL_POINTS - 1);
            location[] grown = new location[keep + 1];
            System.arraycopy(trail, trail.length - keep, grown, 0, keep);
            grown[keep] = new location(here);
            trail = grown;
        }
        utils.setScriptVar(self, SCRIPTVAR_TRAIL, trail);
        float remaining = back;
        location previous = here;
        for (int index = trail.length - 1; index >= 0; index--)
        {
            float step = getDistance(previous, trail[index]);
            if (step >= remaining && step > 0.0f)
            {
                float fraction = remaining / step;
                location point = new location(previous);
                point.x += (trail[index].x - previous.x) * fraction;
                point.z += (trail[index].z - previous.z) * fraction;
                return point;
            }
            remaining -= step;
            previous = trail[index];
        }
        return null;
    }

    // Re-aims the native follow at a trail point by converting it into the leader-relative
    // offset formationSlot uses.  The nominal offset objvars stay untouched.
    public static void steerToTrail(obj_id self, obj_id leader, location target) throws InterruptedException
    {
        location origin = getLocation(leader);
        if (origin == null || aiGetMovementState(self) != MOVEMENT_FOLLOW)
        {
            return;
        }
        double radians = Math.toRadians(getYaw(leader));
        float cosine = (float)StrictMath.cos(radians);
        float sine = (float)StrictMath.sin(radians);
        float dx = target.x - origin.x;
        float dz = target.z - origin.z;
        location offset = new location();
        offset.x = cosine * dx - sine * dz;
        offset.z = sine * dx + cosine * dz;
        location previous = utils.getLocationScriptVar(self, SCRIPTVAR_TRAIL_OFFSET);
        if (previous != null && Math.abs(previous.x - offset.x) < TRAIL_RESTEER && Math.abs(previous.z - offset.z) < TRAIL_RESTEER)
        {
            return;
        }
        if (follow(self, leader, offset))
        {
            utils.setScriptVar(self, SCRIPTVAR_TRAIL_OFFSET, offset);
        }
    }

    // How far an escort is from where it should be; the coordinator and the escort's own
    // check both use this. Ground formation error is horizontal: a slope must not make
    // an escort at its X/Z slot wait forever to reach the leader's different height.
    // Fanned out: distance to its slot beside and behind the leader.
    // Single file: the escort walks the leader's trail, so it is in place whenever it is no
    // further from the leader in a straight line than its trail distance (-offsetZ).
    public static float formationGap(obj_id leader, obj_id escort, float offsetX, float offsetZ) throws InterruptedException
    {
        location position = getLocation(escort);
        obj_id coordinator = getObjIdObjVar(escort, OBJVAR_COORDINATOR);
        if (squad_coordinator.usesGuideTrail(coordinator))
        {
            location desired = squad_coordinator.guideTrailSlot(coordinator, leader, -offsetZ, offsetX);
            return sameSpace(position, desired) ? groundFormationDistance(position, desired) : Float.MAX_VALUE;
        }
        if (offsetX == 0.0f && offsetZ < 0.0f)
        {
            location lead = getLocation(leader);
            return sameSpace(position, lead) ? Math.max(0.0f, groundFormationDistance(position, lead) + offsetZ) : Float.MAX_VALUE;
        }
        location desired = formationSlot(leader, offsetX, offsetZ);
        return sameSpace(position, desired) ? groundFormationDistance(position, desired) : Float.MAX_VALUE;
    }

    public static float formationAlertDistance(obj_id coordinator, float offsetZ) throws InterruptedException
    {
        // Trail rows may stretch by their nominal spacing before stopping the
        // guide: 8.5m excess for the front pair, 17m for the rear pair.
        return squad_coordinator.usesGuideTrail(coordinator) ? Math.max(6.0f, -offsetZ) : FORMATION_ALERT_DISTANCE;
    }

    public static float formationRecoverDistance(obj_id coordinator, float offsetZ) throws InterruptedException
    {
        return squad_coordinator.usesGuideTrail(coordinator) ? Math.max(3.0f, -offsetZ * 0.5f) : FORMATION_RECOVER_DISTANCE;
    }

    public static float formationSeparation(obj_id leader, obj_id escort, float offsetX, float offsetZ) throws InterruptedException
    {
        obj_id coordinator = getObjIdObjVar(escort, OBJVAR_COORDINATOR);
        if (!squad_coordinator.usesGuideTrail(coordinator))
        {
            return formationGap(leader, escort, offsetX, offsetZ);
        }
        location at = getLocation(escort);
        location[] trail = squad_coordinator.recordFormationTrail(coordinator, leader);
        if (trail == null || !sameSpace(at, getLocation(leader)))
        {
            return Float.MAX_VALUE;
        }
        float gap = formationGap(leader, escort, offsetX, offsetZ);
        if (gap <= formationRecoverDistance(coordinator, offsetZ))
        {
            return gap; // Physical agreement with this slot outranks an ambiguous projection.
        }
        // Column precedent: positive phase lag or cross-track error, not distance
        // to a rigid ideal point. Being ahead on an inside bend is not separation.
        float back = squad_coordinator.trailProjection(trail, at, -offsetZ, offsetX);
        location onRail = squad_coordinator.trailSlot(trail, back, offsetX);
        return onRail == null ? gap : Math.min(gap, Math.max(Math.max(0, back + offsetZ), groundFormationDistance(at, onRail)));
    }

    public static void steerGuideTrail(obj_id actor, obj_id coordinator, obj_id leader, float side, float rear) throws InterruptedException
    {
        if (!guideEscortActive(actor, coordinator, leader))
        {
            clearEscortRecovery(actor);
            return;
        }
        float[] refreshDistance = new float[1];
        location target = squad_coordinator.guideTrailGoal(coordinator, leader, actor, -rear, side, refreshDistance);
        location at = getLocation(actor);
        if (recoverGuideEscort(actor, coordinator, leader, side, rear, target))
        {
            return;
        }
        if (target == null || utils.getIntScriptVar(coordinator, squad_coordinator.SCRIPTVAR_FORMATION_HOLD_TOKEN) > 0
                && sameSpace(at, target) && groundFormationDistance(at, target) < 0.25f)
        {
            if (aiGetMovementState(actor) != MOVEMENT_IDLE)
            {
                stop(actor);
            }
            utils.removeScriptVar(actor, SCRIPTVAR_GUIDE_GOAL);
            return;
        }
        float lag = formationSeparation(leader, actor, side, rear);
        setCatchupPace(actor, lag > (utils.hasScriptVar(actor, SCRIPTVAR_CATCHUP_RUN)
                ? CATCHUP_WALK_DISTANCE : CATCHUP_RUN_DISTANCE));
        location previous = utils.getLocationScriptVar(actor, SCRIPTVAR_GUIDE_GOAL);
        boolean held = utils.getIntScriptVar(coordinator, squad_coordinator.SCRIPTVAR_FORMATION_HOLD_TOKEN) > 0;
        if (previous == null || aiGetMovementState(actor) != MOVEMENT_MOVE
                || (held || !sameSpace(at, previous)
                    || groundFormationDistance(at, previous) > Math.max(squad_coordinator.GUIDE_LOOK_AHEAD * 1.2f + 0.1f,
                            groundFormationDistance(at, target) + 0.5f)
                    || groundFormationDistance(at, previous) <= refreshDistance[0])
                    && groundFormationDistance(previous, target) >= 0.25f)
        {
            if (hasSuspendedMovement(actor))
            {
                resumeMovement(actor);
            }
            pathTo(actor, target);
            utils.setScriptVar(actor, SCRIPTVAR_GUIDE_GOAL, new location(target));
        }
    }

    // Applied on every check: combat and other owners may change the native
    // walk/run flag, so the scriptvar is hysteresis memory, not the truth.
    public static void setCatchupPace(obj_id actor, boolean run) throws InterruptedException
    {
        if (run)
        {
            setMovementRun(actor);
            utils.setScriptVar(actor, SCRIPTVAR_CATCHUP_RUN, 1);
        }
        else
        {
            setMovementWalk(actor);
            utils.removeScriptVar(actor, SCRIPTVAR_CATCHUP_RUN);
        }
    }

    public static boolean guideEscortActive(obj_id actor, obj_id coordinator, obj_id leader) throws InterruptedException
    {
        if (!managed(actor) || !squad_coordinator.usesGuideTrail(coordinator) || !isIdValid(leader) || !exists(leader)
                || isDead(actor) || isDead(leader) || ai_lib.isIncapacitated(actor) || ai_lib.isIncapacitated(leader)
                || ai_lib.isInCombat(actor) || ai_lib.isInCombat(leader) || aiIsTethered(actor) || aiIsTethered(leader))
        {
            return false;
        }
        int role = getIntObjVar(actor, OBJVAR_ROLE), generation = getIntObjVar(coordinator, squad_coordinator.OBJVAR_GENERATION);
        int state = getIntObjVar(coordinator, squad_coordinator.OBJVAR_STATE);
        obj_id[] current = getObjIdArrayObjVar(coordinator, squad_coordinator.OBJVAR_MEMBERS);
        return (state == squad_state.DEPARTING || state == squad_state.PATROLLING)
                && !getBooleanObjVar(coordinator, squad_coordinator.OBJVAR_CASUALTY)
                && getIntObjVar(coordinator, squad_coordinator.OBJVAR_COMBAT_MASK) == 0
                && getIntObjVar(coordinator, squad_coordinator.OBJVAR_RECOVERY_MASK) == 0
                && generation > 0 && getIntObjVar(actor, OBJVAR_GENERATION) == generation
                && getIntObjVar(actor, OBJVAR_PERMISSION) == generation
                && getIntObjVar(actor, OBJVAR_EPOCH) == getIntObjVar(coordinator, squad_coordinator.OBJVAR_EPOCH)
                && current != null && role > 0 && role < current.length && current[role] == actor && current[0] == leader
                && getObjIdObjVar(actor, OBJVAR_COORDINATOR) == coordinator
                && sameSpace(getLocation(actor), getLocation(leader));
    }

    public static void escortRecoveryEvent(obj_id actor, obj_id coordinator, String event, String stage, String reason, location target) throws InterruptedException
    {
        int role = getIntObjVar(actor, OBJVAR_ROLE);
        location offset = squad_coordinator.formationOffset(coordinator, role);
        obj_id[] roster = getObjIdArrayObjVar(coordinator, squad_coordinator.OBJVAR_MEMBERS);
        float separation = roster != null && roster.length > 0
                ? formationSeparation(roster[0], actor, offset.x, offset.z) : Float.MAX_VALUE;
        squad_monitor.event(coordinator, event, "role=" + getIntObjVar(actor, OBJVAR_ROLE)
                + " stage=" + stage + " reason=" + reason + " " + squad_monitor.where("actor", actor)
                + " separation=" + squad_monitor.tenth(separation)
                + " tolerance=" + formationRecoverDistance(coordinator, offset.z)
                + " targetX=" + (target == null ? "none" : squad_monitor.tenth(target.x))
                + " targetY=" + (target == null ? "none" : squad_monitor.tenth(target.y))
                + " targetZ=" + (target == null ? "none" : squad_monitor.tenth(target.z)));
    }

    public static void clearEscortRecovery(obj_id actor) throws InterruptedException
    {
        utils.removeScriptVar(actor, ESCORT_RECOVERY);
        utils.removeScriptVar(actor, ESCORT_PATH_FAILED);
    }

    public static boolean recoverGuideEscort(obj_id actor, obj_id coordinator, obj_id leader, float side, float rear, location trailGoal) throws InterruptedException
    {
        if (getIntObjVar(coordinator, squad_coordinator.OBJVAR_STATE) != squad_state.PATROLLING)
        {
            clearEscortRecovery(actor);
            return false;
        }
        location ideal = squad_coordinator.guideTrailSlot(coordinator, leader, -rear, side);
        if (ideal == null)
        {
            clearEscortRecovery(actor);
            return false;
        }
        int now = getGameTime();
        String stamp = leader + ":" + getIntObjVar(actor, OBJVAR_EPOCH) + ":" + getIntObjVar(actor, OBJVAR_GENERATION);
        dictionary recovery = utils.getDictionaryScriptVar(actor, ESCORT_RECOVERY);
        if (recovery == null || !stamp.equals(recovery.getString("stamp")))
        {
            recovery = new dictionary();
            recovery.put("stamp", stamp);
            recovery.put("best", formationSeparation(leader, actor, side, rear));
            recovery.put("progressAt", now);
        }
        // Match the hold's actual slot/trail-position error, including its
        // ahead-on-rail rule. Raw ideal-slot distance can disagree on a bend.
        float gap = formationSeparation(leader, actor, side, rear);
        int stage = recovery.getInt("stage");
        boolean newStage = false;
        boolean stockObstacleSite = hasObjVar(coordinator, "npcMountPatrol.site")
                && getIntObjVar(coordinator, "npcMountPatrol.stockObstacles") == 1;
        boolean stockObstacleFailure = stockObstacleSite && utils.hasScriptVar(actor, ESCORT_PATH_FAILED)
                && aiGetMovementState(actor) == MOVEMENT_IDLE;
        if (gap <= formationRecoverDistance(coordinator, rear) && !stockObstacleFailure)
        {
            if (stage > 0)
            {
                escortRecoveryEvent(actor, coordinator, "escortRecover", "joined", "inSlot", ideal);
            }
            clearEscortRecovery(actor);
            return false;
        }
        if (gap < recovery.getFloat("best") - 0.5f)
        {
            recovery.put("best", gap);
            recovery.put("progressAt", now);
        }
        // Native callbacks have no epoch/target token: consume only on a later
        // check, outside endBehavior, and only when physically idle or stagnant.
        boolean failed = utils.hasScriptVar(actor, ESCORT_PATH_FAILED)
                && (aiGetMovementState(actor) == MOVEMENT_IDLE || now - recovery.getInt("progressAt") >= 6);
        utils.removeScriptVar(actor, ESCORT_PATH_FAILED);
        boolean held = utils.getIntScriptVar(coordinator, squad_coordinator.SCRIPTVAR_FORMATION_HOLD_TOKEN) > 0;
        if (stage == 0 && (gap >= Math.max(20.0f, 2 * formationAlertDistance(coordinator, rear))
                || failed || (held || gap > formationAlertDistance(coordinator, rear))
                    && now - recovery.getInt("progressAt") >= 6))
        {
            stage = 1;
            recovery.put("stage", stage);
            recovery.put("since", now);
            recovery.put("stageSince", now);
            recovery.put("lastOrder", now - 3);
            // Cruise stagnation triggered this attempt; it must not also spend
            // the trail attempt's progress budget in this same check.
            recovery.put("best", gap);
            recovery.put("progressAt", now);
            newStage = true;
            escortRecoveryEvent(actor, coordinator, "escortRecover", "trail", failed ? "pathNotFound" : "separated", trailGoal);
            failed = false; // The fresh trail attempt owns the next failure.
        }
        if (stage == 0)
        {
            utils.setScriptVar(actor, ESCORT_RECOVERY, recovery);
            return false;
        }
        if (stage < 3 && stockObstacleSite)
        {
            // pathTo validates/builds a new path, unlike stock follow. Repeating
            // a rejected flora/geometry target can undo all recovery progress.
            // Opted-in sites use the existing stock fallback immediately, while
            // still measuring real separation and retaining the hold timeout.
            stage = 3;
            recovery.put("stage", stage);
            recovery.put("lastOrder", now - 5);
            escortRecoveryEvent(actor, coordinator, "escortRecover", "stock", "siteStockObstacles", ideal);
        }
        if (stage == 1 && (failed || now - recovery.getInt("stageSince") >= ESCORT_TRAIL_SECONDS
                || now - recovery.getInt("progressAt") >= 6))
        {
            stage = 2;
            recovery.put("stage", stage);
            recovery.put("stageSince", now);
            recovery.put("lastOrder", now - 3);
            newStage = true;
            escortRecoveryEvent(actor, coordinator, "escortRecover", "direct", failed ? "pathNotFound" : "trailBudget", ideal);
        }
        if (stage < 3 && now - recovery.getInt("since") >= ESCORT_RECOVERY_SECONDS)
        {
            stage = 3;
            recovery.put("stage", stage);
            recovery.put("lastOrder", now - 5);
            escortRecoveryEvent(actor, coordinator, "escortLost", "stock", "recoveryExhausted", ideal);
        }
        if (stage == 3)
        {
            // Last resort only: retain the stock follow movement and its stuck
            // handling, rather than restarting its avoidance timer every second.
            if (aiGetMovementState(actor) != MOVEMENT_FOLLOW && now - recovery.getInt("lastOrder") >= 5)
            {
                location offset = new location();
                offset.x = side;
                offset.z = rear;
                setCatchupPace(actor, false);
                follow(actor, leader, offset);
                recovery.put("lastOrder", now);
                escortRecoveryEvent(actor, coordinator, "escortRecover", "stock", "boundedFallback", ideal);
            }
        }
        else
        {
            location goal = stage == 2 || trailGoal == null ? ideal : trailGoal;
            location previous = recovery.getLocation("target");
            location at = getLocation(actor);
            boolean stagnant = now - recovery.getInt("progressAt") >= 3
                    && now - recovery.getInt("lastOrder") >= 3;
            if (previous == null || newStage || failed || stagnant
                    || aiGetMovementState(actor) != MOVEMENT_MOVE && now - recovery.getInt("lastOrder") >= 3
                    || groundFormationDistance(previous, goal) >= 0.25f
                        && (!sameSpace(at, previous)
                            || groundFormationDistance(at, previous) <= squad_coordinator.GUIDE_LOOK_AHEAD
                            || groundFormationDistance(at, previous) > Math.max(squad_coordinator.GUIDE_LOOK_AHEAD * 1.2f + 0.1f,
                                    groundFormationDistance(at, goal) + 0.5f)))
            {
                // Keep healthy native paths, as in cruise. Only a stagnant
                // retry needs a stop to reset avoidance before its default 10s
                // warp. Moving targets alone must not stop the walker.
                if (stagnant)
                {
                    stop(actor);
                }
                setCatchupPace(actor, true); // A lost escort hurries back.
                pathTo(actor, goal);
                recovery.put("target", new location(goal));
                recovery.put("lastOrder", now);
            }
        }
        utils.setScriptVar(actor, ESCORT_RECOVERY, recovery);
        return true;
    }

    public static float groundFormationDistance(location first, location second)
    {
        float dx = first.x - second.x;
        float dz = first.z - second.z;
        return (float)Math.sqrt(dx * dx + dz * dz);
    }

    public static location formationSlot(obj_id leader, float offsetX, float offsetZ) throws InterruptedException
    {
        location origin = getLocation(leader);
        if (origin == null)
        {
            return null;
        }
        double radians = Math.toRadians(getYaw(leader));
        float cosine = (float)StrictMath.cos(radians);
        float sine = (float)StrictMath.sin(radians);
        location slot = new location(origin);
        slot.x += cosine * offsetX + sine * offsetZ;
        slot.z += -sine * offsetX + cosine * offsetZ;
        return slot;
    }

    public static boolean sameSpace(location first, location second)
    {
        return first != null && second != null && first.area.equals(second.area) && first.cell == second.cell;
    }

    public static boolean escortsWithinFormation(obj_id coordinator, obj_id leader) throws InterruptedException
    {
        if (!isIdValid(coordinator) || !exists(coordinator) || !isIdValid(leader) || !exists(leader))
        {
            return false;
        }
        obj_id[] current = getObjIdArrayObjVar(coordinator, squad_coordinator.OBJVAR_MEMBERS);
        if (current == null || current.length != squad_coordinator.memberCount(coordinator) || current[squad_state.ROLE_LEADER] != leader)
        {
            return false;
        }
        if (squad_binding.soloProfile(coordinator))
        {
            return true;
        }
        for (int role = 1; role < current.length; role++)
        {
            if (hasObjVar(coordinator, "npcMountPatrol.site") && !squad_binding.siteRolePresent(coordinator, role))
            {
                continue; // Missing site escort slots are not formation blockers.
            }
            obj_id escort = current[role];
            if (!isIdValid(escort) || !exists(escort) || isDead(escort) || ai_lib.isIncapacitated(escort)
                    || !managed(escort) || ai_lib.isInCombat(escort) || aiIsTethered(escort)
                    || getObjIdObjVar(escort, OBJVAR_COORDINATOR) != coordinator || getIntObjVar(escort, OBJVAR_ROLE) != role
                    || getIntObjVar(escort, OBJVAR_EPOCH) != getIntObjVar(coordinator, squad_coordinator.OBJVAR_EPOCH)
                    || getIntObjVar(escort, OBJVAR_GENERATION) != getIntObjVar(coordinator, squad_coordinator.OBJVAR_GENERATION))
            {
                return false;
            }
            location offset = squad_coordinator.formationOffset(coordinator, role);
            if (utils.getIntScriptVar(escort, SCRIPTVAR_SECTION_REVISION)
                    != utils.getIntScriptVar(coordinator, squad_coordinator.SCRIPTVAR_SECTION_REVISION)
                    || getFloatObjVar(escort, OBJVAR_FOLLOW_X) != offset.x
                    || getFloatObjVar(escort, OBJVAR_FOLLOW_Z) != offset.z)
            {
                return false;
            }
            if (formationSeparation(leader, escort, offset.x, offset.z) > formationRecoverDistance(coordinator, offset.z))
            {
                return false;
            }
        }
        return true;
    }

    public void notifyFormationCoordinator(obj_id actor, String event, int sequence, int episode, int holdToken) throws InterruptedException
    {
        if (!isIdValid(actor) || !hasObjVar(actor, OBJVAR_COORDINATOR))
        {
            return;
        }
        obj_id coordinator = getObjIdObjVar(actor, OBJVAR_COORDINATOR);
        if (!isIdValid(coordinator))
        {
            return;
        }
        dictionary notice = new dictionary();
        notice.put("actor", actor);
        notice.put("event", event);
        notice.put("role", getIntObjVar(actor, OBJVAR_ROLE));
        notice.put("epoch", getIntObjVar(actor, OBJVAR_EPOCH));
        notice.put("generation", getIntObjVar(actor, OBJVAR_GENERATION));
        notice.put("sequence", sequence);
        notice.put("episode", episode);
        notice.put("formationHoldToken", holdToken);
        notice.put("sectionRevision", getIntObjVar(actor, OBJVAR_ROLE) == squad_state.ROLE_LEADER
                ? utils.getIntScriptVar(coordinator, squad_coordinator.SCRIPTVAR_SECTION_REVISION)
                : utils.getIntScriptVar(actor, SCRIPTVAR_SECTION_REVISION));
        messageTo(coordinator, "squadEvent", notice, 0.0f, false);
    }

    public void stopFormationChecks(obj_id actor) throws InterruptedException
    {
        clearEscortRecovery(actor);
        utils.removeScriptVar(actor, SCRIPTVAR_GUIDE_GOAL);
        utils.removeScriptVar(actor, squad_coordinator.GUIDE_HOLD_BACK);
        utils.removeScriptVar(actor, squad_coordinator.GUIDE_HOLD_HEAD);
        utils.removeScriptVar(actor, squad_coordinator.GUIDE_HOLD_STAMP);
        utils.removeScriptVar(actor, SCRIPTVAR_FORMATION_ACTIVE_SEQUENCE);
        utils.removeScriptVar(actor, SCRIPTVAR_FORMATION_EPOCH);
        utils.removeScriptVar(actor, SCRIPTVAR_FORMATION_GENERATION);
        utils.removeScriptVar(actor, SCRIPTVAR_FORMATION_LEADER);
        utils.removeScriptVar(actor, SCRIPTVAR_FORMATION_FAR_SINCE);
        utils.removeScriptVar(actor, SCRIPTVAR_FORMATION_ALERTED);
        utils.removeScriptVar(actor, SCRIPTVAR_FORMATION_IN_SLOT);
    }

    public void commandFailure(obj_id actor, String stage) throws InterruptedException
    {
        setObjVar(actor, OBJVAR_FAILURE, stage);
        patrolDiagnostic(actor, stage);
        notifyCoordinator(actor, "commandFailed");
    }

    // Event-driven evidence only. Authored nearest/next are NOT the inaccessible native
    // patrol cursor. Never replace a lost native patrol or guess a restart index here.
    public void patrolDiagnostic(obj_id actor, String reason) throws InterruptedException
    {
        if (!managed(actor) || getIntObjVar(actor, OBJVAR_ROLE) != squad_state.ROLE_LEADER)
        {
            return;
        }
        obj_id coordinator = getObjIdObjVar(actor, OBJVAR_COORDINATOR);
        location at = getLocation(actor);
        if (!isIdValid(coordinator) || !exists(coordinator) || at == null)
        {
            return;
        }
        String detail = "actor=" + actor + " reason=" + reason + " movement=" + aiGetMovementState(actor)
                + " suspended=" + (hasSuspendedMovement(actor) ? 1 : 0)
                + " patrolEpoch=" + getIntObjVar(actor, OBJVAR_PATROL_EPOCH)
                + " x=" + squad_monitor.tenth(at.x) + " y=" + squad_monitor.tenth(at.y)
                + " z=" + squad_monitor.tenth(at.z) + " groundY=" + squad_monitor.tenth(getHeightAtLocation(at.x, at.z));
        location[] route = utils.getLocationArrayScriptVar(coordinator, squad_coordinator.SCRIPTVAR_ROUTE);
        int nearest = nearestPatrolPoint(actor, route);
        float distance = nearest < 0 ? Float.MAX_VALUE : groundFormationDistance(at, route[nearest]);
        if (nearest >= 0)
        {
            int next = (nearest + 1) % route.length;
            detail += " nearestAuthored=" + (nearest + 1) + " distanceXZ=" + squad_monitor.tenth(distance)
                    + " nearestY=" + squad_monitor.tenth(route[nearest].y)
                    + " nextAuthored=" + (next + 1) + " nextX=" + squad_monitor.tenth(route[next].x)
                    + " nextY=" + squad_monitor.tenth(route[next].y) + " nextZ=" + squad_monitor.tenth(route[next].z)
                    + " nextGroundY=" + squad_monitor.tenth(getHeightAtLocation(route[next].x, route[next].z));
        }
        squad_monitor.event(coordinator, "patrolDiagnostic", detail);
    }

    public int OnMovePathComplete(obj_id self) throws InterruptedException
    {
        if (mounted_sandtrooper.scoutRecoveryActive(self))
        {
            return SCRIPT_CONTINUE;
        }
        if (!currentMoveCommand(self))
        {
            return SCRIPT_CONTINUE;
        }
        String kind = utils.getStringScriptVar(self, SCRIPTVAR_MOVE_KIND);
        location target = utils.getLocationScriptVar(self, SCRIPTVAR_MOVE_TARGET);
        if (target == null || getDistance(self, target) > 1.5f)
        {
            if ("depart".equals(kind))
            {
                patrolDiagnostic(self, "departCompletionNotAtTarget");
            }
            // Native path callbacks carry no squad token.  Keep the current
            // command intact when a completion cannot be reconciled physically.
            return SCRIPT_CONTINUE;
        }
        clearMoveCommand(self);
        removeObjVar(self, OBJVAR_PERMISSION);
        notifyCoordinator(self, "depart".equals(kind) ? "departed" : "assemblyArrived");
        return SCRIPT_CONTINUE;
    }

    public int OnMovePathNotFound(obj_id self) throws InterruptedException
    {
        if (mounted_sandtrooper.scoutRecoveryActive(self))
        {
            // These native callbacks have no episode token. Let the heartbeat
            // reconcile position/idle state and enforce the bounded return.
            return SCRIPT_CONTINUE;
        }
        obj_id coordinator = getObjIdObjVar(self, OBJVAR_COORDINATOR);
        obj_id leader = getObjIdObjVar(self, OBJVAR_FOLLOW_TARGET);
        if (guideEscortActive(self, coordinator, leader)
                && utils.hasScriptVar(self, SCRIPTVAR_FORMATION_ACTIVE_SEQUENCE))
        {
            utils.setScriptVar(self, ESCORT_PATH_FAILED, 1);
            if (hasObjVar(coordinator, "npcMountPatrol.site")
                    && getIntObjVar(coordinator, "npcMountPatrol.stockObstacles") == 1)
            {
                // ai.ai's lower-priority callback warps calm actors home.
                // Keep this failed escort in place; its versioned check owns
                // recovery after native endBehavior, not during this callback.
                return SCRIPT_OVERRIDE;
            }
            return SCRIPT_CONTINUE; // The bounded formation chain owns the retry.
        }
        patrolDiagnostic(self, "pathNotFound");
        if (currentMoveCommand(self))
        {
            String kind = utils.getStringScriptVar(self, SCRIPTVAR_MOVE_KIND);
            clearMoveCommand(self);
            removeObjVar(self, OBJVAR_PERMISSION);
            commandFailure(self, kind + "PathNotFound");
        }
        else if (currentPatrolBinding(self, getIntObjVar(self, OBJVAR_EPOCH), getIntObjVar(self, OBJVAR_GENERATION)))
        {
            // Native failure is reported before endBehavior; defer through the normal
            // tokened coordinator command instead of replacing native movement inline.
            utils.setScriptVar(self, SCRIPTVAR_PATROL_RETRY_PENDING, 1);
            notifyCoordinator(self, "calmReady");
        }
        return SCRIPT_CONTINUE;
    }

    public int OnMoveMoving(obj_id self) throws InterruptedException
    {
        if (currentMoveCommand(self) && "depart".equals(utils.getStringScriptVar(self, SCRIPTVAR_MOVE_KIND)))
        {
            patrolDiagnostic(self, "departMoving");
        }
        return SCRIPT_CONTINUE;
    }

    public boolean moveCommandMatches(obj_id actor, String kind, int epoch, int generation, location target) throws InterruptedException
    {
        if (!utils.hasScriptVar(actor, SCRIPTVAR_MOVE_KIND)
                || !kind.equals(utils.getStringScriptVar(actor, SCRIPTVAR_MOVE_KIND))
                || utils.getIntScriptVar(actor, SCRIPTVAR_MOVE_EPOCH) != epoch
                || utils.getIntScriptVar(actor, SCRIPTVAR_MOVE_GENERATION) != generation)
        {
            return false;
        }
        location oldTarget = utils.getLocationScriptVar(actor, SCRIPTVAR_MOVE_TARGET);
        return oldTarget != null && target.area.equals(oldTarget.area) && target.cell == oldTarget.cell
                && getDistance(target, oldTarget) <= 0.1f;
    }

    public boolean currentMoveCommand(obj_id actor) throws InterruptedException
    {
        return utils.hasScriptVar(actor, SCRIPTVAR_MOVE_KIND)
                && utils.getIntScriptVar(actor, SCRIPTVAR_MOVE_EPOCH) == getIntObjVar(actor, OBJVAR_EPOCH)
                && utils.getIntScriptVar(actor, SCRIPTVAR_MOVE_GENERATION) == getIntObjVar(actor, OBJVAR_GENERATION);
    }

    public void clearMoveCommand(obj_id actor) throws InterruptedException
    {
        utils.removeScriptVar(actor, SCRIPTVAR_MOVE_KIND);
        utils.removeScriptVar(actor, SCRIPTVAR_MOVE_EPOCH);
        utils.removeScriptVar(actor, SCRIPTVAR_MOVE_GENERATION);
        utils.removeScriptVar(actor, SCRIPTVAR_MOVE_TARGET);
    }

    // ai.ai's calm callback can stop a sentinel or replace a direct native
    // follow.  Notify once per genuine calm transition; the coordinator restores
    // only movement appropriate to its current state.
    public int resumeDefaultCalmBehavior(obj_id self, dictionary params) throws InterruptedException
    {
        mounted_sandtrooper.scoutCalm(self);
        if (mounted_sandtrooper.scoutRecoveryActive(self))
        {
            return SCRIPT_CONTINUE;
        }
        if (guideEscortActive(self, getObjIdObjVar(self, OBJVAR_COORDINATOR), getObjIdObjVar(self, OBJVAR_FOLLOW_TARGET))
                && utils.hasScriptVar(self, SCRIPTVAR_FORMATION_ACTIVE_SEQUENCE))
        {
            return SCRIPT_CONTINUE; // Do not turn every failed path into a calmReady/repath storm.
        }
        if (getIntObjVar(self, OBJVAR_PATROL_EPOCH) > 0)
        {
            patrolDiagnostic(self, "calmCallback");
        }
        signal(self, "calmReady");
        return SCRIPT_CONTINUE;
    }

    public int OnEnteredCombat(obj_id self) throws InterruptedException
    {
        signal(self, "combatEntered");
        return SCRIPT_CONTINUE;
    }

    public int OnExitedCombat(obj_id self) throws InterruptedException
    {
        signal(self, "combatExited");
        return SCRIPT_CONTINUE;
    }

    public int OnAiTetherComplete(obj_id self) throws InterruptedException
    {
        mounted_sandtrooper.scoutCalm(self);
        signal(self, "tetherComplete");
        return SCRIPT_CONTINUE;
    }

    public int OnIncapacitated(obj_id self, obj_id killer) throws InterruptedException
    {
        notifyCoordinator(self, "memberLost");
        return SCRIPT_CONTINUE;
    }

    public int OnDeath(obj_id self, obj_id killer, obj_id corpseId) throws InterruptedException
    {
        notifyCoordinator(self, "memberLost");
        return SCRIPT_CONTINUE;
    }

    public int OnDestroy(obj_id self) throws InterruptedException
    {
        notifyCoordinator(self, "memberLost");
        return SCRIPT_CONTINUE;
    }

    public int OnUnloadedFromMemory(obj_id self) throws InterruptedException
    {
        clearPatrolRetry(self);
        clearSoloPatrolHint(self);
        notifyCoordinator(self, "unloaded");
        utils.removeScriptVar(self, SCRIPTVAR_ACK);
        stopFormationChecks(self);
        utils.removeScriptVar(self, SCRIPTVAR_SECTION_REVISION);
        clearFormationHold(self);
        clearMoveCommand(self);
        removeObjVar(self, OBJVAR_PERMISSION);
        return SCRIPT_CONTINUE;
    }
}
