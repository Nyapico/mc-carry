package net.domcraft.domcarry;

import dev.geco.gsit.api.GSitAPI;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** GSit があるときだけ読み込む。1.21.6 以降の GSit の座席は Bukkit から乗り物に見えない。 */
final class GSitHook {
    private static final boolean PRESENT = Bukkit.getPluginManager().isPluginEnabled("GSit");

    private GSitHook() {
    }

    static boolean isSitting(Player player) {
        if (player.isInsideVehicle()) return true;
        if (!PRESENT) return false;
        try {
            return GSitAPI.isEntitySitting(player);
        } catch (LinkageError | RuntimeException e) {
            return false;
        }
    }
}
