package script.systems.npc_mount;

import script.*;
import script.library.*;

// Personal attacks only. Vehicle/droid weapons and encounter movement have
// their existing owners. No profile is inferred from a creature or faction.
public class mounted_attacks extends script.base_script
{
    public static final String TABLE = "datatables/npc_mount/mounted_attack_profiles.iff";
    public static final String COMMANDS = "datatables/command/command_table_npc_mount.iff";
    public static final String PROFILE = "npcMount.attackProfile";

    public static String command(String action) throws InterruptedException
    {
        return "npcMounted_" + action;
    }

    public static int row(String name) throws InterruptedException
    {
        if (name == null || name.length() == 0 || !dataTableOpen(TABLE)
                || !dataTableHasColumn(TABLE, "profile") || !dataTableHasColumn(TABLE, "personal_attacks")
                || !dataTableHasColumn(TABLE, "specials"))
        {
            return -1;
        }
        int found = -1;
        for (int r = 0; r < dataTableGetNumRows(TABLE); r++)
        {
            if (name.equals(dataTableGetString(TABLE, r, "profile")))
            {
                if (found >= 0)
                {
                    return -1;
                }
                found = r;
            }
        }
        return found;
    }

    public static boolean valid(String name, boolean seated) throws InterruptedException
    {
        int r = row(name);
        if (r < 0)
        {
            return false;
        }
        String mode = dataTableGetString(TABLE, r, "personal_attacks");
        String list = dataTableGetString(TABLE, r, "specials");
        if ("none".equals(mode) || "shot".equals(mode))
        {
            return list == null || list.length() == 0;
        }
        if (!"specials".equals(mode) || seated || list == null || list.length() == 0 || !dataTableOpen(COMMANDS))
        {
            return false;
        }
        for (String action : list.split(","))
        {
            boolean found = false;
            for (int c = 0; c < dataTableGetNumRows(COMMANDS); c++)
            {
                if (command(action).equals(dataTableGetString(COMMANDS, c, "commandName"))
                        && command(action).equals(dataTableGetString(COMMANDS, c, "scriptHook")))
                {
                    found = true;
                }
            }
            if (!found || combat_engine.getCombatData(action) == null)
            {
                return false;
            }
        }
        return true;
    }

    public static String mode(obj_id actor) throws InterruptedException
    {
        int r = row(getStringObjVar(actor, PROFILE));
        return r < 0 ? "" : dataTableGetString(TABLE, r, "personal_attacks");
    }

    public static boolean shot(obj_id actor) throws InterruptedException
    {
        String mode = mode(actor);
        return !isPlayer(actor) && ("shot".equals(mode) || "specials".equals(mode));
    }

    public static boolean clearMountedPersonalLookAt(obj_id actor) throws InterruptedException
    {
        if (!isPlayer(actor) && isIdValid(getMountId(actor)) && "none".equals(mode(actor)))
        {
            // Native hate still aims the mount/vehicle. This is only the
            // humanoid's replicated personal combat-animation target.
            setLookAtTarget(actor, null);
            return true;
        }
        return false;
    }

    public static boolean stowPersonalWeapon(obj_id actor) throws InterruptedException
    {
        if (clearMountedPersonalLookAt(actor))
        {
            // Native unequip returns the carried weapon to inventory and makes
            // the invisible default weapon current. Keep both AI weapon records.
            aiUnEquipWeapons(actor);
            return true;
        }
        return false;
    }

    public static boolean special(obj_id actor, String action) throws InterruptedException
    {
        int r = row(getStringObjVar(actor, PROFILE));
        if (isPlayer(actor) || r < 0 || action == null
                || !"specials".equals(dataTableGetString(TABLE, r, "personal_attacks")))
        {
            return false;
        }
        for (String allowed : dataTableGetString(TABLE, r, "specials").split(","))
        {
            if (action.equals(allowed))
            {
                return true;
            }
        }
        return false;
    }

    public static void clearPending(obj_id actor) throws InterruptedException
    {
        removeObjVar(actor, "ai.combat.pendingAction");
        removeObjVar(actor, "ai.combat.pendingActionTime");
    }
}
