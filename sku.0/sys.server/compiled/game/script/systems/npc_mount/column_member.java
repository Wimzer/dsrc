package script.systems.npc_mount;

import script.*;
import script.library.ai_lib;
import script.library.utils;

// Actor-local callbacks only. No periodic member message chain. The persistent
// column egg owns composition, casualties, movement orders and whole-force respawn.
public class column_member extends script.base_script
{
    public static final String PREFIX = "npcMountColumn.";
    public static final String OWNER = PREFIX + "owner";
    public static final String GENERATION = PREFIX + "generation";
    public static final String INDEX = PREFIX + "index";
    public static final String BASE_PERCENT = PREFIX + "basePercent";
    public static final String WRITTEN_PERCENT = PREFIX + "writtenPercent";
    public static final String EVENT = "columnEvent";
    public static final String GOAL = PREFIX + "worldGoal";

    public column_member()
    {
    }

    public static boolean managed(obj_id actor) throws InterruptedException
    {
        return isIdValid(actor) && exists(actor) && !isPlayer(actor) && hasObjVar(actor, OWNER)
                && hasObjVar(actor, GENERATION) && hasObjVar(actor, INDEX);
    }

    public static void signal(obj_id actor, String event) throws InterruptedException
    {
        if (!managed(actor))
        {
            return;
        }
        dictionary p = new dictionary();
        p.put("actor", actor);
        p.put("index", getIntObjVar(actor, INDEX));
        p.put("generation", getIntObjVar(actor, GENERATION));
        p.put("event", event);
        messageTo(getObjIdObjVar(actor, OWNER), EVENT, p, 0.0f, false);
    }

    public static void restorePace(obj_id actor) throws InterruptedException
    {
        if (hasObjVar(actor, BASE_PERCENT))
        {
            if (Math.abs(getMovementPercent(actor) - getFloatObjVar(actor, WRITTEN_PERCENT)) < 0.0001f)
            {
                setMovementPercent(actor, getFloatObjVar(actor, BASE_PERCENT));
            }
            removeObjVar(actor, BASE_PERCENT);
            removeObjVar(actor, WRITTEN_PERCENT);
        }
    }

    public static float uncappedWalk(obj_id actor) throws InterruptedException
    {
        float speed = getWalkSpeed(actor), percent = getMovementPercent(actor);
        if (percent > 0 && hasObjVar(actor, BASE_PERCENT)
                && hasObjVar(actor, WRITTEN_PERCENT)
                && Math.abs(percent - getFloatObjVar(actor, WRITTEN_PERCENT)) < 0.0001f)
        {
            speed *= getFloatObjVar(actor, BASE_PERCENT) / percent;
        }
        return speed;
    }

    public int OnAttach(obj_id self) throws InterruptedException
    {
        if (managed(self))
        {
            squad_monitor.applyPatrolView(self);
        }
        return SCRIPT_CONTINUE;
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        // The coordinator reconciles its persisted roster on its existing tick.
        restorePace(self);
        setHibernationDelay(self, squad_monitor.HIBERNATION_DELAY);
        if (managed(self))
        {
            squad_monitor.applyPatrolView(self);
        }
        signal(self, "initialized");
        return SCRIPT_CONTINUE;
    }

    public int OnEnteredCombat(obj_id self) throws InterruptedException
    {
        restorePace(self);
        signal(self, "combatEntered");
        return SCRIPT_CONTINUE;
    }

    public int OnExitedCombat(obj_id self) throws InterruptedException
    {
        // Stock creature_combat still owns tethering and normal combat cleanup.
        signal(self, "combatExited");
        return SCRIPT_CONTINUE;
    }

    public int OnAiTetherComplete(obj_id self) throws InterruptedException
    {
        signal(self, "calm");
        return SCRIPT_CONTINUE;
    }

    public int resumeDefaultCalmBehavior(obj_id self, dictionary p) throws InterruptedException
    {
        signal(self, "calm");
        return SCRIPT_CONTINUE;
    }

    public int OnIncapacitated(obj_id self, obj_id killer) throws InterruptedException
    {
        signal(self, "died");
        return SCRIPT_CONTINUE;
    }

    public int OnDeath(obj_id self, obj_id killer, obj_id corpse) throws InterruptedException
    {
        signal(self, "died");
        return SCRIPT_CONTINUE;
    }

    public int OnDestroy(obj_id self) throws InterruptedException
    {
        signal(self, "died");
        return SCRIPT_CONTINUE;
    }

    public int OnMovePathNotFound(obj_id self) throws InterruptedException
    {
        utils.removeScriptVar(self, GOAL);
        signal(self, "pathFailed");
        return SCRIPT_CONTINUE;
    }

    public int columnOrder(obj_id self, dictionary p) throws InterruptedException
    {
        if (p == null || !managed(self) || p.getObjId("owner") != getObjIdObjVar(self, OWNER)
                || p.getInt("generation") != getIntObjVar(self, GENERATION))
        {
            return SCRIPT_CONTINUE;
        }
        obj_id owner = getObjIdObjVar(self, OWNER);
        int index = getIntObjVar(self, INDEX);
        if (!exists(owner))
        {
            return SCRIPT_CONTINUE;
        }
        // Scalar owner/generation/epoch checks, not a roster read per member.
        if (p.getInt("generation") != getIntObjVar(owner, column_coordinator.GENERATION)
                || p.getInt("epoch") != getIntObjVar(owner, column_coordinator.EPOCH)
                || getIntObjVar(owner, column_coordinator.STATE) != column_coordinator.MARCHING
                || index < 0 || index >= column_coordinator.COUNT
                || (getIntObjVar(owner, column_coordinator.DEAD) & (1 << index)) != 0
                || isDead(self) || ai_lib.isIncapacitated(self) || ai_lib.isInCombat(self) || aiIsTethered(self))
        {
            return SCRIPT_CONTINUE;
        }
        if (getIntObjVar(owner, column_coordinator.GUIDE) == index)
        {
            return SCRIPT_CONTINUE;
        }
        obj_id guide = p.getObjId("guide");
        if (!managed(guide) || isDead(guide)
                || getObjIdObjVar(guide, OWNER) != owner
                || getIntObjVar(guide, GENERATION) != p.getInt("generation")
                || getIntObjVar(guide, INDEX) != getIntObjVar(owner, column_coordinator.GUIDE))
        {
            return SCRIPT_CONTINUE;
        }
        setMovementWalk(self);
        if (hasSuspendedMovement(self))
        {
            resumeMovement(self);
        }
        location target = p.getLocation("target");
        if (!squad_member.sameSpace(getLocation(self), target) || isIdValid(target.cell))
        {
            return SCRIPT_CONTINUE;
        }
        // World goals never rotate with a predecessor's heading. The coordinator
        // owns one guide trail, cumulative spacing and the single refresh cadence.
        if (p.getInt("ahead") != 0)
        {
            // Let the guide open the gap rather than turn a calm member around
            // to chase a goal which has temporarily fallen behind it.
            stop(self);
            restorePace(self);
            utils.removeScriptVar(self, GOAL);
            return SCRIPT_CONTINUE;
        }
        if (p.getInt("held") != 0 && squad_member.groundFormationDistance(getLocation(self), target) < 0.5f)
        {
            stop(self);
            utils.removeScriptVar(self, GOAL);
            return SCRIPT_CONTINUE;
        }
        column_coordinator.capWalk(self, p.getFloat("speed"));
        location last = utils.getLocationScriptVar(self, GOAL);
        if (last == null || aiGetMovementState(self) != MOVEMENT_MOVE
                || squad_member.groundFormationDistance(last, target) >= 1.0f)
        {
            pathTo(self, target);
            utils.setScriptVar(self, GOAL, new location(target));
        }
        return SCRIPT_CONTINUE;
    }
}
