package script.systems.npc_mount;

import script.*;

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

    public squad_binding()
    {
    }

}
