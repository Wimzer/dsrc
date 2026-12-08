package script.systems.npc_mount;

import script.*;
import script.library.utils;

// One log channel for watching the squad without being in game.  Lines go through the
// native SharedLog (base_class.LOG); on swg-test the game servers forward this channel to
// the LogServer, which writes it to one file.  Every line is "event=NAME squad=ID key=value".
public class squad_monitor extends script.base_script
{
    public static final String CHANNEL = "npc_mount_squad";
    public static final String HEARTBEAT = "squadMonitorHeartbeat";
    public static final String SCRIPTVAR_TOKEN = "npcMountSquad.monitor.token";
    public static final float HEARTBEAT_SECONDS = 5.0f;
    // Temporary nearby spatial-say diagnostic; disable here without changing the timer.
    public static final boolean COORDINATE_CHAT = false;
    // Temporary planet-wide testing messages every sixth heartbeat (30 s).
    // Set false to disable broadcasts without changing the existing heartbeat.
    public static final boolean TEST_BROADCAST = false;
    // Temporary nearby test identity every sixth existing site heartbeat (30 s).
    public static final boolean SQUAD_NAME_CHAT = true;
    // Unobserved AI hibernates and stops moving.  Keep squad actors active for this long
    // after they were last observed, as npc/cb_deflarian_courier.java does for its route.
    public static final float HIBERNATION_DELAY = 5.0f * 24.0f * 60.0f * 60.0f;
    // First swg-test deployment only: MUST be false for release (stock hibernation).
    public static final boolean TEST_KEEP_AWAKE = true;

    public static void prepareMember(obj_id actor) throws InterruptedException
    {
        // Production uses stock hibernation. Flip only for a bounded test build.
        if (TEST_KEEP_AWAKE)
        {
            setHibernationDelay(actor, HIBERNATION_DELAY);
        }
    }
    // Patrol-only override. Stock creature far volumes are 128 m for people,
    // 256 m above 3 m tall (ConfigServerGame / CreatureObject); no global change.
    public static final float PATROL_VIEW_RADIUS = 384.0f;

    public static void applyPatrolView(obj_id actor) throws InterruptedException
    {
        // Callers validate patrol provenance. Seated riders have no far volume;
        // the mount publishes them. Native world re-entry resets the volume.
        if (isIdValid(actor) && exists(actor) && !isPlayer(actor)
                && !isIdValid(getMountId(actor)) && !isIdValid(getContainedBy(actor)))
        {
            updateNetworkTriggerVolume(actor, PATROL_VIEW_RADIUS);
        }
    }

    // Census of what the live server actually has around Mos Eisley, so maps and route
    // planning include objects the captured buildout lacks (script-spawned content, events,
    // player structures).  One grid row per message keeps each script call small.
    public static final String CENSUS = "squadMonitorCensus";
    public static final float CENSUS_DELAY = 60.0f;
    // All three authored routes/spawns, including run 21's abandoned outer loop,
    // plus >=60 m, rounded outward: 21 queries per row, 25 one-second rows.
    public static final float CENSUS_X0 = 3080.0f, CENSUS_X1 = 3880.0f;
    public static final float CENSUS_Z0 = -5200.0f, CENSUS_Z1 = -4240.0f;
    public static final float CENSUS_STEP = 40.0f;
    public static final float CENSUS_RANGE = 30.0f;
    public static final float CENSUS_MIN_RADIUS = 0.25f;
    public static final String TERRAIN_TABLE = "datatables/npc_mount/terrain_surveys.iff";
    public static final String TERRAIN = "squadMonitorTerrain";
    public static final String TERRAIN_PREFIX = "npcMountSquad.terrain.";
    public static final String OBJVAR_TERRAIN_DONE = TERRAIN_PREFIX + "done";
    public static final String TERRAIN_COMPLETED = TERRAIN_PREFIX + "completed.";
    public static final String CENSUS_ROW = "npcMountSurvey.censusRow";
    public static final int TERRAIN_MAX_ROWS = 256, TERRAIN_MAX_COLUMNS = 25;

    public squad_monitor()
    {
    }

    public static void startCensus(obj_id coordinator) throws InterruptedException
    {
        dictionary params = new dictionary();
        params.put("token", utils.getIntScriptVar(coordinator, SCRIPTVAR_TOKEN));
        params.put("row", 0);
        messageTo(coordinator, CENSUS, params, CENSUS_DELAY, false);
        startTerrainSurvey(coordinator);
    }

    public static boolean validTerrainPlan(dictionary p)
    {
        if (p == null || p.getString("id") == null || p.getString("id").length() == 0)
        {
            return false;
        }
        String[] fields = {"x0", "z0", "x1", "z1", "step", "halfWidth"};
        for (String field : fields)
        {
            float value = p.getFloat(field);
            if (value != value || Math.abs(value) > 8192.0f)
            {
                return false;
            }
        }
        float step = p.getFloat("step"), width = p.getFloat("halfWidth");
        float dx = p.getFloat("x1") - p.getFloat("x0"), dz = p.getFloat("z1") - p.getFloat("z0");
        float length = (float) Math.sqrt(dx * dx + dz * dz);
        return length > 0.0f && step >= 10.0f && step <= 100.0f && width >= step && width <= 600.0f
                && terrainRows(p) <= TERRAIN_MAX_ROWS && terrainColumns(p) <= TERRAIN_MAX_COLUMNS;
    }

    public static int terrainRows(dictionary p)
    {
        float dx = p.getFloat("x1") - p.getFloat("x0"), dz = p.getFloat("z1") - p.getFloat("z0");
        return (int) Math.ceil(Math.sqrt(dx * dx + dz * dz) / p.getFloat("step")) + 1;
    }

    public static int terrainColumns(dictionary p)
    {
        return 2 * (int) Math.floor(p.getFloat("halfWidth") / p.getFloat("step")) + 1;
    }

    public static void startTerrainSurvey(obj_id coordinator) throws InterruptedException
    {
        startTerrainSurvey(coordinator, getStringObjVar(coordinator, squad_coordinator.OBJVAR_PROFILE), false);
    }

    public static boolean validSurveyId(String id)
    {
        if (id == null || id.length() == 0 || id.length() > 80)
        {
            return false;
        }
        for (int i = 0; i < id.length(); i++)
        {
            char c = id.charAt(i);
            if (!(c >= 'a' && c <= 'z') && !(c >= 'A' && c <= 'Z')
                    && !(c >= '0' && c <= '9') && c != '_')
            {
                return false;
            }
        }
        return true;
    }

    public static dictionary terrainPlan(int row) throws InterruptedException
    {
        dictionary p = new dictionary();
        p.put("id", dataTableGetString(TERRAIN_TABLE, row, "name"));
        String[] fields = {"x0", "z0", "x1", "z1", "step", "halfWidth"};
        for (String field : fields)
        {
            p.put(field, dataTableGetFloat(TERRAIN_TABLE, row, field));
        }
        return p;
    }

    // Legacy profiles keep their single-survey semantics. Autonomous runners
    // drain all valid rows bound by the existing profile (runner/site key).
    public static boolean startTerrainSurvey(obj_id coordinator, String binding, boolean perSurvey) throws InterruptedException
    {
        if (!dataTableOpen(TERRAIN_TABLE))
        {
            return false;
        }
        for (int row = 0; row < dataTableGetNumRows(TERRAIN_TABLE); row++)
        {
            if (!dataTableGetString(TERRAIN_TABLE, row, "profile").equals(binding))
            {
                continue;
            }
            dictionary p = terrainPlan(row);
            boolean done = perSurvey ? hasObjVar(coordinator, TERRAIN_COMPLETED + p.getString("id"))
                    : p.getString("id").equals(getStringObjVar(coordinator, OBJVAR_TERRAIN_DONE));
            if (!validTerrainPlan(p) || (perSurvey && !validSurveyId(p.getString("id"))) || done)
            {
                if (perSurvey)
                {
                    continue;
                }
                return false;
            }
            int token = utils.getIntScriptVar(coordinator, SCRIPTVAR_TOKEN);
            if (token == utils.getIntScriptVar(coordinator, TERRAIN_PREFIX + "token")
                    && p.getString("id").equals(utils.getStringScriptVar(coordinator, TERRAIN_PREFIX + "id")))
            {
                return true;
            }
            location at = getLocation(coordinator);
            if (at == null || (!perSurvey && !"tatooine".equals(at.area)) || isIdValid(at.cell))
            {
                return false;
            }
            utils.setScriptVar(coordinator, TERRAIN_PREFIX + "token", token);
            utils.setScriptVar(coordinator, TERRAIN_PREFIX + "id", p.getString("id"));
            utils.setScriptVar(coordinator, TERRAIN_PREFIX + "row", 0);
            p.put("token", token);
            p.put("row", 0);
            p.put("perSurvey", perSurvey ? 1 : 0);
            event(coordinator, "terrainBegin", "id=" + p.getString("id") + " rows=" + terrainRows(p)
                    + " columns=" + terrainColumns(p) + " x0=" + p.getFloat("x0") + " z0=" + p.getFloat("z0")
                    + " x1=" + p.getFloat("x1") + " z1=" + p.getFloat("z1")
                    + " step=" + p.getFloat("step") + " halfWidth=" + p.getFloat("halfWidth"));
            messageTo(coordinator, TERRAIN, p, perSurvey ? 1.0f : CENSUS_DELAY, false);
            return true;
        }
        return false;
    }

    public static boolean terrainRow(obj_id coordinator, dictionary p) throws InterruptedException
    {
        if (!current(coordinator, p) || !validTerrainPlan(p)
                || !p.getString("id").equals(utils.getStringScriptVar(coordinator, TERRAIN_PREFIX + "id"))
                || (p.getInt("perSurvey") == 1 ? hasObjVar(coordinator, TERRAIN_COMPLETED + p.getString("id"))
                    : p.getString("id").equals(getStringObjVar(coordinator, OBJVAR_TERRAIN_DONE)))
                || p.getInt("row") != utils.getIntScriptVar(coordinator, TERRAIN_PREFIX + "row") || p.getInt("row") < 0)
        {
            return false;
        }
        int row = p.getInt("row"), rows = terrainRows(p), columns = terrainColumns(p);
        if (row >= rows)
        {
            if (p.getInt("perSurvey") == 1)
            {
                setObjVar(coordinator, TERRAIN_COMPLETED + p.getString("id"), 1);
            }
            else
            {
                setObjVar(coordinator, OBJVAR_TERRAIN_DONE, p.getString("id"));
            }
            event(coordinator, "terrainDone", "id=" + p.getString("id") + " rows=" + rows
                    + " columns=" + columns + " samples=" + rows * columns);
            return true;
        }
        float dx = p.getFloat("x1") - p.getFloat("x0"), dz = p.getFloat("z1") - p.getFloat("z0");
        float length = (float) Math.sqrt(dx * dx + dz * dz);
        float along = Math.min(row * p.getFloat("step"), length);
        for (int column = 0; column < columns; column++)
        {
            float across = (column - columns / 2) * p.getFloat("step");
            float x = p.getFloat("x0") + dx / length * along - dz / length * across;
            float z = p.getFloat("z0") + dz / length * along + dx / length * across;
            event(coordinator, "terrainSample", "id=" + p.getString("id") + " row=" + row + " column=" + column
                    + " x=" + tenth(x) + " y=" + tenth(getHeightAtLocation(x, z)) + " z=" + tenth(z));
        }
        utils.setScriptVar(coordinator, TERRAIN_PREFIX + "row", row + 1);
        p.put("row", row + 1);
        messageTo(coordinator, TERRAIN, p, 1.0f, false);
        return false;
    }

    public static boolean validCensusPlan(dictionary p)
    {
        String[] fields = {"x0", "z0", "x1", "z1", "step", "range"};
        for (String field : fields)
        {
            float value = p.getFloat(field);
            if (value != value || Math.abs(value) > 8192.0f)
            {
                return false;
            }
        }
        float step = p.getFloat("step"), range = p.getFloat("range");
        return p.getFloat("x1") > p.getFloat("x0") && p.getFloat("z1") > p.getFloat("z0")
                && step >= 10 && step <= 100 && range >= step * 0.71f && range <= 100
                && Math.ceil((p.getFloat("x1") - p.getFloat("x0")) / step) + 1 <= 25
                && Math.ceil((p.getFloat("z1") - p.getFloat("z0")) / step) + 1 <= 256;
    }

    // Logs every solid exterior non-creature object within range of one row of grid points.
    // Objects near two grid points are logged twice; the viewer removes duplicates.
    public static boolean censusRow(obj_id coordinator, dictionary params) throws InterruptedException
    {
        if (!current(coordinator, params))
        {
            return false;
        }
        boolean bounded = params.getInt("bounded") == 1;
        if (bounded && (!validCensusPlan(params) || params.getInt("row") < 0
                || params.getInt("row") != utils.getIntScriptVar(coordinator, CENSUS_ROW)))
        {
            return false;
        }
        float x0 = bounded ? params.getFloat("x0") : CENSUS_X0;
        float x1 = bounded ? params.getFloat("x1") : CENSUS_X1;
        float z0 = bounded ? params.getFloat("z0") : CENSUS_Z0;
        float z1 = bounded ? params.getFloat("z1") : CENSUS_Z1;
        float step = bounded ? params.getFloat("step") : CENSUS_STEP;
        float range = bounded ? params.getFloat("range") : CENSUS_RANGE;
        int row = params.getInt("row");
        float z = z0 + row * step;
        if (bounded ? row > (int)Math.ceil((z1 - z0) / step) : z > z1)
        {
            event(coordinator, "censusDone", "rows=" + row);
            if (bounded)
            {
                utils.setScriptVar(coordinator, CENSUS_ROW, -1);
            }
            return true;
        }
        z = Math.min(z1, z);
        String area = getLocation(coordinator).area;
        int columns = bounded ? (int)Math.ceil((x1 - x0) / step) + 1 : (int)((x1 - x0) / step) + 1;
        for (int column = 0; column < columns; column++)
        {
            float x = Math.min(x1, x0 + column * step);
            obj_id[] found = getNonCreaturesInRange(new location(x, getHeightAtLocation(x, z), z, area), range);
            if (found == null)
            {
                continue;
            }
            for (obj_id item : found)
            {
                if (!isIdValid(item) || !exists(item) || isPlayer(item))
                {
                    continue;
                }
                location at = getLocation(item);
                float radius = getObjectCollisionRadius(item);
                if (at == null || isIdValid(at.cell) || !(radius >= CENSUS_MIN_RADIUS))
                {
                    continue;
                }
                event(coordinator, "census", "obj=" + item + " template=" + getTemplateName(item)
                        + " x=" + tenth(at.x) + " z=" + tenth(at.z) + " yaw=" + tenth(getYaw(item)) + " r=" + tenth(radius));
            }
        }
        params.put("row", row + 1);
        if (bounded)
        {
            utils.setScriptVar(coordinator, CENSUS_ROW, row + 1);
        }
        messageTo(coordinator, CENSUS, params, 1.0f, false);
        return false;
    }

    public static void event(obj_id coordinator, String name, String detail) throws InterruptedException
    {
        String line = "event=" + name + " squad=" + coordinator;
        if (detail != null && detail.length() > 0)
        {
            line += " " + detail;
        }
        LOG(CHANNEL, line);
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

    // Include assembly: otherwise a squad blocked at departure is completely silent.
    public static boolean heartbeatState(int state)
    {
        return state == squad_state.ASSEMBLING || state == squad_state.DEPARTING
                || state == squad_state.PATROLLING || state == squad_state.REGROUPING;
    }

    public static float tenth(float value)
    {
        return Math.round(value * 10.0f) / 10.0f;
    }

    public static boolean testBroadcastDue(dictionary params)
    {
        if (!TEST_BROADCAST)
        {
            return false;
        }
        // Each coordinator's existing non-persistent chain keeps its own phase;
        // no shared clock, extra timer, or persistent locator state.
        int ticks = (params.getInt("testBroadcastTicks") + 1) % 6;
        params.put("testBroadcastTicks", ticks);
        return ticks == 0;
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

    // Starts a new heartbeat chain; an older chain stops at its next tick.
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
