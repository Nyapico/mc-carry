package net.domcraft.domcarry;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;

public final class CarryListener implements Listener {
    private final CarryService carries;

    public CarryListener(CarryService carries) {
        this.carries = carries;
    }

    // 手は問わない。本物の客は右クリック1回でメインハンドとオフハンドの2回分を送ってくるので、
    // オフハンドの分も取り消さないと GSit の「頭に乗る」が同時に動いて空へ飛ぶ（GSit は手を見ていない）
    private boolean matches(PlayerInteractEntityEvent event) {
        return event.getPlayer().getInventory().getItemInMainHand().getType().isAir()
                && event.getRightClicked() instanceof Player target
                && target.hasPermission("domcarry.carriable")
                && event.getPlayer().hasPermission("domcarry.use");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractAt(PlayerInteractAtEntityEvent event) {
        if (!matches(event)) return;
        // GSit PlayerSit の HIGHEST / ignoreCancelled=true より先に取り消す。
        event.setCancelled(true);
        // 開始・終了はメインハンドの分だけ
        if (event.getHand() == EquipmentSlot.HAND) {
            carries.start(event.getPlayer(), (Player) event.getRightClicked());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (event instanceof PlayerInteractAtEntityEvent) return;
        if (matches(event)) event.setCancelled(true);
        // 同じクリックの後続イベントでは開始・終了を繰り返さない。
    }

    // WorldGuard は区域のメンバー以外の乗車を取り消す（スポーンなど）。見えない自分の乗り物に
    // 抱っこで乗せるときだけ戻す。他の乗り物・他の乗り方には触らない
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMount(EntityMountEvent event) {
        if (event.isCancelled() && carries.isOwnMount(event.getEntity(), event.getMount())) {
            event.setCancelled(false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent event) {
        if (event.getEntity() instanceof Player player) {
            carries.dismounted(player, event.getDismounted());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        carries.stopPlayer(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        carries.stopPlayer(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        carries.stopPlayer(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (carries.isInternalTeleport(event.getPlayer().getUniqueId())) return;
        // GSit は座っている人を小さく teleport し直す。近くへの移動では降ろさない
        if (event.getFrom().getWorld().equals(event.getTo().getWorld())
                && event.getFrom().distanceSquared(event.getTo()) <= 16.0) return;
        // 抱っこする側なら移動前の位置へ降ろす。乗客自身の外部 teleport 先は尊重する。
        carries.stopPlayer(event.getPlayer().getUniqueId(), carries.isCarrier(event.getPlayer().getUniqueId()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent event) {
        if (event.getNewGameMode() == GameMode.SPECTATOR) {
            carries.stopPlayer(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        carries.cleanup(event.getEntities());
    }
}
