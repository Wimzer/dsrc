package script.systems.npc_mount;

import script.*;
import script.library.ai_lib;
import script.library.utils;

// Actor-local adapter only.  It validates real spawn provenance, registers with
// the egg-hosted coordinator, and is the squad's sole patrol/follow/path command
// recipient.  It does not replace ai.creature_combat or own actor spawning.
public class squad_member extends script.base_script
{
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
    // Four-escort stock-follow squads (user, 2026-12-08): like Restuss squads, the
    // leader keeps walking while native follow closes turn swing; it only waits
    // for an escort that is genuinely stranded, then resumes once it is close.
    public static final float FOLLOW_SQUAD_ALERT_DISTANCE = 12.0f;
    public static final float FOLLOW_SQUAD_RECOVER_DISTANCE = 4.0f;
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
                && squad_binding.siteMember(actor)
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
        if (eligible(self) && managed(self))
        {
            squad_binding.refreshAgroLinks(getObjIdObjVar(self, OBJVAR_COORDINATOR));
            squad_monitor.prepareMember(self);
            squad_monitor.applyPatrolView(self);
            startHandshake(self);
        }
    }

    public boolean eligible(obj_id actor) throws InterruptedException
    {
        return isIdValid(actor) && exists(actor) && !isPlayer(actor) && !isDead(actor)
                && !ai_lib.isIncapacitated(actor);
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
            utils.removeScriptVar(self, SCRIPTVAR_PATROL_RETRY_PENDING);
            removeObjVar(self, OBJVAR_PERMISSION);
            stopFormationChecks(self);
            clearFormationHold(self);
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
        setMovementWalk(actor);
    }

    public static int nearestPatrolPoint(obj_id actor, location[] route) throws InterruptedException
    {
        location at = getLocation(actor);
        if (at == null || route == null || route.length == 0)
        {
            return -1;
        }
        int nearest = -1;
        float bestDistance = Float.MAX_VALUE;
        for (int index = 0; index < route.length; index++)
        {
            if (!sameSpace(at, route[index]))
            {
                continue;
            }
            float distance = groundFormationDistance(at, route[index]);
            if (distance < bestDistance)
            {
                nearest = index;
                bestDistance = distance;
            }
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
        setMovementWalk(actor);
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
        float offsetX = getFloatObjVar(self, OBJVAR_FOLLOW_X);
        float offsetZ = getFloatObjVar(self, OBJVAR_FOLLOW_Z);
        obj_id coordinator = getObjIdObjVar(self, OBJVAR_COORDINATOR);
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

    // How far an escort is from where it should be; the coordinator and the escort's own
    // check both use this. Ground formation error is horizontal: a slope must not make
    // an escort at its X/Z slot wait forever to reach the leader's different height.
    public static float formationGap(obj_id leader, obj_id escort, float offsetX, float offsetZ) throws InterruptedException
    {
        location position = getLocation(escort);
        location desired = formationSlot(leader, offsetX, offsetZ);
        return sameSpace(position, desired) ? groundFormationDistance(position, desired) : Float.MAX_VALUE;
    }

    public static float formationAlertDistance(obj_id coordinator, float offsetZ) throws InterruptedException
    {
        return squad_coordinator.memberCount(coordinator) > 3 ? FOLLOW_SQUAD_ALERT_DISTANCE : FORMATION_ALERT_DISTANCE;
    }

    public static float formationRecoverDistance(obj_id coordinator, float offsetZ) throws InterruptedException
    {
        return squad_coordinator.memberCount(coordinator) > 3 ? FOLLOW_SQUAD_RECOVER_DISTANCE : FORMATION_RECOVER_DISTANCE;
    }

    public static float formationSeparation(obj_id leader, obj_id escort, float offsetX, float offsetZ) throws InterruptedException
    {
        return formationGap(leader, escort, offsetX, offsetZ);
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
        if (eligible(self) && managed(self))
        {
            // Stock damage handling already triggers these links. Also cover
            // acquisition/retaliation before a hit, without broad guard assist.
            squad_binding.refreshAgroLinks(getObjIdObjVar(self, OBJVAR_COORDINATOR));
            obj_id target = getHateTarget(self);
            if (isIdValid(target) && exists(target) && !isDead(target) && pvpCanAttack(self, target))
            {
                ai_lib.triggerAgroLinks(self, target);
            }
        }
        return SCRIPT_CONTINUE;
    }

    public int OnExitedCombat(obj_id self) throws InterruptedException
    {
        signal(self, "combatExited");
        return SCRIPT_CONTINUE;
    }

    public int OnAiTetherComplete(obj_id self) throws InterruptedException
    {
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
