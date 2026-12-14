package script.systems.npc_mount;

import script.*;
import script.library.*;

public class transport_member extends script.ai.creature_combat
{
    public int OnAttach(obj_id self) throws InterruptedException
    {
        if (hasScript(self, "ai.creature_combat"))
        {
            detachScript(self, "ai.creature_combat");
        }
        ai_lib.setDefaultCalmBehavior(self, ai_lib.BEHAVIOR_SENTINEL);
        transport_site.applyDeploymentHome(self);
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
        transport_site.applyDeploymentHome(self);
        attacked(self, getHateTarget(self));
        return super.OnEnteredCombat(self);
    }

    public int OnExitedCombat(obj_id self) throws InterruptedException
    {
        transport_site.applyDeploymentHome(self);
        return super.OnExitedCombat(self);
    }

    public int OnDefenderCombatAction(obj_id self, obj_id attacker, obj_id weapon, int result) throws InterruptedException
    {
        attacked(self, attacker);
        return SCRIPT_CONTINUE;
    }

    public void attack(obj_id target) throws InterruptedException
    {
        if (isIdValid(getMountId(getSelf())))
        {
            attacked(getSelf(), target);
            return; // This transport has no mounted guns.
        }
        super.attack(target);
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
