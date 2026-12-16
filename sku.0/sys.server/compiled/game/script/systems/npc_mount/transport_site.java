package script.systems.npc_mount;

import script.*;
import script.library.*;

// Attached only by encounter_site for kind=transport. The egg owns every
// generation, including its control device; occupants never own respawn.
public class transport_site extends script.base_script
{
    public static final String K = "npcMountTransport.";
    public static final String ACTORS = K + "actors";
    public static final String MOUNT = K + "mount";
    public static final String DEVICE = K + "device";
    public static final String STAGE = K + "stage";
    public static final String NEXT = K + "next";
    public static final String ROUTES = "datatables/npc_mount/transport_routes.iff";
    public static final String STOPS = "datatables/npc_mount/transport_stops.iff";
    public static final String PROFILES = "datatables/npc_mount/transport_profiles.iff";
    public static final String EXITS = "datatables/npc_mount/transport_exits.iff";
    public static final String SADDLE_NAMES = "datatables/mount/logical_saddle_name_map.iff";
    public static final String SADDLES = "datatables/mount/saddle_appearance_map.iff";
    public static final String WRECK = K + "wreck";
    public static final int MIN_OCCUPANTS = 5;
    public static final float BOARD_RANGE = 10.0f;
    public static final int BOARD_STALL_SECONDS = 5;
    public static final String EXIT_HOME = K + "exitHome";
    public static final String SAVED_HOME = K + "savedHome";

    public int OnAttach(obj_id self) throws InterruptedException
    {
        return transportInitialize(self, null);
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        return transportInitialize(self, null);
    }

    public int transportInitialize(obj_id self, dictionary params) throws InterruptedException
    {
        // Persistent serial invalidates every earlier message chain on reload.
        setObjVar(self, K + "serial", getIntObjVar(self, K + "serial") + 1);
        if (row(self) < 0)
        {
            cleanupTransport(self); // Removed data has no encounter or timer to resume.
            return SCRIPT_CONTINUE;
        }
        if (hasObjVar(self, ACTORS))
        {
            refreshLinks(self);
            String stage = getStringObjVar(self, STAGE);
            if ("patrol".equals(stage))
            {
                if (allAboard(self))
                {
                    depart(self, true);
                }
                else
                {
                    beginBoard(self, true);
                }
            }
        }
        schedule(self);
        return SCRIPT_CONTINUE;
    }

    public void schedule(obj_id self) throws InterruptedException
    {
        dictionary token = new dictionary();
        token.put("serial", getIntObjVar(self, K + "serial"));
        messageTo(self, "transportPulse", token, 1.0f, true);
    }

    public int transportPulse(obj_id self, dictionary params) throws InterruptedException
    {
        if (params == null || params.getInt("serial") != getIntObjVar(self, K + "serial"))
        {
            return SCRIPT_CONTINUE;
        }
        try
        {
            updateTransport(self);
        }
        finally
        {
            if (exists(self) && row(self) >= 0)
            {
                schedule(self);
            }
        }
        return SCRIPT_CONTINUE;
    }

    public int row(obj_id self) throws InterruptedException
    {
        if (!dataTableOpen(encounter_site.TABLE))
        {
            return -1;
        }
        for (int r = 0; r < dataTableGetNumRows(encounter_site.TABLE); r++)
        {
            if (self.toString().equals(dataTableGetString(encounter_site.TABLE, r, "spawner"))
                    && "transport".equals(dataTableGetString(encounter_site.TABLE, r, "kind")))
            {
                return r;
            }
        }
        return -1;
    }

    public static boolean owned(obj_id site, obj_id object) throws InterruptedException
    {
        return isIdValid(object) && exists(object) && !isPlayer(object)
                && getObjIdObjVar(object, K + "owner") == site
                && getIntObjVar(object, K + "generation") == getIntObjVar(site, K + "generation");
    }

    public static boolean member(obj_id site, obj_id actor) throws InterruptedException
    {
        if (!isIdValid(site) || !exists(site) || !owned(site, actor))
        {
            return false;
        }
        obj_id[] actors = getObjIdArrayObjVar(site, ACTORS);
        int seat = getIntObjVar(actor, K + "seat");
        return actors != null && actors.length == 8 && hasObjVar(actor, K + "seat")
                && seat >= 0 && seat < 8 && actors[seat] == actor;
    }

    public static boolean living(obj_id actor) throws InterruptedException
    {
        return isIdValid(actor) && exists(actor) && !isDead(actor) && !isDisabled(actor) && !ai_lib.isIncapacitated(actor);
    }

    public void bind(obj_id site, obj_id actor) throws InterruptedException
    {
        setObjVar(actor, K + "owner", site);
        setObjVar(actor, K + "generation", getIntObjVar(site, K + "generation"));
    }

    public static int profile(obj_id site) throws InterruptedException
    {
        if (!dataTableOpen(PROFILES))
        {
            return -1;
        }
        String template = getStringObjVar(site, K + "vehicleTemplate");
        for (int r = 0; r < dataTableGetNumRows(PROFILES); r++)
        {
            if (template.equals(dataTableGetString(PROFILES, r, "mount_template")))
            {
                return r;
            }
        }
        return -1;
    }

    public static float profileFloat(obj_id site, String column) throws InterruptedException
    {
        int r = profile(site);
        return r < 0 ? 0.0f : dataTableGetFloat(PROFILES, r, column);
    }

    public static boolean stayAboard(obj_id site) throws InterruptedException
    {
        int r = profile(site);
        return r >= 0 && dataTableHasColumn(PROFILES, "combat_mode")
                && "stay_aboard".equals(dataTableGetString(PROFILES, r, "combat_mode"));
    }

    public static boolean seatedStayAboard(obj_id actor) throws InterruptedException
    {
        obj_id site = getObjIdObjVar(actor, K + "owner");
        return member(site, actor) && stayAboard(site)
                && validTransportSeat(actor, getMountId(actor), false);
    }

    // The exception is an exact eight-slot encounter roster, never a generic
    // vehicle/passenger permission. Native mounting chooses the first free ARG.
    public static boolean validTransportSeat(obj_id rider, obj_id mount, boolean transferring) throws InterruptedException
    {
        String key = "npcMountTransport.";
        if (!isIdValid(rider) || !exists(rider) || isPlayer(rider) || isDead(rider)
                || ai_lib.isIncapacitated(rider) || !hasScript(rider, "systems.npc_mount.transport_member")
                || !isIdValid(mount) || !exists(mount) || isDead(mount))
        {
            return false;
        }
        obj_id site = getObjIdObjVar(rider, key + "owner");
        if (!isIdValid(site) || !exists(site) || !hasScript(site, "systems.npc_mount.encounter_site")
                || !hasScript(site, "systems.npc_mount.transport_site")
                || !hasObjVar(site, key + "vehicleTemplate")
                || !getTemplateName(mount).equals(getStringObjVar(site, key + "vehicleTemplate"))
                || getObjIdObjVar(site, key + "mount") != mount
                || getObjIdObjVar(mount, key + "owner") != site
                || getIntObjVar(site, key + "generation") <= 0
                || getIntObjVar(rider, key + "generation") != getIntObjVar(site, key + "generation")
                || getIntObjVar(mount, key + "generation") != getIntObjVar(site, key + "generation")
                || !hasObjVar(mount, mounted_rider.OBJVAR_MOUNTABLE_PREPARED)
                || "retiring".equals(getStringObjVar(site, key + "stage")))
        {
            return false;
        }
        obj_id[] actors = getObjIdArrayObjVar(site, key + "actors");
        int seat = getIntObjVar(rider, key + "seat");
        obj_id cd = getObjIdObjVar(site, key + "device");
        if (actors == null || actors.length != 8 || !hasObjVar(rider, key + "seat")
                || seat < 0 || seat >= 8 || actors[seat] != rider
                || !isIdValid(cd) || !exists(cd) || getObjIdObjVar(cd, key + "owner") != site
                || callable.getCallableCD(mount) != cd || callable.getCDCallable(cd) != mount
                || !utils.isNestedWithin(cd, actors[0]))
        {
            return false;
        }
        if (transferring)
        {
            String stage = getStringObjVar(site, key + "stage");
            return ("board".equals(stage) || "reboard".equals(stage))
                    && utils.getObjIdScriptVar(rider, key + "transfer") == mount
                    && !isIdValid(getMountId(rider))
                    && (seat == 0 ? !isIdValid(getRiderId(mount)) : getRiderId(mount) == actors[0]);
        }
        return getContainedBy(rider) == mount && getMountId(rider) == mount
                && getRiderId(mount) == actors[0];
    }

    public static int exitLayoutRow(obj_id site, int seat) throws InterruptedException
    {
        if (!dataTableOpen(EXITS))
        {
            return -1;
        }
        String template = getStringObjVar(site, K + "vehicleTemplate");
        for (int r = 0; r < dataTableGetNumRows(EXITS); r++)
        {
            if (template.equals(dataTableGetString(EXITS, r, "mount_template"))
                    && dataTableGetInt(EXITS, r, "seat") == seat)
            {
                return r;
            }
        }
        return -1;
    }

    public int saddleCapacity(obj_id mount) throws InterruptedException
    {
        // Resolve the same shared-template appearance and two tables used by
        // SharedSaddleManager. Do this before any native rider-array operation.
        String appearance = getAppearance(mount);
        if (appearance == null || !dataTableOpen(SADDLE_NAMES) || !dataTableOpen(SADDLES))
        {
            return -1;
        }
        String saddle = null;
        for (int r = 0; r < dataTableGetNumRows(SADDLE_NAMES); r++)
        {
            if (appearance.equals(dataTableGetString(SADDLE_NAMES, r, "sat_name")))
            {
                saddle = dataTableGetString(SADDLE_NAMES, r, "logical_saddle_name");
                break;
            }
        }
        for (int r = 0; saddle != null && r < dataTableGetNumRows(SADDLES); r++)
        {
            if (saddle.equals(dataTableGetString(SADDLES, r, "logical_saddle_name")))
            {
                return dataTableGetInt(SADDLES, r, "saddle_capacity");
            }
        }
        return -1;
    }

    public boolean spawnTransport(obj_id self) throws InterruptedException
    {
        int r = row(self);
        if (r < 0 || !dataTableGetString(encounter_site.TABLE, r, "planet").equals(getLocation(self).area)
                || isIdValid(getLocation(self).cell))
        {
            return false;
        }
        location at = new location(dataTableGetFloat(encounter_site.TABLE, r, "x"),
                dataTableGetFloat(encounter_site.TABLE, r, "y"),
                dataTableGetFloat(encounter_site.TABLE, r, "z"), getLocation(self).area);
        setObjVar(self, K + "vehicleTemplate", dataTableGetString(encounter_site.TABLE, r, "mount_template"));
        // Presence of complete data defines the encounter; no transport switch.
        if (profile(self) < 0 || profileFloat(self, "footprint_width") <= 0
                || profileFloat(self, "footprint_length") <= 0
                || profileFloat(self, "approach_radius") <= 0 || profileFloat(self, "approach_radius") > BOARD_RANGE
                || profileFloat(self, "wreck_radius") <= 0
                || route(self).length < 3)
        {
            return false;
        }
        String routeName = dataTableGetString(encounter_site.TABLE, r, "route");
        int attackRow = profile(self);
        String driverAttacks = dataTableHasColumn(PROFILES, "driver_attacks")
                ? dataTableGetString(PROFILES, attackRow, "driver_attacks") : "";
        String passengerAttacks = dataTableHasColumn(PROFILES, "passenger_attacks")
                ? dataTableGetString(PROFILES, attackRow, "passenger_attacks") : "";
        if (!mounted_attacks.valid(driverAttacks, true) || !mounted_attacks.valid(passengerAttacks, true))
        {
            diagnostic(self, "SpawnRejected", "reason=mountedAttackProfile driver=" + driverAttacks
                    + " passengers=" + passengerAttacks);
            return false;
        }
        boolean hasStop = false;
        for (int s = 0; dataTableOpen(STOPS) && s < dataTableGetNumRows(STOPS); s++)
        {
            hasStop = hasStop || routeName.equals(dataTableGetString(STOPS, s, "route"));
        }
        if (!stayAboard(self) && !hasStop)
        {
            return false;
        }
        if (stayAboard(self) && (profileFloat(self, "leash_distance") <= 0.0f
                || profileFloat(self, "standoff_distance") <= 3.0f
                || profileFloat(self, "target_hysteresis") < 0.0f))
        {
            return false;
        }
        for (int seat = 1; !stayAboard(self) && seat < 8; seat++)
        {
            if (exitLayoutRow(self, seat) < 0)
            {
                return false;
            }
        }
        obj_id mount = createObject(dataTableGetString(encounter_site.TABLE, r, "mount_template"), at);
        if (!isIdValid(mount))
        {
            diagnostic(self, "SpawnRejected", "reason=vehicle_spawn");
            return false;
        }
        int capacity = saddleCapacity(mount);
        if (capacity != 8)
        {
            diagnostic(self, "SpawnRejected", "reason=saddle_capacity capacity=" + capacity
                    + " required=8 maximum=8 template=" + getTemplateName(mount));
            destroyObject(mount); // Never bind a crew or invoke mount conversion.
            setObjVar(self, NEXT, getCalendarTime() + Math.max(1,
                    dataTableGetInt(encounter_site.TABLE, r, "respawn_seconds")));
            return false;
        }
        setObjVar(self, K + "generation", getIntObjVar(self, K + "generation") + 1);
        removeObjVar(self, K + "footCombat");
        removeObjVar(self, K + "target");
        removeObjVar(self, K + "returnPoint");
        obj_id[] actors = new obj_id[8];
        setObjVar(self, ACTORS, actors);
        setObjVar(self, STAGE, "board");
        bind(self, mount);
        setObjVar(self, MOUNT, mount);
        setYaw(mount, dataTableGetFloat(encounter_site.TABLE, r, "yaw"));
        for (int seat = 0; seat < 8; seat++)
        {
            // Stock row levels/equipment/faction, not an encounter-wide override.
            location ground = new location(at);
            if (seat != 0)
            {
                ground.x += seat < 4 ? -profileFloat(self, "approach_radius") : profileFloat(self, "approach_radius");
                ground.z += (seat % 4 - 1.5f) * 3.0f;
            }
            actors[seat] = create.object(seat == 0 || stayAboard(self)
                    ? dataTableGetString(encounter_site.TABLE, r, "rider_creature") : "stormtrooper", ground);
            setObjVar(self, ACTORS, actors); // Publish partial allocation for cleanup.
            if (!isIdValid(actors[seat]))
            {
                retire(self, "occupantSpawn");
                return false;
            }
            if (!actor_ai.install(actors[seat]))
            {
                retire(self, "occupantAi");
                return false;
            }
            bind(self, actors[seat]);
            setObjVar(actors[seat], mounted_attacks.PROFILE, seat == 0 ? driverAttacks : passengerAttacks);
            setObjVar(actors[seat], K + "seat", seat);
            if (seat == 0)
            {
                // Native transfers the driver's transform onto the vehicle.
                // Start at its centre/facing, not the old west-bank foot slot.
                setYaw(actors[seat], dataTableGetFloat(encounter_site.TABLE, r, "yaw"));
            }
            attachScript(actors[seat], "systems.npc_mount.transport_member");
        }
        obj_id inventory = utils.getInventoryContainer(actors[0]);
        obj_id cd = isIdValid(inventory)
                ? createObject(dataTableGetString(encounter_site.TABLE, r, "device_template"), inventory, "") : null;
        if (!isIdValid(cd))
        {
            retire(self, "deviceSpawn");
            return false;
        }
        bind(self, cd);
        setObjVar(self, DEVICE, cd);
        if (!callable.setCallableCD(mount, cd) || !callable.setCDCallable(cd, mount)
                || couldPetBeMadeMountable(mount) != MSC_CREATURE_MOUNTABLE || !makePetMountable(mount))
        {
            retire(self, "mountConversion");
            return false;
        }
        vehicle.initializeVehicle(mount);
        setObjVar(mount, mounted_rider.OBJVAR_MOUNTABLE_PREPARED, true);
        setInvulnerable(mount, false);
        pvpSetAttackableOverride(mount, true);
        attachScript(mount, "systems.npc_mount.transport_vehicle");
        refreshLinks(self);
        beginBoard(self, false);
        diagnostic(self, "Spawn", "mount=" + mount + " occupants=" + actors.length);
        return true;
    }

    public static void diagnostic(obj_id self, String event, String detail) throws InterruptedException
    {
        try
        {
            squad_monitor.event(self, "transport" + event, "generation=" + getIntObjVar(self, K + "generation")
                    + " stage=" + getStringObjVar(self, STAGE) + " " + detail);
        }
        catch (Exception ignored)
        {
            // Diagnostics must not become a gameplay prerequisite.
        }
    }

    public void refreshLinks(obj_id self) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        if (actors == null)
        {
            return;
        }
        for (obj_id actor : actors)
        {
            if (!member(self, actor))
            {
                continue;
            }
            utils.removeScriptVar(actor, ai_lib.ALLY_LIST);
            int n = 0;
            for (obj_id ally : actors)
            {
                if (ally != actor && member(self, ally) && living(ally))
                {
                    n++;
                }
            }
            if (!living(actor) || n == 0)
            {
                continue;
            }
            obj_id[] allies = new obj_id[n];
            n = 0;
            for (obj_id ally : actors)
            {
                if (ally != actor && member(self, ally) && living(ally))
                {
                    allies[n++] = ally;
                }
            }
            ai_lib.establishAgroLink(actor, allies);
        }
    }

    public boolean inCombat(obj_id self) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        if (actors != null)
        {
            for (obj_id actor : actors)
            {
                if (member(self, actor) && living(actor) && (ai_lib.isInCombat(actor) || aiIsTethered(actor)))
                {
                    return true;
                }
            }
        }
        return false;
    }

    public int transportAttacked(obj_id self, dictionary params) throws InterruptedException
    {
        if (params == null)
        {
            return SCRIPT_CONTINUE;
        }
        obj_id source = params.getObjId("source");
        obj_id attacker = params.getObjId("attacker");
        if ((!member(self, source) && source != getObjIdObjVar(self, MOUNT))
                || !owned(self, source) || !living(attacker) || member(self, attacker))
        {
            return SCRIPT_CONTINUE;
        }
        refreshLinks(self);
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        obj_id mount = getObjIdObjVar(self, MOUNT);
        if (stayAboard(self) && actors != null && member(self, actors[0]) && living(actors[0])
                && living(mount) && !isDisabled(mount) && !hasObjVar(mount, WRECK)
                && !hasObjVar(self, K + "footCombat"))
        {
            if (!validThreat(self, attacker))
            {
                return SCRIPT_CONTINUE;
            }
            obj_id driver = actors[0];
            boolean listed = false;
            obj_id[] targets = getHateList(driver);
            if (targets != null)
            {
                for (obj_id target : targets)
                {
                    if (target == attacker)
                    {
                        listed = true;
                    }
                }
            }
            String seed = K + "seededAttacker." + attacker;
            // Stock crew agro links may have already inserted the driver at
            // zero hate before this queued notice. That is not a seeded threat.
            // Remember the first notice so later native hate reductions win.
            boolean newAttacker = !listed || (!utils.hasScriptVar(driver, seed) && getHate(driver, attacker) <= 0.0f);
            utils.setScriptVar(driver, seed, true);
            if (newAttacker)
            {
                if (!ai_lib.isInCombat(driver))
                {
                    startCombat(driver, attacker);
                }
                // Vehicle damage and a killed passenger need a surviving
                // positive threat; startCombat alone inserts zero hate.
                addHate(driver, attacker, 1);
            }
            String stage = getStringObjVar(self, STAGE);
            if (newAttacker && ("patrol".equals(stage) || "pursuit".equals(stage)))
            {
                updateSeatedCombat(self); // Existing summed-hate selection/retarget activation.
            }
            if (newAttacker && getObjIdObjVar(self, K + "target") != attacker)
            {
                // A weaker new threat (or boarding) still reaches the crew.
                // The selected target was already activated by the pursuit path.
                ai_lib.triggerAgroLinks(driver, attacker);
            }
            return SCRIPT_CONTINUE;
        }
        if (actors != null)
        {
            for (obj_id actor : actors)
            {
                if (member(self, actor) && living(actor) && pvpCanAttack(actor, attacker))
                {
                    if (ai_lib.isInCombat(actor))
                    {
                        addHate(actor, attacker, 1);
                    }
                    else
                    {
                        startCombat(actor, attacker);
                    }
                }
            }
        }
        if (!stayAboard(self) && ("patrol".equals(getStringObjVar(self, STAGE)) || "board".equals(getStringObjVar(self, STAGE))
                || "reboard".equals(getStringObjVar(self, STAGE))))
        {
            beginDeploy(self);
        }
        return SCRIPT_CONTINUE;
    }

    public void beginBoard(obj_id self, boolean again) throws InterruptedException
    {
        setObjVar(self, STAGE, again ? "reboard" : "board");
        setObjVar(self, K + "boardEpoch", getIntObjVar(self, K + "boardEpoch") + 1);
        if (again)
        {
            removeObjVar(self, K + "deadline"); // Reboard is bounded by actual per-actor stalls, not travel time.
        }
        else
        {
            setObjVar(self, K + "deadline", getCalendarTime() + 45);
        }
    }

    public boolean validThreat(obj_id self, obj_id target) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        return actors != null && living(target) && !member(self, target)
                && target != getObjIdObjVar(self, MOUNT) && pvpCanAttack(actors[0], target)
                && getLocation(self).area.equals(getLocation(target).area)
                && !stealth.hasInvisibleBuff(target);
    }

    public float crewHate(obj_id self, obj_id target) throws InterruptedException
    {
        float total = 0.0f;
        for (obj_id actor : getObjIdArrayObjVar(self, ACTORS))
        {
            if (member(self, actor) && living(actor))
            {
                total += getHate(actor, target);
            }
        }
        return total;
    }

    public obj_id pursuitTarget(obj_id self) throws InterruptedException
    {
        obj_id best = null;
        float highest = 0.0f;
        for (obj_id actor : getObjIdArrayObjVar(self, ACTORS))
        {
            if (!member(self, actor) || !living(actor))
            {
                continue;
            }
            obj_id[] targets = getHateList(actor);
            if (targets == null)
            {
                continue;
            }
            for (obj_id target : targets)
            {
                if (validThreat(self, target))
                {
                    float hate = crewHate(self, target);
                    if (hate > highest)
                    {
                        highest = hate;
                        best = target;
                    }
                }
            }
        }
        obj_id previous = getObjIdObjVar(self, K + "target");
        if (validThreat(self, previous))
        {
            float current = crewHate(self, previous);
            if (current > 0.0f && highest <= current * (1.0f + profileFloat(self, "target_hysteresis")))
            {
                return previous;
            }
        }
        return best;
    }

    public int nearestRoutePoint(obj_id self, location here) throws InterruptedException
    {
        location[] points = route(self);
        int nearest = 0;
        for (int i = 1; i < points.length; i++)
        {
            if (getDistance(here, points[i]) < getDistance(here, points[nearest]))
            {
                nearest = i;
            }
        }
        return nearest;
    }

    public float loopDistance(obj_id self, location here) throws InterruptedException
    {
        location[] points = route(self);
        float best = Float.MAX_VALUE;
        for (int i = 0; i < points.length; i++)
        {
            location a = points[i];
            location b = points[(i + 1) % points.length];
            float dx = b.x - a.x;
            float dz = b.z - a.z;
            float length = dx * dx + dz * dz;
            float t = length == 0.0f ? 0.0f
                    : Math.max(0.0f, Math.min(1.0f, ((here.x - a.x) * dx + (here.z - a.z) * dz) / length));
            float x = here.x - (a.x + t * dx);
            float z = here.z - (a.z + t * dz);
            best = Math.min(best, (float)Math.sqrt(x * x + z * z));
        }
        return best;
    }

    public void returnToLoop(obj_id self, String reason) throws InterruptedException
    {
        obj_id driver = getObjIdArrayObjVar(self, ACTORS)[0];
        // Publish before stopCombat's synchronous combat-exit callbacks.
        setObjVar(self, STAGE, "return");
        removeObjVar(self, K + "target");
        for (obj_id actor : getObjIdArrayObjVar(self, ACTORS))
        {
            if (member(self, actor) && living(actor))
            {
                stopCombat(actor);
                queueClear(actor);
            }
        }
        ai_lib.clearPatrolPath(driver);
        location[] points = route(self);
        int nearest = nearestRoutePoint(self, getLocation(driver));
        setObjVar(self, K + "returnPoint", nearest);
        setMovementRun(driver);
        pathTo(driver, points[nearest]);
    }

    public void engageSeatedCrew(obj_id self, obj_id target) throws InterruptedException
    {
        int probe = utils.getIntScriptVar(self, K + "combatProbe") + 1;
        utils.setScriptVar(self, K + "combatProbe", probe);
        obj_id source = null;
        for (obj_id actor : getObjIdArrayObjVar(self, ACTORS))
        {
            if (!member(self, actor) || !living(actor))
            {
                continue;
            }
            boolean hasHate = false;
            obj_id[] targets = getHateList(actor);
            if (targets != null)
            {
                for (obj_id hated : targets)
                {
                    if (hated == target)
                    {
                        hasHate = true; // startCombat's zero-hate entry still counts.
                    }
                }
            }
            if (hasHate && !isIdValid(source))
            {
                source = actor;
            }
            dictionary d = new dictionary();
            d.put("target", target);
            d.put("serial", getIntObjVar(self, K + "serial"));
            d.put("probe", probe);
            d.put("hadHate", String.valueOf(hasHate));
            d.put("wasInCombat", String.valueOf(ai_lib.isInCombat(actor)));
            messageTo(actor, "transportCombatDiagnostic", d, 1.0f, false);
        }
        if (isIdValid(source))
        {
            // A link is only a roster until triggered. Stock damage normally
            // triggers it; pursuit must also handle hate acquired without that
            // callback. Activate once per engagement/retarget, never per frame.
            ai_lib.triggerAgroLinks(source, target);
        }
    }

    public void updateSeatedCombat(obj_id self) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        obj_id driver = actors[0];
        obj_id mount = getObjIdObjVar(self, MOUNT);
        String stage = getStringObjVar(self, STAGE);
        if ("board".equals(stage) || "reboard".equals(stage))
        {
            if (getCalendarTime() >= getIntObjVar(self, K + "deadline") && "board".equals(stage))
            {
                retire(self, "boardingTimeout");
            }
            else
            {
                boardOne(self);
            }
            return;
        }
        if ("return".equals(stage))
        {
            location[] points = route(self);
            if (points.length < 3)
            {
                retire(self, "routeData");
                return;
            }
            int nearest = Math.min(points.length - 1, getIntObjVar(self, K + "returnPoint"));
            if (getDistance(driver, points[nearest]) <= 3.0f)
            {
                depart(self, true);
            }
            else
            {
                pathTo(driver, points[nearest]); // Reload-safe; driver only.
            }
            return;
        }
        if (!allAboard(self))
        {
            ejectTransport(self, "forcedDismount");
            return;
        }
        float leash = profileFloat(self, "leash_distance");
        if ("pursuit".equals(stage) && loopDistance(self, getLocation(mount)) > leash)
        {
            returnToLoop(self, "leash");
            return;
        }
        obj_id target = pursuitTarget(self);
        if (!isIdValid(target))
        {
            if ("pursuit".equals(stage))
            {
                returnToLoop(self, "emptyHate");
            }
            return;
        }
        if (loopDistance(self, getLocation(target)) > leash)
        {
            returnToLoop(self, "targetOutsideLeash");
            return;
        }
        obj_id previous = getObjIdObjVar(self, K + "target");
        boolean engaging = !"pursuit".equals(stage);
        if (engaging)
        {
            ai_lib.clearPatrolPath(driver);
            setObjVar(self, STAGE, "pursuit");
        }
        if (previous != target)
        {
            setObjVar(self, K + "target", target);
        }
        if (engaging || previous != target)
        {
            engageSeatedCrew(self, target);
        }
        float distance = profileFloat(self, "standoff_distance");
        setMovementRun(driver);
        follow(driver, target, Math.max(1.0f, distance - 3.0f), distance + 3.0f);
    }

    public boolean allAboard(obj_id self) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        obj_id mount = getObjIdObjVar(self, MOUNT);
        if (actors == null || actors.length != 8 || !living(mount) || !living(actors[0]) || getRiderId(mount) != actors[0])
        {
            return false;
        }
        for (obj_id actor : actors)
        {
            if (living(actor) && !mounted_rider.isValidMountedContainment(actor, mount))
            {
                return false;
            }
        }
        return true;
    }

    public void boardOne(obj_id self) throws InterruptedException
    {
        obj_id mount = getObjIdObjVar(self, MOUNT);
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        boolean reboard = "reboard".equals(getStringObjVar(self, STAGE));
        if (reboard)
        {
            // Everyone walks concurrently, including passengers while the
            // driver is still approaching. No failed/slow slot blocks the rest.
            for (int seat = 0; seat < actors.length; seat++)
            {
                obj_id actor = actors[seat];
                if (living(actor) && !isIdValid(getMountId(actor))
                        && getDistance(actor, getLocation(mount)) > BOARD_RANGE)
                {
                    approachBoarding(self, actor, mount, seat);
                    if (!hasObjVar(self, ACTORS))
                    {
                        return; // A true stall retired the owned group.
                    }
                }
            }
        }
        for (int seat = 0; seat < actors.length; seat++)
        {
            obj_id actor = actors[seat];
            if (!living(actor))
            {
                continue;
            }
            if (getMountId(actor) == mount)
            {
                mounted_attacks.stowPersonalWeapon(actor);
                if (!mounted_rider.isValidMountedContainment(actor, mount))
                {
                    if (reboard && reboardNativeStalled(self, seat))
                    {
                        return;
                    }
                }
                if (reboard && seat == 0)
                {
                    stop(actor); // Reserve native primary slot without departing early.
                }
                continue;
            }
            if (isIdValid(getMountId(actor)))
            {
                retire(self, "foreignMount");
                return;
            }
            if (getDistance(actor, getLocation(mount)) > BOARD_RANGE)
            {
                if (reboard)
                {
                    continue; // Walk already submitted above; consider every other ready occupant.
                }
                approachBoarding(self, actor, mount, seat);
                return;
            }
            if (seat > 0 && getRiderId(mount) != actors[0])
            {
                continue; // Native first-free slot is the driver; never put a passenger there.
            }
            stop(actor);
            queueClear(actor);
            boolean accepted = false;
            boolean room = false;
            utils.setScriptVar(actor, K + "transfer", mount);
            try
            {
                room = doesMountHaveRoom(mount);
                accepted = room && mountCreature(actor, mount);
            }
            catch (RuntimeException ex)
            {
                diagnostic(self, "BoardFailed", "actor=" + actor + " seat=" + seat + " exception=" + ex);
                throw ex; // Preserve failure semantics; never publish a ready seat.
            }
            finally
            {
                utils.removeScriptVar(actor, K + "transfer");
            }
            if (accepted)
            {
                mounted_attacks.stowPersonalWeapon(actor);
                restoreDeploymentHome(actor);
                utils.removeScriptVar(self, K + "boardNative." + seat);
            }
            else
            {
                if (reboard && reboardNativeStalled(self, seat))
                {
                    return;
                }
            }
            if (!reboard)
            {
                return; // Preserve staged initial spawn boarding.
            }
        }
        if (allAboard(self))
        {
            diagnostic(self, "BoardComplete", "driver=" + actors[0]);
            depart(self, "reboard".equals(getStringObjVar(self, STAGE)));
        }
    }

    public boolean reboardNativeStalled(obj_id self, int seat) throws InterruptedException
    {
        String key = K + "boardNative." + seat;
        int epoch = getIntObjVar(self, K + "boardEpoch");
        if (!utils.hasScriptVar(self, key) || utils.getIntScriptVar(self, key) != epoch)
        {
            utils.setScriptVar(self, key, epoch);
            utils.setScriptVar(self, key + ".since", getCalendarTime());
        }
        if (getCalendarTime() - utils.getIntScriptVar(self, key + ".since") < BOARD_STALL_SECONDS)
        {
            return false;
        }
        diagnostic(self, "BoardStall", "seat=" + seat + " reason=native_board_no_progress");
        retire(self, "boardingNoProgress");
        return true;
    }

    public location boardingApproach(obj_id self, location centre, location actor, boolean alternate) throws InterruptedException
    {
        // Vehicle-specific near-side ring; native boarding range is unchanged.
        double angle = Math.atan2(actor.z - centre.z, actor.x - centre.x);
        if (alternate)
        {
            angle += Math.toRadians(30.0);
        }
        location point = new location(centre);
        point.x += (float)Math.cos(angle) * profileFloat(self, "approach_radius");
        point.z += (float)Math.sin(angle) * profileFloat(self, "approach_radius");
        return point;
    }

    public void approachBoarding(obj_id self, obj_id actor, obj_id mount, int seat) throws InterruptedException
    {
        String key = K + "boardApproach." + seat;
        String phase = getIntObjVar(self, K + "generation") + ":" + getStringObjVar(self, STAGE)
                + ":" + getIntObjVar(self, K + "boardEpoch");
        location at = getLocation(actor);
        location centre = getLocation(mount);
        float mx = centre.x - utils.getFloatScriptVar(self, key + ".mx");
        float mz = centre.z - utils.getFloatScriptVar(self, key + ".mz");
        if (!phase.equals(utils.getStringScriptVar(self, key)) || mx * mx + mz * mz >= 0.25f)
        {
            utils.setScriptVar(self, key, phase);
            utils.setScriptVar(self, key + ".mx", centre.x);
            utils.setScriptVar(self, key + ".mz", centre.z);
            utils.setScriptVar(self, key + ".x", at.x);
            utils.setScriptVar(self, key + ".z", at.z);
            utils.setScriptVar(self, key + ".since", getCalendarTime());
            utils.setScriptVar(self, key + ".attempts", 0);
            utils.setScriptVar(self, key + ".fallback", 0);
            location point = boardingApproach(self, centre, at, false);
            utils.setScriptVar(self, key + ".tx", point.x);
            utils.setScriptVar(self, key + ".tz", point.z);
        }
        int attempts = utils.getIntScriptVar(self, key + ".attempts") + 1;
        float dx = at.x - utils.getFloatScriptVar(self, key + ".x");
        float dz = at.z - utils.getFloatScriptVar(self, key + ".z");
        if (dx * dx + dz * dz >= 0.25f)
        {
            // Measure movement, not just decreasing range: walking around an
            // obstacle can temporarily take the trooper farther from the hull.
            utils.setScriptVar(self, key + ".x", at.x);
            utils.setScriptVar(self, key + ".z", at.z);
            utils.setScriptVar(self, key + ".since", getCalendarTime());
            attempts = 0;
        }
        utils.setScriptVar(self, key + ".attempts", attempts);
        if (attempts >= 5 && getCalendarTime() - utils.getIntScriptVar(self, key + ".since") >= BOARD_STALL_SECONDS)
        {
            if (utils.getIntScriptVar(self, key + ".fallback") != 0)
            {
                retire(self, "boardingNoProgress");
                return;
            }
            location point = boardingApproach(self, centre, at, true);
            utils.setScriptVar(self, key + ".tx", point.x);
            utils.setScriptVar(self, key + ".tz", point.z);
            utils.setScriptVar(self, key + ".fallback", 1);
            utils.setScriptVar(self, key + ".since", getCalendarTime());
            utils.setScriptVar(self, key + ".attempts", 0);
            diagnostic(self, "BoardFallback", "actor=" + actor + " seat=" + seat
                    + " reason=no_progress attempts=" + attempts + " path_target=" + point);
        }
        location beside = new location(centre);
        beside.x = utils.getFloatScriptVar(self, key + ".tx");
        beside.z = utils.getFloatScriptVar(self, key + ".tz");
        pathTo(actor, beside); // Cache target until mount movement/fallback, not every actor step.
    }

    public location[] route(obj_id self) throws InterruptedException
    {
        int r = row(self);
        if (r < 0 || !dataTableOpen(ROUTES))
        {
            return new location[0];
        }
        String routeName = dataTableGetString(encounter_site.TABLE, r, "route");
        if (routeName == null || routeName.length() == 0)
        {
            return new location[0];
        }
        int n = dataTableGetNumRows(ROUTES);
        int count = 0;
        for (int i = 0; i < n; i++)
        {
            if (routeName.equals(dataTableGetString(ROUTES, i, "route")))
            {
                count++;
            }
        }
        location[] result = new location[count];
        int index = 0;
        for (int i = 0; i < n; i++)
        {
            if (!routeName.equals(dataTableGetString(ROUTES, i, "route")))
            {
                continue;
            }
            result[index++] = new location(dataTableGetFloat(encounter_site.TABLE, r, "x")
                    + dataTableGetFloat(ROUTES, i, "x"), dataTableGetFloat(encounter_site.TABLE, r, "y"),
                    dataTableGetFloat(encounter_site.TABLE, r, "z") + dataTableGetFloat(ROUTES, i, "z"),
                    dataTableGetString(encounter_site.TABLE, r, "planet"));
        }
        return result;
    }

    public void depart(obj_id self, boolean resuming) throws InterruptedException
    {
        obj_id driver = getObjIdArrayObjVar(self, ACTORS)[0];
        location[] points = route(self);
        if (points.length < 3)
        {
            retire(self, "routeData");
            return;
        }
        int nearest = 0;
        for (int i = 1; i < points.length; i++)
        {
            if (getDistance(driver, points[i]) < getDistance(driver, points[nearest]))
            {
                nearest = i;
            }
        }
        // Rotate the loop, rather than rely on base_class' ignored startPoint.
        location[] ordered = new location[points.length];
        for (int i = 0; i < points.length; i++)
        {
            ordered[i] = points[(nearest + i) % points.length];
        }
        restoreDeploymentHome(driver); // Driver did not need to reboard.
        setObjVar(self, STAGE, "patrol");
        setMovementWalk(driver); // Stock walk pace, no native speed/transform override.
        ai_lib.setPatrolPath(driver, ordered, 0);
    }

    public void beginDeploy(obj_id self) throws InterruptedException
    {
        if (stayAboard(self))
        {
            return;
        }
        removeObjVar(self, K + "calmSince");
        obj_id mount = getObjIdObjVar(self, MOUNT);
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        location here = exists(mount) ? getLocation(mount) : getLocation(self);
        int nearest = -1;
        float distance = 20.0f;
        String routeName = dataTableGetString(encounter_site.TABLE, row(self), "route");
        dataTableOpen(STOPS);
        for (int i = 0; i < dataTableGetNumRows(STOPS); i++)
        {
            if (!routeName.equals(dataTableGetString(STOPS, i, "route")))
            {
                continue;
            }
            location point = new location(dataTableGetFloat(STOPS, i, "x"), dataTableGetFloat(STOPS, i, "y"),
                    dataTableGetFloat(STOPS, i, "z"), here.area);
            float gap = getDistance(here, point);
            if (gap <= distance)
            {
                nearest = i;
                distance = gap;
            }
        }
        setObjVar(self, K + "stop", nearest);
        setObjVar(self, K + "exit", 1);
        setObjVar(self, K + "deadline", getCalendarTime() + 8);
        if (nearest >= 0 && living(mount) && living(actors[0]) && getRiderId(mount) == actors[0])
        {
            setObjVar(self, STAGE, "seeking");
            location target = new location(dataTableGetFloat(STOPS, nearest, "x"), dataTableGetFloat(STOPS, nearest, "y"),
                    dataTableGetFloat(STOPS, nearest, "z"), here.area);
            pathTo(actors[0], target);
        }
        else
        {
            park(self, false);
        }
    }

    public void park(obj_id self, boolean atStop) throws InterruptedException
    {
        if (stayAboard(self))
        {
            return;
        }
        prepareExit(self, atStop);
        setObjVar(self, STAGE, "deploy");
        obj_id mount = getObjIdObjVar(self, MOUNT);
        obj_id driver = getObjIdArrayObjVar(self, ACTORS)[0];
        if (living(driver) && getMountId(driver) == mount)
        {
            rememberDeploymentHome(driver, getLocation(mount));
        }
    }

    public void prepareExit(obj_id self, boolean atStop) throws InterruptedException
    {
        obj_id mount = getObjIdObjVar(self, MOUNT);
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        if (living(actors[0]))
        {
            stop(actors[0]);
            ai_lib.clearPatrolPath(actors[0]);
        }
        if (exists(mount))
        {
            stop(mount);
        }
        location at = exists(mount) ? getLocation(mount) : getLocation(self);
        float yaw = exists(mount) ? getYaw(mount) : 0.0f;
        int s = getIntObjVar(self, K + "stop");
        if (atStop && s >= 0)
        {
            at = new location(dataTableGetFloat(STOPS, s, "x"), dataTableGetFloat(STOPS, s, "y"),
                    dataTableGetFloat(STOPS, s, "z"), at.area);
            yaw = dataTableGetFloat(STOPS, s, "yaw");
            if (living(actors[0]))
            {
                setYaw(actors[0], yaw);
            }
            setYaw(mount, yaw);
        }
        setObjVar(self, K + "exitOrigin", at);
        setObjVar(self, K + "exitYaw", yaw);
    }

    public location exitPoint(obj_id self, int seat) throws InterruptedException
    {
        // Approved ground offsets, not the elevated native saddle hardpoints.
        // The driver uses collision-screened placement only after vehicle loss.
        int row = exitLayoutRow(self, seat);
        if (row < 0)
        {
            if (!stayAboard(self))
            {
                return null;
            }
            // Optional exit table: emergency egress still has a real screened
            // ground destination, never an elevated saddle/seat coordinate.
            double yaw = Math.toRadians(getFloatObjVar(self, K + "exitYaw") + seat * 45.0f);
            location at = getLocationObjVar(self, K + "exitOrigin");
            at.x += (float)Math.cos(yaw) * profileFloat(self, "wreck_radius");
            at.z -= (float)Math.sin(yaw) * profileFloat(self, "wreck_radius");
            return at;
        }
        float lateral = dataTableGetFloat(EXITS, row, "lateral");
        float longitudinal = dataTableGetFloat(EXITS, row, "longitudinal");
        double yaw = Math.toRadians(getFloatObjVar(self, K + "exitYaw"));
        location at = getLocationObjVar(self, K + "exitOrigin");
        at.x += (float)(Math.cos(yaw) * lateral + Math.sin(yaw) * longitudinal);
        at.z += (float)(-Math.sin(yaw) * lateral + Math.cos(yaw) * longitudinal);
        return at;
    }

    public void exitOne(obj_id self) throws InterruptedException
    {
        boolean ready = true;
        for (int seat = 1; seat < 8; seat++)
        {
            // Native detachRider has no per-frame throttle. Never detach the
            // primary driver here: that would forcibly eject every other seat.
            if (!exitOccupant(self, seat))
            {
                ready = false; // A refused seat must not block the other six.
            }
        }
        if (ready)
        {
            setObjVar(self, STAGE, "combat");
        }
    }

    public boolean exitOccupant(obj_id self, int seat) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        obj_id actor = actors[seat];
        obj_id mount = getObjIdObjVar(self, MOUNT);
        if (member(self, actor) && exists(actor))
        {
            if (hasObjVar(actor, EXIT_HOME) && getMountId(actor) != mount)
            {
                return true; // Durable completion fence across retries/reloads.
            }
            if (getMountId(actor) == mount)
            {
                dismountCreature(actor);
                if (getMountId(actor) == mount)
                {
                    return false; // Never move a still-contained actor.
                }
            }
            if (living(actor))
            {
                location exit = exitPoint(self, seat);
                if (stayAboard(self) && exit != null)
                {
                    location lower = new location(exit);
                    lower.x -= 0.75f;
                    lower.z -= 0.75f;
                    location upper = new location(exit);
                    upper.x += 0.75f;
                    upper.z += 0.75f;
                    exit = getGoodLocationAvoidCollidables(1.0f, 1.0f, lower, upper, false, false, 0.5f);
                }
                if (exit == null || !setLocation(actor, exit))
                {
                    return false; // Record home only after actual, successful placement.
                }
                if (stayAboard(self))
                {
                    restoreDeploymentHome(actor);
                    aiSetHomeLocation(actor, getLocation(actor));
                    setObjVar(actor, EXIT_HOME, getLocation(actor)); // Durable placement fence, not forceNoMovement.
                }
                else
                {
                    rememberDeploymentHome(actor, getLocation(actor));
                }
            }
        }
        return true;
    }

    public static void rememberDeploymentHome(obj_id actor, location exit) throws InterruptedException
    {
        if (!hasObjVar(actor, SAVED_HOME))
        {
            setObjVar(actor, SAVED_HOME, aiGetHomeLocation(actor));
            setObjVar(actor, K + "hadForceNoMovement", hasObjVar(actor, "forceNoMovement"));
            if (hasObjVar(actor, "forceNoMovement"))
            {
                setObjVar(actor, K + "savedForceNoMovement", getIntObjVar(actor, "forceNoMovement"));
            }
        }
        setObjVar(actor, EXIT_HOME, exit);
        applyDeploymentHome(actor);
    }

    public static void applyDeploymentHome(obj_id actor) throws InterruptedException
    {
        obj_id site = getObjIdObjVar(actor, K + "owner");
        if (member(site, actor) && stayAboard(site))
        {
            return; // Foot survivors use normal stock movement/tether behavior.
        }
        if (hasObjVar(actor, EXIT_HOME) && (!isIdValid(getMountId(actor)) || parkedDriver(actor)))
        {
            aiSetHomeLocation(actor, getLocationObjVar(actor, EXIT_HOME));
            // Stock creature_combat selects cleanupForTether + pathTo(home),
            // instead of native aiTether's pre-deploy combat-start anchor.
            setObjVar(actor, "forceNoMovement", 1);
        }
    }

    public static boolean parkedDriver(obj_id actor) throws InterruptedException
    {
        obj_id site = getObjIdObjVar(actor, K + "owner");
        if (!member(site, actor) || getIntObjVar(actor, K + "seat") != 0)
        {
            return false;
        }
        obj_id mount = getObjIdObjVar(site, MOUNT);
        String stage = getStringObjVar(site, STAGE);
        return living(actor) && living(mount) && getMountId(actor) == mount && getRiderId(mount) == actor
                && ("deploy".equals(stage) || "combat".equals(stage) || "reboard".equals(stage));
    }

    public int transportVehicleDisabled(obj_id self, dictionary params) throws InterruptedException
    {
        obj_id mount = getObjIdObjVar(self, MOUNT);
        if (params != null && params.getObjId("mount") == mount && owned(self, mount)
                && (isDisabled(mount) || isDead(mount) || hasObjVar(mount, WRECK)))
        {
            wreckTransport(self, params.getObjId("attacker"));
        }
        return SCRIPT_CONTINUE;
    }

    public void wreckTransport(obj_id self, obj_id attacker) throws InterruptedException
    {
        if (stayAboard(self))
        {
            wreckSeatedTransport(self, attacker);
            return;
        }
        obj_id mount = getObjIdObjVar(self, MOUNT);
        if (!owned(self, mount))
        {
            return;
        }
        if (!hasObjVar(mount, WRECK))
        {
            setObjVar(mount, WRECK, true); // Durable before effect or detach callbacks.
            setObjVar(mount, K + "wreckAt", getCalendarTime() + 1);
            setObjVar(mount, K + "wreckAttacker", attacker);
            park(self, false);
            try
            {
                playClientEffectObj(mount, mount_candidate.EXPLOSION, mount, "");
            }
            finally
            {
                dictionary d = new dictionary();
                d.put("mount", mount);
                messageTo(self, "transportVehicleDisabled", d, 1.0f, true);
            }
        }
        // Empty passenger slots before detaching the driver, including a kill
        // during boarding/travel. Existing deployed exit homes remain untouched.
        boolean ready = true;
        for (int seat = 1; seat < 8; seat++)
        {
            if (!exitOccupant(self, seat))
            {
                ready = false;
            }
        }
        if (!ready)
        {
            return;
        }
        obj_id driver = getObjIdArrayObjVar(self, ACTORS)[0];
        if (member(self, driver) && exists(driver))
        {
            if (getMountId(driver) == mount)
            {
                dismountCreature(driver);
                if (getMountId(driver) == mount)
                {
                    return;
                }
            }
            if (living(driver) && !hasObjVar(driver, K + "footPlaced"))
            {
                location origin = getLocation(mount);
                location clear = null;
                for (int side = 0; side < 4 && clear == null; side++)
                {
                    double yaw = Math.toRadians(getYaw(mount) + side * 90.0f);
                    location lower = new location(origin);
                    lower.x += (float)Math.cos(yaw) * profileFloat(self, "wreck_radius") - 0.75f;
                    lower.z -= (float)Math.sin(yaw) * profileFloat(self, "wreck_radius") + 0.75f;
                    location upper = new location(lower);
                    upper.x += 1.5f;
                    upper.z += 1.5f;
                    clear = getGoodLocationAvoidCollidables(1.0f, 1.0f, lower, upper, false, false, 0.5f);
                }
                if (clear == null || !setLocation(driver, clear))
                {
                    return; // Keep wreck and retry; never place inside the hull.
                }
                rememberDeploymentHome(driver, getLocation(driver));
                setObjVar(driver, K + "footPlaced", true);
                obj_id killer = getObjIdObjVar(mount, K + "wreckAttacker");
                if (living(killer) && pvpCanAttack(driver, killer))
                {
                    if (ai_lib.isInCombat(driver))
                    {
                        addHate(driver, killer, 1);
                    }
                    else
                    {
                        startCombat(driver, killer);
                    }
                }
            }
        }
        setObjVar(self, STAGE, "combat");
        if (getCalendarTime() >= getIntObjVar(mount, K + "wreckAt"))
        {
            obj_id cd = getObjIdObjVar(self, DEVICE);
            if (owned(self, cd))
            {
                callable.setCDCallable(cd, null);
                destroyObject(cd);
            }
            removeObjVar(mount, callable.OBJVAR_CALLABLE_CONTROL_DEVICE);
            diagnostic(self, "Destroyed", "mount=" + mount);
            destroyObject(mount); // Survivors now belong to existing terminal loss rules.
        }
    }

    public boolean ejectTransport(obj_id self, String reason) throws InterruptedException
    {
        obj_id mount = getObjIdObjVar(self, MOUNT);
        if (!hasObjVar(self, K + "footCombat"))
        {
            setObjVar(self, K + "footCombat", true);
            setObjVar(self, STAGE, "foot");
            removeObjVar(self, K + "target");
            prepareExit(self, false); // Stop and capture exits, never enter deploy.
            diagnostic(self, "Loss", "reason=" + reason);
        }
        setObjVar(self, STAGE, "foot");
        boolean ready = true;
        for (int seat = 1; seat < 8; seat++)
        {
            if (!exitOccupant(self, seat))
            {
                ready = false;
            }
        }
        if (!ready)
        {
            return false; // Retry individual refused/unplaced passengers.
        }
        obj_id driver = getObjIdArrayObjVar(self, ACTORS)[0];
        if (member(self, driver) && exists(driver))
        {
            if (getMountId(driver) == mount)
            {
                dismountCreature(driver); // Only after every passenger is out.
                if (getMountId(driver) == mount)
                {
                    return false;
                }
            }
            if (living(driver) && !hasObjVar(driver, EXIT_HOME))
            {
                location exit = exitPoint(self, 0);
                location lower = new location(exit);
                lower.x -= 0.75f;
                lower.z -= 0.75f;
                location upper = new location(exit);
                upper.x += 0.75f;
                upper.z += 0.75f;
                location clear = getGoodLocationAvoidCollidables(1.0f, 1.0f, lower, upper, false, false, 0.5f);
                if (clear == null || !setLocation(driver, clear))
                {
                    return false;
                }
                restoreDeploymentHome(driver);
                aiSetHomeLocation(driver, getLocation(driver));
                setObjVar(driver, EXIT_HOME, getLocation(driver));
            }
        }
        return true;
    }

    public void wreckSeatedTransport(obj_id self, obj_id attacker) throws InterruptedException
    {
        obj_id mount = getObjIdObjVar(self, MOUNT);
        if (!owned(self, mount))
        {
            return;
        }
        if (!hasObjVar(mount, WRECK))
        {
            setObjVar(mount, WRECK, true);
            setObjVar(mount, K + "wreckAt", getCalendarTime() + 1);
            playClientEffectObj(mount, mount_candidate.EXPLOSION, mount, "");
            if (living(attacker))
            {
                dictionary d = new dictionary();
                d.put("source", mount);
                d.put("attacker", attacker);
                transportAttacked(self, d);
            }
        }
        if (ejectTransport(self, "vehicle") && getCalendarTime() >= getIntObjVar(mount, K + "wreckAt"))
        {
            obj_id cd = getObjIdObjVar(self, DEVICE);
            if (owned(self, cd))
            {
                callable.setCDCallable(cd, null);
                destroyObject(cd);
            }
            removeObjVar(mount, callable.OBJVAR_CALLABLE_CONTROL_DEVICE);
            diagnostic(self, "Destroyed", "mount=" + mount);
            destroyObject(mount);
        }
    }

    public static void restoreDeploymentHome(obj_id actor) throws InterruptedException
    {
        if (hasObjVar(actor, SAVED_HOME))
        {
            aiSetHomeLocation(actor, getLocationObjVar(actor, SAVED_HOME));
            if (getBooleanObjVar(actor, K + "hadForceNoMovement"))
            {
                setObjVar(actor, "forceNoMovement", getIntObjVar(actor, K + "savedForceNoMovement"));
            }
            else
            {
                removeObjVar(actor, "forceNoMovement");
            }
        }
        removeObjVar(actor, EXIT_HOME);
        removeObjVar(actor, SAVED_HOME);
        removeObjVar(actor, K + "hadForceNoMovement");
        removeObjVar(actor, K + "savedForceNoMovement");
    }

    public boolean unobserved(obj_id self) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        for (obj_id actor : actors)
        {
            if (living(actor))
            {
                obj_id[] players = getPlayerCreaturesInRange(actor, 64.0f);
                if (players != null && players.length > 0)
                {
                    return false;
                }
            }
        }
        obj_id mount = getObjIdObjVar(self, MOUNT);
        obj_id[] players = exists(mount) ? getPlayerCreaturesInRange(mount, 64.0f) : null;
        return players == null || players.length == 0;
    }

    public void updateTransport(obj_id self) throws InterruptedException
    {
        if (row(self) < 0)
        {
            cleanupTransport(self);
            return;
        }
        if (!hasObjVar(self, ACTORS))
        {
            if (getCalendarTime() >= getIntObjVar(self, NEXT))
            {
                spawnTransport(self);
            }
            return;
        }
        if ("retiring".equals(getStringObjVar(self, STAGE)))
        {
            cleanupTransport(self);
            return;
        }
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        obj_id mount = getObjIdObjVar(self, MOUNT);
        if (owned(self, mount) && (isDisabled(mount) || isDead(mount) || hasObjVar(mount, WRECK)))
        {
            wreckTransport(self, getHateTarget(actors[0]));
            return;
        }
        int survivors = 0;
        for (obj_id actor : actors)
        {
            if (member(self, actor) && living(actor))
            {
                survivors++;
            }
        }
        refreshLinks(self);
        boolean combat = inCombat(self);
        String stage = getStringObjVar(self, STAGE);
        if (stayAboard(self))
        {
            for (int seat = 0; seat < actors.length; seat++)
            {
                obj_id actor = actors[seat];
                if (member(self, actor) && isDead(actor))
                {
                    if (seat > 0 && getMountId(actor) == mount)
                    {
                        dismountCreature(actor);
                    }
                    if (!hasObjVar(actor, K + "lossLogged"))
                    {
                        setObjVar(actor, K + "lossLogged", true);
                        diagnostic(self, "Loss", "actor=" + actor + " seat=" + seat);
                    }
                }
            }
            if (hasObjVar(self, K + "footCombat") || !living(actors[0]) || !living(mount)
                    || !exists(getObjIdObjVar(self, DEVICE)))
            {
                boolean out = ejectTransport(self, !living(actors[0]) ? "driver" : "auxiliary");
                if (out && !combat && (survivors == 0 || unobserved(self)))
                {
                    retire(self, "losses");
                }
            }
            else
            {
                updateSeatedCombat(self);
            }
            return; // Passenger deaths alone never trigger the deploy minimum.
        }
        boolean terminal = !living(actors[0]) || !living(mount) || survivors < MIN_OCCUPANTS
                || !exists(getObjIdObjVar(self, DEVICE));
        if (("patrol".equals(stage) || "board".equals(stage) || "reboard".equals(stage))
                && (combat || terminal))
        {
            beginDeploy(self);
            stage = getStringObjVar(self, STAGE);
        }
        if ("seeking".equals(stage))
        {
            int s = getIntObjVar(self, K + "stop");
            location target = new location(dataTableGetFloat(STOPS, s, "x"), dataTableGetFloat(STOPS, s, "y"),
                    dataTableGetFloat(STOPS, s, "z"), getLocation(self).area);
            boolean arrived = exists(mount) && getDistance(mount, target) <= 1.0f;
            if (arrived || terminal || getCalendarTime() >= getIntObjVar(self, K + "deadline"))
            {
                park(self, arrived);
            }
            return;
        }
        if ("deploy".equals(stage))
        {
            exitOne(self);
            return;
        }
        if (combat)
        {
            removeObjVar(self, K + "calmSince");
            return;
        }
        if (terminal)
        {
            if (survivors == 0 || unobserved(self))
            {
                retire(self, "losses");
            }
            return;
        }
        if ("board".equals(stage) || "reboard".equals(stage))
        {
            if ("board".equals(stage) && getCalendarTime() >= getIntObjVar(self, K + "deadline"))
            {
                retire(self, "boardingTimeout");
            }
            else
            {
                boardOne(self);
            }
        }
        else if ("combat".equals(stage))
        {
            if (!hasObjVar(self, K + "calmSince"))
            {
                setObjVar(self, K + "calmSince", getCalendarTime());
            }
            if (getCalendarTime() - getIntObjVar(self, K + "calmSince") >= 10)
            {
                beginBoard(self, true);
            }
        }
        else if ("patrol".equals(stage) && !allAboard(self))
        {
            beginDeploy(self); // Forced dismount is not an orphaned passenger.
        }
    }

    public void cleanupTransport(obj_id self) throws InterruptedException
    {
        obj_id[] actors = getObjIdArrayObjVar(self, ACTORS);
        if (actors == null)
        {
            return;
        }
        obj_id mount = getObjIdObjVar(self, MOUNT);
        obj_id cd = getObjIdObjVar(self, DEVICE);
        for (int i = 1; i <= actors.length; i++)
        {
            obj_id actor = actors[i % actors.length]; // Passengers before driver.
            if (member(self, actor))
            {
                utils.removeScriptVar(actor, ai_lib.ALLY_LIST);
                if (getMountId(actor) == mount)
                {
                    dismountCreature(actor);
                }
                if (!isDead(actor))
                {
                    destroyObject(actor); // Stock corpses/loot are left to stock cleanup.
                }
            }
        }
        if (owned(self, cd))
        {
            callable.setCDCallable(cd, null);
            destroyObject(cd);
        }
        if (owned(self, mount))
        {
            removeObjVar(mount, callable.OBJVAR_CALLABLE_CONTROL_DEVICE);
            destroyObject(mount);
        }
        removeObjVar(self, ACTORS);
        removeObjVar(self, MOUNT);
        removeObjVar(self, DEVICE);
    }

    public void retire(obj_id self, String reason) throws InterruptedException
    {
        setObjVar(self, STAGE, "retiring");
        int r = row(self);
        int delay = r < 0 ? 180 : Math.max(1, dataTableGetInt(encounter_site.TABLE, r, "respawn_seconds"));
        setObjVar(self, NEXT, getCalendarTime() + delay);
        diagnostic(self, "Retire", "reason=" + reason + " delay=" + delay);
        cleanupTransport(self);
    }

    public int OnDestroy(obj_id self) throws InterruptedException
    {
        setObjVar(self, STAGE, "retiring");
        cleanupTransport(self);
        return SCRIPT_CONTINUE;
    }
}
