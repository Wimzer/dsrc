package script.systems.npc_mount;

import script.*;

// Resolves spawner columns of the squad and encounter profile tables.  A world-placed
// squad writes fixed spawn-egg IDs in those columns.  A script-spawned test squad has
// runtime marker IDs instead, so its row holds BOUND and each object created by
// squad_test_spawner carries the real IDs in objvars before any squad script attaches.
public class squad_binding extends script.base_script
{
    public static final String BOUND = "bound";
    public static final String NONE = "none";
    public static final String PREFIX = "npcMount.binding.";
    public static final String OBJVAR_PROFILE = PREFIX + "profile";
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

    public static boolean noEscorts(String escort1, String escort2)
    {
        return NONE.equals(escort1) && NONE.equals(escort2);
    }

    public static boolean soloProfile(obj_id coordinator) throws InterruptedException
    {
        return isIdValid(coordinator) && exists(coordinator)
                && noEscorts(getStringObjVar(coordinator, squad_coordinator.OBJVAR_ESCORT_1_SPAWNER),
                getStringObjVar(coordinator, squad_coordinator.OBJVAR_ESCORT_2_SPAWNER));
    }

    public static String spawner(obj_id subject, String table, int row, String column) throws InterruptedException
    {
        String value = dataTableGetString(table, row, column);
        if (!BOUND.equals(value))
        {
            return value;
        }
        String profile = dataTableGetString(table, row, "name");
        if (!isIdValid(subject) || !exists(subject) || profile == null || profile.length() == 0
                || !hasObjVar(subject, OBJVAR_PROFILE) || !profile.equals(getStringObjVar(subject, OBJVAR_PROFILE))
                || !hasObjVar(subject, PREFIX + column))
        {
            return "";
        }
        String bound = getStringObjVar(subject, PREFIX + column);
        return bound == null ? "" : bound;
    }
}
