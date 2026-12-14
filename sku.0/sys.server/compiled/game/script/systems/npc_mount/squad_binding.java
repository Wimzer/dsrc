package script.systems.npc_mount;

import script.*;
import script.library.ai_lib;
import script.library.utils;

// Validates the site controller's stable generation-owned actor slots.
public class squad_binding extends script.base_script
{
    public static final String SITE_OWNER = "npcMountPatrol.owner";
    public static final String SITE_ACTORS = "npcMountPatrol.actors";

    // Stable ownership slots survive casualties; temporary incapacity is not loss.
    public static boolean siteRolePresent(obj_id owner, int role) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(owner, SITE_ACTORS);
        return actors != null && role >= 0 && role < actors.length
                && isIdValid(actors[role]) && exists(actors[role]) && !isDead(actors[role]);
    }

    public static boolean siteMember(obj_id actor) throws InterruptedException
    {
        if (!isIdValid(actor) || !exists(actor) || isPlayer(actor) || !hasObjVar(actor, SITE_OWNER))
        {
            return false;
        }
        obj_id owner = getObjIdObjVar(actor, SITE_OWNER);
        if (!isIdValid(owner) || !exists(owner) || !hasObjVar(owner, "npcMountPatrol.site"))
        {
            return false;
        }
        obj_id[] actors = getObjIdArrayObjVar(owner, SITE_ACTORS);
        int role = getIntObjVar(actor, squad_member.OBJVAR_ROLE);
        return actors != null && actors.length == squad_coordinator.memberCount(owner)
                && hasObjVar(actor, squad_member.OBJVAR_ROLE)
                && role >= 0 && role < actors.length && actors[role] == actor
                && getObjIdObjVar(actor, squad_member.OBJVAR_COORDINATOR) == owner
                && getIntObjVar(owner, "npcMountPatrol.generation") > 0
                && getIntObjVar(actor, "npcMountPatrol.generation") == getIntObjVar(owner, "npcMountPatrol.generation");
    }

    // Explicit actor roster, not a range/social-group scan: never recruit the
    // passive mount, another patrol, or an earlier site generation.
    public static void refreshAgroLinks(obj_id owner) throws InterruptedException
    {
        clearAgroLinks(owner);
        obj_id[] actors = getObjIdArrayObjVar(owner, SITE_ACTORS);
        if (actors == null)
        {
            return;
        }
        int count = 0;
        for (obj_id actor : actors)
        {
            if (siteMember(actor) && getObjIdObjVar(actor, SITE_OWNER) == owner && !isDead(actor))
            {
                count++;
            }
        }
        if (count < 2)
        {
            return; // establishAgroLink ignores an empty array; clear it above.
        }
        for (obj_id actor : actors)
        {
            if (siteMember(actor) && getObjIdObjVar(actor, SITE_OWNER) == owner && !isDead(actor))
            {
                obj_id[] allies = new obj_id[count - 1];
                int index = 0;
                for (obj_id ally : actors)
                {
                    if (ally != actor && siteMember(ally) && getObjIdObjVar(ally, SITE_OWNER) == owner && !isDead(ally))
                    {
                        allies[index++] = ally;
                    }
                }
                ai_lib.establishAgroLink(actor, allies);
            }
        }
    }

    public static void clearAgroLinks(obj_id owner) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(owner, SITE_ACTORS);
        if (actors == null)
        {
            return;
        }
        for (obj_id actor : actors)
        {
            if (isIdValid(actor) && exists(actor) && !isPlayer(actor)
                    && getObjIdObjVar(actor, SITE_OWNER) == owner
                    && getIntObjVar(actor, "npcMountPatrol.generation") == getIntObjVar(owner, "npcMountPatrol.generation"))
            {
                // Clear corpses too: loot/corpse ownership remains stock-owned,
                // but a retired group must not keep combat links to survivors.
                utils.removeScriptVar(actor, ai_lib.ALLY_LIST);
            }
        }
    }

    public squad_binding()
    {
    }

}
