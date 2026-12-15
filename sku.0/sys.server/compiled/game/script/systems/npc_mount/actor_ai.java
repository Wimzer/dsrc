package script.systems.npc_mount;

import script.*;
import script.ai.ai_aggro;
import script.ai.ai_combat_assist;
import script.library.*;

// Feature actors retain stock AI, but own the guard and mount exceptions.
// Install synchronously after create, before any other feature actor script.
public class actor_ai extends script.ai.ai
{
    public static final String SCRIPT = "systems.npc_mount.actor_ai";

    public static boolean install(obj_id actor) throws InterruptedException
    {
        if (!hasScript(actor, SCRIPT))
        {
            attachScript(actor, SCRIPT);
        }
        if (!hasScript(actor, SCRIPT))
        {
            return false;
        }
        if (hasScript(actor, "ai.ai"))
        {
            detachScript(actor, "ai.ai");
        }
        return !hasScript(actor, "ai.ai");
    }

    public int OnAttach(obj_id self) throws InterruptedException
    {
        // createCreature already ran ai.ai.OnAttach. Do not reset home, AI,
        // trigger volumes or equipment a second time during the replacement.
        return SCRIPT_CONTINUE;
    }

    public int OnAboutToBeTransferred(obj_id self, obj_id destContainer, obj_id transferer) throws InterruptedException
    {
        // Preserve the independent stock vehicle-niche refusal.
        if (ai_lib.aiGetNiche(self) != NICHE_VEHICLE
                && mounted_rider.isMountTransferAllowed(self, destContainer, transferer))
        {
            return SCRIPT_CONTINUE;
        }
        return super.OnAboutToBeTransferred(self, destContainer, transferer);
    }

    public int OnObjectMenuRequest(obj_id self, obj_id player, menu_info mi) throws InterruptedException
    {
        if (mounted_rider.isValidMountedContainment(self, getContainedBy(self)))
        {
            return SCRIPT_CONTINUE;
        }
        return super.OnObjectMenuRequest(self, player, mi);
    }

    // Stock handlers with only the former site-member guard predicates moved
    // here. Keep the surrounding acquisition/assist policy, including faction,
    // social, pet and Storyteller handling, rather than reclassifying actors.
    public int OnTriggerVolumeEntered(obj_id self, String volumeName, obj_id breacher) throws InterruptedException
    {
        if (utils.hasScriptVar(self, "petBeingInitialized"))
        {
            LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") self(" + self + ":" + getName(self) + ") PET BEING INITIALIZED");
            return SCRIPT_CONTINUE;
        }
        if (!isMob(breacher))
        {
            LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") SCRIPT_CONTINUE - The breacher is not a mob");
            return SCRIPT_CONTINUE;
        }
        if (breacher == self)
        {
            LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") SCRIPT_CONTINUE - The breacher == self");
            return SCRIPT_CONTINUE;
        }
        if (ai_lib.isAiDead(self))
        {
            LOGC(aiLoggingEnabled(self), "debug_ai", "WARNING: ai::OnTriggerVolumeEntered(" + volumeName + ") self(" + self + ":" + getName(self) + ") I AM DEAD");
            return SCRIPT_CONTINUE;
        }
        if (beast_lib.isBeast(self) && (!beast_lib.getBeastDefensive(self) || !hasCommand(getMaster(self), beast_lib.BM_COMMAND_ATTACK)))
        {
            return SCRIPT_CONTINUE;
        }
        LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") self(" + self + ":" + getName(self) + ") radius(" + getTriggerVolumeRadius(self, volumeName) + ") breacher(" + breacher + ":" + getName(breacher) + ")");
        final boolean breacherIsAPlayer = isPlayer(breacher);
        if (volumeName.equals(ai_lib.ALERT_VOLUME_NAME))
        {
            if (breacherIsAPlayer && !ai_lib.isMonster(self))
            {
                ai_lib.greet(self, breacher);
            }
            if (hasTriggerVolume(self, ai_lib.AGGRO_VOLUME_NAME))
            {
                boolean aggro = false;
                if (pvpIsEnemy(self, breacher))
                {
                    LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") Breacher is a threat (pvp enemy)");
                    aggro = true;
                }
                else
                {
                    if (breacherIsAPlayer)
                    {
                        final int factionStatus = factions.getFactionStatus(self, breacher);
                        if (factionStatus == factions.STATUS_ENEMY)
                        {
                            LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") Player breacher is a threat (faction enemy)");
                            aggro = true;
                        }
                        else if ((factionStatus == factions.STATUS_NEUTRAL) && aiIsAggressive(self))
                        {
                            LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") Player breacher is a threat (faction neutral, I am aggressive)");
                            aggro = true;
                        }
                        else if (pvpGetAlignedFaction(self) != 0)
                        {
                            LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") Player breacher is a NOT currently a threat (but could be with faction alignment change)");
                            aggro = true;
                        }
                        else
                        {
                            LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") Player breacher is a NOT a threat");
                        }
                    }
                    else
                    {
                        if (aiIsGuard(self))
                        {
                            final String breacherFaction = factions.getFaction(breacher);
                            if ((breacherFaction != null) && (breacherFaction.equals("townsperson") || breacherFaction.equals("ImperialCitizen") || breacherFaction.equals("RebelCitizen")))
                            {
                                LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") guard: AI breacher is a NOT a threat (townsperson)");
                            }
                            else
                            {
                                if (ai_lib.isSameSocialGroup(self, breacher))
                                {
                                    LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") guard: AI breacher is NOT a threat (same social group)");
                                }
                                else if (pet_lib.isPet(breacher) || beast_lib.isBeast(breacher))
                                {
                                    LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") guard: AI breacher is NOT a threat (pet)");
                                }
                                else
                                {
                                    if (ai_lib.isAnimal(breacher) && !script.systems.npc_mount.squad_binding.siteMember(self))
                                    {
                                        String creatureType = getStringObjVar(self, "creature_type");
                                        if (creatureType.startsWith("gcw_city"))
                                        {
                                            LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") guard: AI breacher is NOT a threat 										(gcw_city_invasion npc)");
                                        }
                                        else
                                        {
                                            LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") guard: AI breacher is a threat (animal)");
                                            aggro = true;
                                        }
                                    }
                                    else if (factions.getFactionStatus(self, breacher) == factions.STATUS_ENEMY)
                                    {
                                        LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") guard: AI breacher is a threat (factional enemy)");
                                        aggro = true;
                                    }
                                    else if (hasAttributeAttained(breacher, attrib.THUG) && !script.systems.npc_mount.squad_binding.siteMember(self))
                                    {
                                        LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") guard: AI breacher is a threat (thug)");
                                        aggro = true;
                                    }
                                    else
                                    {
                                        LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") guard: AI breacher is NOT a threat");
                                    }
                                }
                            }
                        }
                        else
                        {
                            if (ai_lib.isSameSocialGroup(self, breacher))
                            {
                                LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") AI breacher is NOT a threat (same social group)");
                            }
                            else
                            {
                                final int factionStatus = factions.getFactionStatus(self, breacher);
                                if (factionStatus == factions.STATUS_ENEMY)
                                {
                                    LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") AI breacher is a threat (factional enemy)");
                                    aggro = true;
                                }
                                else
                                {
                                    LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") AI breacher is NOT a threat");
                                }
                            }
                        }
                    }
                }
                if (hasObjVar(self, "storytellerid"))
                {
                    if (!utils.hasScriptVar(breacher, "storytellerid"))
                    {
                        LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") Player breacher is a NOT a member of my Story");
                        aggro = false;
                    }
                    else
                    {
                        if (getObjIdObjVar(self, "storytellerid") != utils.getObjIdScriptVar(breacher, "storytellerid"))
                        {
                            LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnTriggerVolumeEntered(" + volumeName + ") Player breacher is a NOT a member of my Story (but he is a member of another Story)");
                            aggro = false;
                        }
                    }
                }
                if (aggro)
                {
                    addTriggerVolumeEventSource(ai_lib.AGGRO_VOLUME_NAME, breacher);
                }
            }
        }
        else if (volumeName.equals(ai_lib.AGGRO_VOLUME_NAME))
        {
            if (!isPlayer(breacher))
            {
                ai_aggro.requestAggroCheck(breacher);
            }
            else
            {
                if (!scout.isScentMasked(breacher, self))
                {
                    if (isIncapacitated(breacher))
                    {
                        LOGC(aiLoggingEnabled(self), "debug_ai", "ai::requestSawRecapacitation() self(" + self + ":" + getName(self) + ") breacher(" + breacher + ":" + getName(breacher) + ") Listening for breacher recapacitation");
                        listenToMessage(breacher, "handleSawRecapacitation");
                    }
                    ai_aggro.requestAggroCheck(breacher);
                }
            }
        }
        return SCRIPT_CONTINUE;
    }

    public int OnSawAttack(obj_id self, obj_id defender, obj_id[] attackers) throws InterruptedException
    {
        LOGC(aiLoggingEnabled(self), "debug_ai", "ai::OnSawAttack() self(" + self + ":" + getName(self) + ") defender (" + defender + ") attackers.length(" + attackers.length + ")");
        if (beast_lib.isBeast(self))
        {
            return SCRIPT_CONTINUE;
        }
        if (defendLair(self, defender, attackers, false))
        {
            if (hasScript(self, "npc.converse.npc_convo"))
            {
                if (!isInNpcConversation(self) && !pet_lib.isPet(self) && !beast_lib.isBeast(self))
                {
                    detachScript(self, "npc.converse.npc_convo");
                    clearCondition(self, CONDITION_CONVERSABLE);
                }
            }
            debugSpeakMsgc(aiLoggingEnabled(self), self, "lair defense");
        }
        else
        {
            if (pet_lib.isPet(self) && pet_lib.isGuarding(self, defender))
            {
                for (final obj_id attacker : attackers) {
                    if (isIdValid(attacker)) {
                        startCombat(self, attacker);
                        if (!ai_lib.isInCombat(self) && (defender == getMaster(self))) {
                            ai_lib.barkString(self, "ally");
                        }
                    }
                }
            }
            else if (aiIsGuard(self) && !script.systems.npc_mount.squad_binding.siteMember(self))
            {
                boolean assistDefender = false;
                final String defenderFaction = factions.getFaction(defender);
                if (defenderFaction != null)
                {
                    if (defenderFaction.equals("townsperson") || defenderFaction.equals("ImperialCitizen") || defenderFaction.equals("RebelCitizen"))
                    {
                        assistDefender = true;
                    }
                }
                if (!assistDefender && ai_lib.isSameSocialGroup(self, defender))
                {
                    assistDefender = true;
                }
                for (final obj_id attacker : attackers) {
                    if (isIdValid(attacker)) {
                        if (assistDefender || hasAttributeAttained(attacker, attrib.THUG) || (ai_lib.isMonster(attacker) && (!pet_lib.isPet(attacker)))) {
                            debugSpeakMsgc(aiLoggingEnabled(self), self, "OnSawAttackGuard() attacking(" + attacker + ")");
                            ai_combat_assist.assist(self, attacker);
                            break;
                        } else if (ai_lib.isSameSocialGroup(self, attacker)) {
                            debugSpeakMsgc(aiLoggingEnabled(self), self, "OnSawAttack() attacking(" + defender + ")");
                            ai_combat_assist.assist(self, defender);
                            break;
                        }
                    }
                }
            }
            else
            {
                for (final obj_id attacker : attackers) {
                    if (isIdValid(attacker)) {
                        if (hasObjVar(self, "storytellerid")) {
                            if (!utils.hasScriptVar(defender, "storytellerid") && !utils.hasScriptVar(attacker, "storytellerid")) {
                                debugSpeakMsgc(aiLoggingEnabled(self), self, "OnSawAttack() not attacking(" + defender + ") or (" + attacker + ") as they are not a part of my story");
                                break;
                            } else if (hasObjVar(defender, "storytellerid") && utils.hasScriptVar(attacker, "storytellerid")) {
                                if (getObjIdObjVar(self, "storytellerid") == getObjIdObjVar(defender, "storytellerid") && ai_lib.isSameSocialGroup(self, defender)) {
                                    debugSpeakMsgc(aiLoggingEnabled(self), self, "OnSawAttack() attacking(" + attacker + ")");
                                    ai_combat_assist.assist(self, defender);
                                    break;
                                }
                            } else if (utils.hasScriptVar(defender, "storytellerid") && hasObjVar(attacker, "storytellerid")) {
                                if (getObjIdObjVar(self, "storytellerid") == getObjIdObjVar(attacker, "storytellerid") && ai_lib.isSameSocialGroup(self, attacker)) {
                                    debugSpeakMsgc(aiLoggingEnabled(self), self, "OnSawAttack() attacking(" + defender + ")");
                                    ai_combat_assist.assist(self, attacker);
                                    break;
                                }
                            }
                        }
                        if (ai_lib.isSameSocialGroup(self, defender)) {
                            debugSpeakMsgc(aiLoggingEnabled(self), self, "OnSawAttack() attacking(" + attacker + ")");
                            ai_combat_assist.assist(self, attacker);
                            break;
                        } else if (ai_lib.isSameSocialGroup(self, attacker)) {
                            debugSpeakMsgc(aiLoggingEnabled(self), self, "OnSawAttack() attacking(" + defender + ")");
                            ai_combat_assist.assist(self, defender);
                            break;
                        }
                    }
                }
            }
        }
        return SCRIPT_CONTINUE;
    }
}
