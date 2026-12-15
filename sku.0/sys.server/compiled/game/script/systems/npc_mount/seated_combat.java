package script.systems.npc_mount;

import script.*;
import script.ai.*;
import script.library.*;
import java.util.Vector;

// Inherited by transport_member, never attached separately. These two stock
// methods have no movement hook. Keep their bookkeeping/target retry verbatim,
// changing only the two home-return branches for validated stay-aboard crew.
public class seated_combat extends script.ai.creature_combat
{
    public int OnExitedCombat(obj_id self) throws InterruptedException
    {
        if (!isIdValid(self) || !exists(self))
        {
            return SCRIPT_CONTINUE;
        }
        clog("OnExitedCombat() ----- unit(" + self + ":" + getName(self) + ")");
        ai_combat_target.clearTargetList();
        ai_combat_damage.clearAttackerList();
        ai_combat_movement.aiClearMoveMode();
        ai_combat_assist.clearNoAssistCall();
        setLookAtTarget(self, null);
        utils.removeScriptVarTree(self, "me_evasion");
        if (!beast_lib.isBeast(self))
        {
            ai_lib.resetCombatTriggerVolumes();
            float healthRegenMod = hasObjVar(self, "regen_mod.health") ? getFloatObjVar(self, "regen_mod.health") : 1.0f;
            float actionRegenMod = hasObjVar(self, "regen_mod.action") ? getFloatObjVar(self, "regen_mod.action") : 1.0f;
            float healthRegen = (getMaxAttrib(self, HEALTH) / 10.0f) * healthRegenMod;
            float actionRegen = (getMaxAttrib(self, ACTION) / 10.0f) * actionRegenMod;
            setRegenRate(self, HEALTH, (int)healthRegen);
            setRegenRate(self, ACTION, (int)actionRegen);
        }
        else
        {
            int healthRegen = 150;
            int actionRegen = 10;
            obj_id master = getMaster(self);
            int expertiseRegen = 0;
            if (isIdValid(master) && exists(master))
            {
                expertiseRegen = getEnhancedSkillStatisticModifierUncapped(master, "expertise_bm_pet_regen");
            }
            if (expertiseRegen > 0)
            {
                actionRegen += (int)(actionRegen * (expertiseRegen / 100.0f));
                healthRegen += (int)(healthRegen * (expertiseRegen / 100.0f));
            }
            setRegenRate(self, HEALTH, healthRegen);
            setRegenRate(self, ACTION, actionRegen);
            if (stealth.canBeastStealth(self))
            {
                stealth.makeBeastInvisible(getMaster(self), "appearance/pt_smoke_puff.prt");
            }
        }
        if (!ai_lib.isAiDead(self))
        {
            if (posture.isKnockedDown(self))
            {
                queueCommand(self, (-1322133240), self, "", COMMAND_PRIORITY_DEFAULT);
            }
            else if (!posture.isStanding(self))
            {
                posture.stand(self);
            }
            if (!beast_lib.isBeast(self))
            {
                if (pet_lib.isPet(self))
                {
                    messageTo(self, "postCombatPathHome", null, 1, false);
                }
                else
                {
                    if (transport_site.seatedStayAboard(self))
                    {
                        cleanupForTether(self);
                    }
                    else if (!hasObjVar(self, "forceNoMovement"))
                    {
                        aiTether(self);
                    }
                    else
                    {
                        cleanupForTether(self);
                        pathTo(self, aiGetHomeLocation(self));
                    }
                }
            }
        }
        bumpSession(self);
        trial.bumpSession(self, combat.PERSIST_COMBAT);
        messageTo(self, "ai_assist_check", null, 0.25f, false);
        return SCRIPT_CONTINUE;
    }

    public void doCombatFrame() throws InterruptedException
    {
        final obj_id self = getSelf();
        final obj_id target = getBestTarget(self);
        int lastFrame = utils.getIntScriptVar(self, "creature_combat.lastCombatFrame");
        utils.setScriptVar(self, "creature_combat.lastCombatFrame", getGameTime());
        if (getState(self, STATE_COVER) == 1)
        {
            stealth.makeCreatureVisible(self);
        }
        if (utils.hasScriptVar(self, "petIgnoreAttacks"))
        {
            return;
        }
        if (!isIdValid(target))
        {
            obj_id[] haters = getHateList(self);
            if (haters != null && haters.length > 0 && !utils.hasScriptVar(self, "hateListRetry"))
            {
                Vector goodIds = new Vector();
                goodIds.setSize(0);
                for (obj_id hater : haters) {
                    if (isIdValid(hater) && exists(hater)) {
                        utils.addElement(goodIds, hater);
                    }
                }
                if (goodIds != null & goodIds.size() > 0)
                {
                    int targetIndex = rand(0, goodIds.size() - 1);
                    forceHateTarget(self, ((obj_id)goodIds.get(targetIndex)));
                    utils.setScriptVar(self, "hateListRetry", 1);
                    doCombatFrame();
                }
            }
            if (utils.hasScriptVar(self, "hateListRetry"))
            {
                utils.removeScriptVar(self, "hateListRetry");
            }
            if (beast_lib.isBeast(self))
            {
                obj_id master = getMaster(self);
                if (isIdValid(master) && master.isLoaded())
                {
                    beast_lib.beastFollowTarget(self, master);
                }
                else
                {
                    aiSetHomeLocation(self, getLocation(self));
                }
                return;
            }
            if (pet_lib.isPet(self))
            {
                messageTo(self, "postCombatPathHome", null, 1, false);
                return;
            }
            if (transport_site.seatedStayAboard(self))
            {
                cleanupForTether(self);
            }
            else if (!hasObjVar(self, "forceNoMovement"))
            {
                aiTether(self);
            }
            else
            {
                cleanupForTether(self);
                pathTo(self, aiGetHomeLocation(self));
            }
            return;
        }
        boolean checkVE = isIdValid(target) && exists(target) && isIdValid(self) && exists(self);
        if (!storyteller.storytellerCombatCheck(self, target))
        {
            if (checkVE)
            {
                removeHateTarget(self, target);
            }
            return;
        }
        if (getState(target, STATE_FEIGN_DEATH) == 1)
        {
            if (checkVE)
            {
                removeHateTarget(self, target);
            }
            return;
        }
        else if (!ai_combat_target.isValidTarget(target))
        {
            if (checkVE)
            {
                removeHateTarget(self, target);
            }
            return;
        }
        final boolean targetCovered = stealth.hasInvisibleBuff(target);
        final boolean targetProne = posture.isProne(target);
        final int freeShotCount = targetCovered ? 3 : (targetProne ? 1 : 0);
        deltadictionary dict = self.getScriptVars();
        if (!dict.getBoolean("ai.combat.cover.foundTarget"))
        {
            if ((getCombatDuration(self) > 10) || (freeShotCount == 0) || (ai_combat_damage.getAttackCount(target) > freeShotCount))
            {
                if (freeShotCount > 0 && !hasScript(self, "systems.dungeon_sequencer.ai_controller"))
                {
                    showFlyText(self, new string_id("npc_reaction/flytext", "threaten"), 2.0f, colors.ORANGERED);
                }
                dict.put("ai.combat.cover.foundTarget", true);
            }
        }
        int combatRound = utils.getIntScriptVar(self, "aiCombatRoundCounter");
        combatRound++;
        utils.setScriptVar(self, "aiCombatRoundCounter", combatRound);
        selectWeapon(target);
        final boolean commandQueueClear = (getCurrentCommand(self) == 0);
        if (commandQueueClear)
        {
            utils.removeScriptVar(self, "creature_combat.commandQueueTime");
            if (posture.isKnockedDown(self))
            {
                final int knockDownTime = dict.getInt("ai.combat.knockdown_time");
                if ((getGameTime() - knockDownTime) > aiGetKnockDownRecoveryTime(self))
                {
                    queueCommand(self, (-1322133240), self, "", COMMAND_PRIORITY_DEFAULT);
                }
            }
            else if (!posture.isStanding(self))
            {
                posture.stand(self);
            }
            else
            {
                if (dict.getBoolean("ai.combat.cover.foundTarget"))
                {
                    attack(target);
                }
            }
        }
        else
        {
            if (!utils.hasScriptVar(self, "creature_combat.commandQueueTime"))
            {
                utils.setScriptVar(self, "creature_combat.commandQueueTime", getGameTime());
            }
            else
            {
                int time = utils.getIntScriptVar(self, "creature_combat.commandQueueTime");
                if (getGameTime() - time > 2)
                {
                    clearCombatActions();
                }
            }
        }
        move(target);
    }
}
