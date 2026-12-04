package script.systems.npc_mount;

import script.*;
import script.library.utils;

// One inert exterior egg, finite survey/census chains, then no scheduled work.
public class survey_runner extends script.base_script
{
    public static final String TABLE = "datatables/npc_mount/survey_runners.iff";
    public static final String PREFIX = "npcMountSurvey.";
    public static final String CENSUS_DONE = PREFIX + "censusDone.";
    public static final String REPORTED = PREFIX + "reported.";
    public static final int MAX_PLANS = 32;

    public survey_runner()
    {
    }

    public int OnAttach(obj_id self) throws InterruptedException
    {
        initialize(self);
        return SCRIPT_CONTINUE;
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        initialize(self);
        return SCRIPT_CONTINUE;
    }

    public void initialize(obj_id self) throws InterruptedException
    {
        // Like column_coordinator, this egg replaces the template's spawn owner.
        // POP=0 would not disable the stock spawner (it substitutes a default).
        if (hasScript(self, "poi.exterior_spawner.exterior_spawner"))
        {
            detachScript(self, "poi.exterior_spawner.exterior_spawner");
        }
        int serial = getIntObjVar(self, PREFIX + "serial") + 1;
        if (serial <= 0)
        {
            serial = 1;
        }
        setObjVar(self, PREFIX + "serial", serial);
        utils.setScriptVar(self, squad_monitor.SCRIPTVAR_TOKEN, serial);
        advance(self);
    }

    // The stock template may have queued this before its script was detached.
    public int spawnNpcs(obj_id self, dictionary p) throws InterruptedException
    {
        return SCRIPT_CONTINUE;
    }

    public dictionary configuration(obj_id self) throws InterruptedException
    {
        location at = getLocation(self);
        if (!isIdValid(self) || !exists(self) || isPlayer(self) || at == null || isIdValid(at.cell)
                || !dataTableOpen(TABLE))
        {
            return null;
        }
        dictionary plan = null;
        for (int row = 0; row < dataTableGetNumRows(TABLE); row++)
        {
            if (!self.toString().equals(dataTableGetString(TABLE, row, "spawner")))
            {
                continue;
            }
            String name = dataTableGetString(TABLE, row, "name");
            if (plan != null || !squad_monitor.validSurveyId(name)
                    || !at.area.equals(dataTableGetString(TABLE, row, "planet")))
            {
                return null;
            }
            plan = new dictionary();
            plan.put("id", name);
            for (String field : new String[]{"x0", "z0", "x1", "z1"})
            {
                plan.put(field, dataTableGetFloat(TABLE, row, field));
            }
            plan.put("step", dataTableGetFloat(TABLE, row, "censusStep"));
            plan.put("range", dataTableGetFloat(TABLE, row, "censusRange"));
        }
        return plan != null && squad_monitor.validCensusPlan(plan) ? plan : null;
    }

    public dictionary[] boundPlans(String binding) throws InterruptedException
    {
        if (!dataTableOpen(squad_monitor.TERRAIN_TABLE))
        {
            return null;
        }
        dictionary[] selected = new dictionary[MAX_PLANS];
        int count = 0;
        for (int row = 0; row < dataTableGetNumRows(squad_monitor.TERRAIN_TABLE); row++)
        {
            if (!binding.equals(dataTableGetString(squad_monitor.TERRAIN_TABLE, row, "profile")))
            {
                continue;
            }
            dictionary p = squad_monitor.terrainPlan(row);
            if (!squad_monitor.validTerrainPlan(p) || !squad_monitor.validSurveyId(p.getString("id")))
            {
                continue; // Empty/inert placeholder rows are not survey work.
            }
            if (count == MAX_PLANS)
            {
                return null;
            }
            for (int i = 0; i < count; i++)
            {
                if (p.getString("id").equals(selected[i].getString("id")))
                {
                    return null; // One ID must identify exactly one survey geometry.
                }
            }
            selected[count++] = p;
        }
        dictionary[] result = new dictionary[count];
        System.arraycopy(selected, 0, result, 0, count);
        return result;
    }

    public void advance(obj_id self) throws InterruptedException
    {
        dictionary census = configuration(self);
        dictionary[] plans = census == null ? null : boundPlans(census.getString("id"));
        if (plans == null)
        {
            squad_monitor.event(self, "surveyInvalid", "configuration=runnerOrPlans");
            return;
        }
        if (plans.length == 0 || squad_monitor.startTerrainSurvey(self, census.getString("id"), true))
        {
            return;
        }
        boolean censusNeeded = false, reportNeeded = false;
        int samples = 0;
        for (dictionary p : plans)
        {
            String id = p.getString("id");
            censusNeeded |= !hasObjVar(self, CENSUS_DONE + id);
            reportNeeded |= !hasObjVar(self, REPORTED + id);
            samples += squad_monitor.terrainRows(p) * squad_monitor.terrainColumns(p);
        }
        if (censusNeeded)
        {
            census.put("bounded", 1);
            census.put("row", 0);
            census.put("token", utils.getIntScriptVar(self, squad_monitor.SCRIPTVAR_TOKEN));
            utils.setScriptVar(self, squad_monitor.CENSUS_ROW, 0);
            squad_monitor.event(self, "censusBegin", "id=" + census.getString("id")
                    + " x0=" + census.getFloat("x0") + " z0=" + census.getFloat("z0")
                    + " x1=" + census.getFloat("x1") + " z1=" + census.getFloat("z1")
                    + " step=" + census.getFloat("step") + " range=" + census.getFloat("range"));
            messageTo(self, squad_monitor.CENSUS, census, 1.0f, false);
            return;
        }
        if (reportNeeded)
        {
            for (dictionary p : plans)
            {
                setObjVar(self, REPORTED + p.getString("id"), 1);
            }
            squad_monitor.event(self, "surveyDone", "runner=" + census.getString("id")
                    + " surveys=" + plans.length + " samples=" + samples);
        }
    }

    public int squadMonitorTerrain(obj_id self, dictionary p) throws InterruptedException
    {
        if (squad_monitor.terrainRow(self, p))
        {
            advance(self);
        }
        return SCRIPT_CONTINUE;
    }

    public int squadMonitorCensus(obj_id self, dictionary p) throws InterruptedException
    {
        if (squad_monitor.censusRow(self, p))
        {
            dictionary[] plans = boundPlans(p.getString("id"));
            if (plans != null)
            {
                for (dictionary plan : plans)
                {
                    setObjVar(self, CENSUS_DONE + plan.getString("id"), 1);
                }
                advance(self);
            }
        }
        return SCRIPT_CONTINUE;
    }

    public int OnUnloadedFromMemory(obj_id self) throws InterruptedException
    {
        utils.setScriptVar(self, squad_monitor.SCRIPTVAR_TOKEN, 0);
        return SCRIPT_CONTINUE;
    }
}
