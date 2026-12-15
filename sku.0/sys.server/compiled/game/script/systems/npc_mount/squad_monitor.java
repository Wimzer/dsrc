package script.systems.npc_mount;

import script.*;
import script.library.utils;

// City patrol event log and the existing versioned five-second heartbeat.
public class squad_monitor extends script.base_script
{
    public static final String CHANNEL = "npc_mount_squad";
    public static final String HEARTBEAT = "squadMonitorHeartbeat";
    public static final String SCRIPTVAR_TOKEN = "npcMountSquad.monitor.token";
    public static final float HEARTBEAT_SECONDS = 5.0f;
    public static final float PATROL_VIEW_RADIUS = 384.0f;

    public static void applyPatrolView(obj_id actor) throws InterruptedException
    {
        // Seated riders publish through their mount; native re-entry resets this.
        if (isIdValid(actor) && exists(actor) && !isPlayer(actor)
                && !isIdValid(getMountId(actor)) && !isIdValid(getContainedBy(actor)))
        {
            updateNetworkTriggerVolume(actor, PATROL_VIEW_RADIUS);
        }
    }

    public static void event(obj_id coordinator, String name, String detail) throws InterruptedException
    {
        String line = "event=" + name + " squad=" + coordinator;
        if (detail != null && detail.length() > 0)
        {
            line += " " + detail;
        }
        try
        {
            LOG(CHANNEL, line);
        }
        catch (Exception ignored)
        {
            // Operational logging must not change gameplay or cleanup.
        }
    }

    public static String stateName(int state)
    {
        switch (state)
        {
            case squad_state.ASSEMBLING: return "assembling";
            case squad_state.DEPARTING: return "departing";
            case squad_state.PATROLLING: return "patrolling";
            case squad_state.COMBAT: return "combat";
            case squad_state.REGROUPING: return "regrouping";
            default: return "unknown" + state;
        }
    }

    public static float tenth(float value)
    {
        return Math.round(value * 10.0f) / 10.0f;
    }

    public static String where(String key, obj_id actor) throws InterruptedException
    {
        if (!isIdValid(actor) || !exists(actor))
        {
            return key + "=none";
        }
        location at = getLocation(actor);
        if (at == null)
        {
            return key + "=none";
        }
        return key + "=" + actor + "@" + tenth(at.x) + "," + tenth(at.z)
                + (hasCondition(actor, CONDITION_HIBERNATING) ? "~hibernating" : "")
                + " " + key + "Y=" + tenth(at.y);
    }

    public static void start(obj_id coordinator) throws InterruptedException
    {
        int token = utils.getIntScriptVar(coordinator, SCRIPTVAR_TOKEN) + 1;
        if (token <= 0)
        {
            token = 1;
        }
        utils.setScriptVar(coordinator, SCRIPTVAR_TOKEN, token);
        dictionary params = new dictionary();
        params.put("token", token);
        messageTo(coordinator, HEARTBEAT, params, HEARTBEAT_SECONDS, false);
    }

    public static boolean current(obj_id coordinator, dictionary params) throws InterruptedException
    {
        return params != null && params.getInt("token") == utils.getIntScriptVar(coordinator, SCRIPTVAR_TOKEN);
    }
}
