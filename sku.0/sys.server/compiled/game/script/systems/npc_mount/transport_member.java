package script.systems.npc_mount;

import script.*;
import script.combat_engine.combat_data;
import script.combat_engine.weapon_data;
import script.library.*;

public class transport_member extends seated_combat
{
    public int OnAttach(obj_id self) throws InterruptedException
    {
        if (hasScript(self, "ai.creature_combat"))
        {
            detachScript(self, "ai.creature_combat");
        }
        ai_lib.setDefaultCalmBehavior(self, ai_lib.BEHAVIOR_SENTINEL);
        transport_site.applyDeploymentHome(self);
        driverWeapon(self);
        return SCRIPT_CONTINUE;
    }

    public static void attacked(obj_id self, obj_id attacker) throws InterruptedException
    {
        obj_id site = getObjIdObjVar(self, transport_site.K + "owner");
        if (transport_site.member(site, self))
        {
            dictionary d = new dictionary();
            d.put("source", self);
            d.put("attacker", attacker);
            messageTo(site, "transportAttacked", d, 0.0f, true);
        }
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        obj_id site = getObjIdObjVar(self, transport_site.K + "owner");
        if (!transport_site.member(site, self) && !isDead(self))
        {
            destroyObject(self);
            return SCRIPT_OVERRIDE;
        }
        return OnAttach(self);
    }

    public int OnEnteredCombat(obj_id self) throws InterruptedException
    {
        utils.removeScriptVar(self, transport_site.K + "attackReached");
        utils.removeScriptVar(self, transport_site.K + "shotDispatch");
        transport_site.applyDeploymentHome(self);
        attacked(self, getHateTarget(self));
        int result = super.OnEnteredCombat(self);
        driverWeapon(self);
        return result;
    }

    public int OnExitedCombat(obj_id self) throws InterruptedException
    {
        utils.removeScriptVarTree(self, transport_site.K + "seededAttacker");
        transport_site.applyDeploymentHome(self);
        return super.OnExitedCombat(self);
    }

    public int OnDefenderCombatAction(obj_id self, obj_id attacker, obj_id weapon, int result) throws InterruptedException
    {
        attacked(self, attacker);
        return SCRIPT_CONTINUE;
    }

    public int OnCreatureDamaged(obj_id self, obj_id attacker, obj_id weapon, int[] damage) throws InterruptedException
    {
        attacked(self, attacker); // Capture before stock agro links or hate cleanup.
        return super.OnCreatureDamaged(self, attacker, weapon, damage);
    }

    public int OnIncapacitated(obj_id self, obj_id killer) throws InterruptedException
    {
        attacked(self, killer);
        return super.OnIncapacitated(self, killer);
    }

    public int OnDeath(obj_id self, obj_id killer, obj_id corpseId) throws InterruptedException
    {
        attacked(self, killer);
        return SCRIPT_CONTINUE;
    }

    public int OnHateTargetChanged(obj_id self, obj_id target) throws InterruptedException
    {
        int result = super.OnHateTargetChanged(self, target);
        mounted_attacks.clearMountedPersonalLookAt(self);
        return result;
    }

    public void selectWeapon(obj_id target) throws InterruptedException
    {
        if (!mounted_attacks.stowPersonalWeapon(getSelf()))
        {
            super.selectWeapon(target);
        }
    }

    public int OnAiPrimaryWeaponEquipped(obj_id self, obj_id weapon) throws InterruptedException
    {
        int result = super.OnAiPrimaryWeaponEquipped(self, weapon);
        mounted_attacks.stowPersonalWeapon(self);
        return result;
    }

    public int OnAiSecondaryWeaponEquipped(obj_id self, obj_id weapon) throws InterruptedException
    {
        int result = super.OnAiSecondaryWeaponEquipped(self, weapon);
        mounted_attacks.stowPersonalWeapon(self);
        return result;
    }

    public void attack(obj_id target) throws InterruptedException
    {
        obj_id self = getSelf();
        if (isIdValid(getMountId(self)))
        {
            if (!utils.hasScriptVar(self, transport_site.K + "attackReached"))
            {
                utils.setScriptVar(self, transport_site.K + "attackReached", getGameTime());
            }
            if (canFireSeated(self, target)
                    && getCooldownTimeLeft(self, getStringCrc("defaultattack")) <= 0.0f
                    && getGameTime() >= utils.getFloatScriptVar(self, transport_site.K + "nextShot"))
            {
                // Reuse the existing server-only mounted command and stock
                // rangedShot action. Never also queue a foot/default attack.
                queueCommand(self, getStringCrc(mounted_rider.COMMAND_NPC_MOUNTED_SHOT.toLowerCase()),
                        target, "", COMMAND_PRIORITY_DEFAULT);
            }
            return;
        }
        driverWeapon(self);
        super.attack(target);
    }

    public boolean driverWeapon(obj_id self) throws InterruptedException
    {
        obj_id site = getObjIdObjVar(self, transport_site.K + "owner");
        if (!transport_site.member(site, self) || transport_site.stayAboard(site)
                || !mounted_attacks.shot(self)
                || getIntObjVar(self, transport_site.K + "seat") != 0
                || !transport_site.living(self))
        {
            return false;
        }
        obj_id pistol = getObjIdObjVar(self, transport_site.K + "pistol");
        if (!isIdValid(pistol) || !exists(pistol))
        {
            int row = transport_site.profile(site);
            if (row < 0)
            {
                return false;
            }
            obj_id stock = aiGetSecondaryWeapon(self);
            if (!isIdValid(stock) || !exists(stock))
            {
                return false;
            }
            pistol = createObject(dataTableGetString(transport_site.PROFILES, row, "driver_weapon"),
                    utils.getInventoryContainer(self), "");
            if (!isIdValid(pistol))
            {
                return false;
            }
            // Preserve the stock imperial_trooper's level-scaled secondary
            // damage/speed, rather than giving an NPC player-crafted damage.
            dictionary data = weapons.getWeaponDat(pistol);
            if (data != null)
            {
                weapons.setWeaponAttributes(pistol, data, 1.0f);
            }
            setWeaponAttackSpeed(pistol, getWeaponAttackSpeed(stock));
            setWeaponMinDamage(pistol, getWeaponMinDamage(stock));
            setWeaponMaxDamage(pistol, getWeaponMaxDamage(stock));
            weapons.setWeaponData(pistol);
            setObjVar(pistol, "isCreatureWeapon", 1);
            utils.setScriptVar(pistol, "isCreatureWeapon", 1);
            setObjVar(self, transport_site.K + "pistol", pistol);
        }
        if (getCurrentWeapon(self) != pistol)
        {
            aiUnEquipWeapons(self);
            if (!equip(pistol, self) || !setCurrentWeapon(self, pistol))
            {
                return false;
            }
        }
        return true;
    }

    public boolean canFirePistol(obj_id self, obj_id target) throws InterruptedException
    {
        obj_id site = getObjIdObjVar(self, transport_site.K + "owner");
        String stage = getStringObjVar(site, transport_site.STAGE);
        if (!transport_site.parkedDriver(self) || !("deploy".equals(stage) || "combat".equals(stage))
                || !ai_lib.isInCombat(self) || aiIsTethered(self) || !transport_site.living(target)
                || !pvpCanAttack(self, target) || !driverWeapon(self)
                || combat.canPerformAction(mounted_rider.ACTION_RANGED_SHOT, self) != combat.ACTION_SUCCESS)
        {
            return false;
        }
        range_info range = aiGetWeaponRangeInfo(getCurrentWeapon(self));
        return getDistance(self, target) < range.maxRange && canSee(self, target);
    }

    public boolean canFireSeated(obj_id self, obj_id target) throws InterruptedException
    {
        if (!mounted_attacks.shot(self))
        {
            return false;
        }
        if (!isIdValid(seatedCombatDriver(self)))
        {
            return canFirePistol(self, target); // Retain parked deploy-mode driver.
        }
        return seatedFireRefusal(self, target) == null;
    }

    public obj_id seatedCombatDriver(obj_id actor) throws InterruptedException
    {
        if (!transport_site.seatedStayAboard(actor))
        {
            return null;
        }
        obj_id mount = getMountId(actor);
        obj_id driver = getRiderId(mount);
        return transport_site.living(driver) && transport_site.validTransportSeat(driver, mount, false) ? driver : null;
    }

    public float seatedCombatDistance(obj_id actor, obj_id target) throws InterruptedException
    {
        obj_id driver = seatedCombatDriver(actor);
        return getDistance(isIdValid(driver) ? driver : actor, target);
    }

    public boolean isInAttackRange(obj_id attacker, obj_id target, combat_data actionData, weapon_data weaponData, boolean verbose) throws InterruptedException
    {
        obj_id driver = seatedCombatDriver(attacker);
        if (!isIdValid(driver) || driver == attacker)
        {
            return super.isInAttackRange(attacker, target, actionData, weaponData, verbose);
        }
        // Stock damage precheck is an inherited instance call on this adapter.
        // Keep stock range policy and the passenger's modifiers/weapon data;
        // only the distance origin changes. NPC rejection needs no player spam.
        float dist = getDistance(driver, target);
        if (dist < 0.0f || (dist > combat_engine.getMaxCombatRange() && actionData.ignore_distance == 0))
        {
            return false;
        }
        float adjustMax = 0.0f;
        if (actionData.overloadWeaponType == WEAPON_TYPE_THROWN)
        {
            weaponData.maxRange = cybernetic.getThrowRangeMod(attacker, weaponData.maxRange);
        }
        else if (combat.getWeaponCategory(weaponData.weaponType) == combat.RANGED_WEAPON)
        {
            weaponData.maxRange = cybernetic.getRangedRangeMod(attacker, weaponData.maxRange);
        }
        else
        {
            adjustMax = 6.0f;
        }
        weaponData.maxRange += getSkillStatisticModifier(attacker, "expertise_range_bonus_" + weaponData.weaponType);
        if (actionData.maxRange > 0)
        {
            weaponData.maxRange = actionData.maxRange;
        }
        weaponData.maxRange += getSkillStatisticModifier(attacker, "expertise_range_line_" + actionData.specialLine);
        return actionData.ignore_distance != 0 || dist <= weaponData.maxRange + adjustMax;
    }

    public String seatedFireRefusal(obj_id self, obj_id target) throws InterruptedException
    {
        if (!mounted_attacks.shot(self))
        {
            return "personalAttacksDisabled";
        }
        obj_id site = getObjIdObjVar(self, transport_site.K + "owner");
        obj_id weapon = getCurrentWeapon(self);
        if (hasObjVar(site, transport_site.K + "footCombat"))
        {
            return "footCombat";
        }
        if (!ai_lib.isInCombat(self))
        {
            return "notInCombat";
        }
        if (aiIsTethered(self))
        {
            return "tethered";
        }
        if (!transport_site.living(target) || !pvpCanAttack(self, target))
        {
            return "invalidTarget";
        }
        if (!isIdValid(weapon) || !exists(weapon))
        {
            return "noWeapon";
        }
        if (combat.getWeaponCategory(getWeaponType(weapon)) != combat.RANGED_WEAPON)
        {
            return "notRanged";
        }
        int action = combat.canPerformAction(mounted_rider.ACTION_RANGED_SHOT, self);
        if (action != combat.ACTION_SUCCESS)
        {
            return "action_" + action;
        }
        range_info range = aiGetWeaponRangeInfo(weapon);
        float distance = seatedCombatDistance(self, target);
        if (distance < 0.0f || distance >= range.maxRange)
        {
            return "range";
        }
        return canSee(seatedCombatDriver(self), target) ? null : "los";
    }

    public int transportCombatDiagnostic(obj_id self, dictionary params) throws InterruptedException
    {
        obj_id site = getObjIdObjVar(self, transport_site.K + "owner");
        if (params == null || !transport_site.member(site, self) || !transport_site.living(self)
                || params.getInt("serial") != getIntObjVar(site, transport_site.K + "serial")
                || params.getInt("probe") != utils.getIntScriptVar(site, transport_site.K + "combatProbe")
                || utils.getIntScriptVar(self, transport_site.K + "reportedProbe") == params.getInt("probe"))
        {
            return SCRIPT_CONTINUE;
        }
        utils.setScriptVar(self, transport_site.K + "reportedProbe", params.getInt("probe"));
        obj_id target = params.getObjId("target");
        obj_id[] targets = getHateList(self);
        boolean hasHate = false;
        if (targets != null)
        {
            for (obj_id hated : targets)
            {
                hasHate = hasHate || hated == target;
            }
        }
        boolean seated = isIdValid(seatedCombatDriver(self));
        String refusal = seated ? seatedFireRefusal(self, target) : "notSeated";
        obj_id weapon = getCurrentWeapon(self);
        transport_site.diagnostic(site, "CrewCombat", "actor=" + self
                + " seat=" + getIntObjVar(self, transport_site.K + "seat") + " target=" + target
                + " hadHate=" + params.getString("hadHate") + " wasInCombat=" + params.getString("wasInCombat")
                + " hasHate=" + hasHate + " hate=" + getHate(self, target) + " hateTarget=" + getHateTarget(self)
                + " inCombat=" + ai_lib.isInCombat(self) + " posture=" + getPosture(self)
                + " lastFrame=" + utils.getIntScriptVar(self, "creature_combat.lastCombatFrame")
                + " now=" + getGameTime() + " queueSince=" + utils.getIntScriptVar(self, "creature_combat.commandQueueTime")
                + " attackReached=" + utils.getIntScriptVar(self, transport_site.K + "attackReached")
                + " shotDispatch=" + utils.getStringScriptVar(self, transport_site.K + "shotDispatch")
                + " fireRefusal=" + (refusal == null ? "none" : refusal)
                + " distance=" + seatedCombatDistance(self, target)
                + " positionSource=" + (seated ? "driver" : "rider_object")
                + " weaponMaxRange=" + (isIdValid(weapon) && exists(weapon) ? aiGetWeaponRangeInfo(weapon).maxRange : -1.0f)
                + " cooldown=" + getCooldownTimeLeft(self, getStringCrc("defaultattack"))
                + " nextShot=" + utils.getFloatScriptVar(self, transport_site.K + "nextShot"));
        return SCRIPT_CONTINUE;
    }

    public int npcMountedShot(obj_id self, obj_id target, String params, float defaultTime) throws InterruptedException
    {
        if (!canFireSeated(self, target)
                || getCooldownTimeLeft(self, getStringCrc("defaultattack")) > 0.0f
                || getGameTime() < utils.getFloatScriptVar(self, transport_site.K + "nextShot"))
        {
            utils.setScriptVar(self, transport_site.K + "shotDispatch", "guardRefused");
            return SCRIPT_OVERRIDE;
        }
        if (!combatStandardAction(mounted_rider.ACTION_RANGED_SHOT, self, target, params, "", ""))
        {
            utils.setScriptVar(self, transport_site.K + "shotDispatch", "combatStandardActionFalse");
            return SCRIPT_OVERRIDE;
        }
        utils.setScriptVar(self, transport_site.K + "shotDispatch", "damageDispatched");
        // Existing command defaultTime is one second; reject duplicate queued
        // dispatches without issuing another damage action or another bolt.
        utils.setScriptVar(self, transport_site.K + "nextShot", getGameTime() + 1.0f);
        boolean seated = transport_site.seatedStayAboard(self);
        if ((!seated && !transport_site.parkedDriver(self)) || !exists(target))
        {
            return SCRIPT_CONTINUE; // Synchronous driver death/detach: no late bolt.
        }
        obj_id site = getObjIdObjVar(self, transport_site.K + "owner");
        obj_id mount = getObjIdObjVar(site, transport_site.MOUNT);
        obj_id anchor = getClosestPlayer(getLocation(mount));
        if (isIdValid(anchor) && exists(anchor) && isPlayer(anchor) && getDistance(mount, anchor) <= 128.0f)
        {
            int row = transport_site.profile(site);
            String projectile = dataTableGetString(transport_site.PROFILES, row, "projectile_template");
            String hardpoint = dataTableGetString(transport_site.PROFILES, row, "driver_hardpoint");
            if (seated)
            {
                // ProjectileManager accepts a shared weapon template, not a
                // bespoke projectile. Match the stock-selected equipped gun.
                String weapon = getTemplateName(getCurrentWeapon(self));
                int slash = weapon.lastIndexOf('/');
                projectile = weapon.substring(0, slash + 1) + "shared_" + weapon.substring(slash + 1);
                int seat = getIntObjVar(self, transport_site.K + "seat");
                hardpoint = seat == 0 ? "player" : "passenger_" + seat;
            }
            createClientProjectileObjectToObject(anchor,
                    projectile, mount, hardpoint, target, "root",
                    dataTableGetFloat(transport_site.PROFILES, row, "projectile_speed"), 3.0f, false, 0, 0, 0, 0);
        }
        return SCRIPT_CONTINUE; // A missing spectator never cancels normal damage.
    }

    public void move(obj_id target) throws InterruptedException
    {
        if (isIdValid(getMountId(getSelf())))
        {
            return; // Only the egg may move the driver until everyone is out.
        }
        super.move(target);
    }
}
