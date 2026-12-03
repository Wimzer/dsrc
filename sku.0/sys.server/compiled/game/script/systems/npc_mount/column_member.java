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

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        // The coordinator reconciles its persisted roster on its existing tick.
        restorePace(self);
        setHibernationDelay(self, squad_monitor.HIBERNATION_DELAY);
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
        obj_id predecessor = p.getObjId("predecessor");
        int previous = p.getInt("previous");
        if (!managed(predecessor) || isDead(predecessor)
                || getObjIdObjVar(predecessor, OWNER) != owner
                || getIntObjVar(predecessor, GENERATION) != p.getInt("generation")
                || getIntObjVar(predecessor, INDEX) != previous || previous >= index
                || (getIntObjVar(owner, column_coordinator.DEAD) & (1 << previous)) != 0)
        {
            return SCRIPT_CONTINUE;
        }
        setMovementWalk(self);
        if (hasSuspendedMovement(self))
        {
            resumeMovement(self);
        }
        // The native distance-band overload randomizes a surface distance and
        // adds collision radii. Our table specifies a centre-to-centre offset,
        // so use the precise offset overload even while history warms up.
        if (utils.getObjIdScriptVar(self, PREFIX + "predecessor") != predecessor
                || aiGetMovementState(self) != MOVEMENT_FOLLOW)
        {
            location offset = new location();
            offset.z = -p.getFloat("gap");
            if (!follow(self, predecessor, offset))
            {
                return SCRIPT_CONTINUE;
            }
            utils.setScriptVar(self, PREFIX + "predecessor", predecessor);
            utils.removeScriptVar(self, squad_member.SCRIPTVAR_TRAIL_OFFSET);
        }
        location target = p.getLocation("target");
        if (target == null)
        {
            target = squad_member.formationSlot(predecessor, 0.0f, -p.getFloat("gap"));
        }
        if (target != null)
        {
            squad_member.steerToTrail(self, predecessor, target);
        }
        return SCRIPT_CONTINUE;
    }
}
