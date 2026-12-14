package script.systems.npc_mount;

import script.*;
import script.library.*;

public class transport_vehicle extends script.base_script
{
    public int OnAttach(obj_id self) throws InterruptedException
    {
        // NPC encounter lifetime, not the player vehicle's unattended/store path.
        detachScript(self, "systems.vehicle_system.vehicle_base");
        detachScript(self, "systems.vehicle_system.vehicle_ping");
        detachScript(self, "ai.mount_combat");
        setInvulnerable(self, false);
        pvpSetAttackableOverride(self, true);
        setObjVar(self, "loot.numItems", 0);
        removeObjVar(self, "loot.lootTable");
        ai_lib.setDefaultCalmBehavior(self, ai_lib.BEHAVIOR_SENTINEL);
        return SCRIPT_CONTINUE;
    }

    public int OnInitialize(obj_id self) throws InterruptedException
    {
        obj_id site = getObjIdObjVar(self, transport_site.K + "owner");
        if (!isIdValid(site) || !exists(site) || !transport_site.owned(site, self)
                || getObjIdObjVar(site, transport_site.MOUNT) != self)
        {
            destroyObject(self);
            return SCRIPT_CONTINUE;
        }
        return OnAttach(self);
    }

    public int OnObjectDamaged(obj_id self, obj_id attacker, obj_id weapon, int damage) throws InterruptedException
    {
        return damage > 0 ? OnDefenderCombatAction(self, attacker, weapon, 0) : SCRIPT_CONTINUE;
    }

    public int OnDefenderCombatAction(obj_id self, obj_id attacker, obj_id weapon, int result) throws InterruptedException
    {
        obj_id site = getObjIdObjVar(self, transport_site.K + "owner");
        if (isIdValid(site) && exists(site) && transport_site.owned(site, self))
        {
            dictionary d = new dictionary();
            d.put("source", self);
            d.put("attacker", attacker);
            messageTo(site, "transportAttacked", d, 0.0f, true);
        }
        return SCRIPT_CONTINUE;
    }
}
