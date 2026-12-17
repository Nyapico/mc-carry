package net.domcraft.domcarry;

import io.papermc.paper.entity.TeleportFlag;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

/** 状態・乗り物の変更はすべてメインスレッドで行う。 */
public final class CarryService {
    public static final String MOUNT_TAG = "domcarry_mount";
    // 乗り物から乗客の足元までの下方向の距離（× 乗客の scale。1 / 0.5 / 0.15 で 0.6 / 0.3 / 0.09 を実測）。
    private static final double RIDE_OFFSET = 0.6;
    private final DomCarry plugin;
    private final ArmPoseHook armPose;
    private final NamespacedKey mountKey;
    private final Map<UUID, Carry> carries = new HashMap<>();
    private final Map<UUID, UUID> carriersByPassenger = new HashMap<>();
    private final Set<UUID> internalTeleports = new HashSet<>();
    private final Set<UUID> dismounted = new HashSet<>();
    private final double maxDistance;
    private final double forward;
    private final double up;
    private final double upSeated;
    private final int teleportDuration;
    private BukkitTask task;
    // addPassenger の間だけ、乗せようとしている人。WorldGuard の取り消しを戻す判定に使う
    private UUID mounting;
    private int ticks;

    private record Carry(Player carrier, Player passenger, ItemDisplay mount) { }

    public CarryService(DomCarry plugin, ArmPoseHook armPose) {
        this.plugin = plugin;
        this.armPose = armPose;
        mountKey = new NamespacedKey(plugin, "mount");
        maxDistance = finite("max-distance", 4.0, true);
        forward = finite("hold.forward", 0.6, false);
        up = finite("hold.up", 1.3, false);
        upSeated = finite("hold.up-seated", 1.25, false);
        if (plugin.getConfig().contains("offset")) {
            plugin.getLogger().warning("offset は 0.1.2 で hold に変わりました");
        }
        teleportDuration = Math.clamp(plugin.getConfig().getInt("teleport-duration", 2), 0, 59);
    }

    private double finite(String path, double fallback, boolean positive) {
        double value = plugin.getConfig().getDouble(path, fallback);
        if (!Double.isFinite(value) || (positive && value <= 0)) {
            plugin.getLogger().warning(path + " が不正なため既定値を使います。");
            return fallback;
        }
        return value;
    }

    public void enable() {
        for (World world : plugin.getServer().getWorlds()) {
            cleanup(world.getEntities());
        }
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void disable() {
        if (task != null) {
            task.cancel();
        }
        for (Carry carry : List.copyOf(carries.values())) {
            stop(carry, true);
        }
        dismounted.clear();
    }

    public void start(Player carrier, Player passenger) {
        Carry existing = carries.get(carrier.getUniqueId());
        if (existing != null && existing.passenger().getUniqueId().equals(passenger.getUniqueId())) {
            stop(existing, true);
            return;
        }
        String refusal = refusal(carrier, passenger);
        if (refusal != null) {
            ((Audience) carrier).sendMessage(Component.text(refusal, NamedTextColor.RED));
            return;
        }
        ItemDisplay mount = carrier.getWorld().spawn(mountLocation(carrier, passenger), ItemDisplay.class, entity -> {
            entity.setItemStack(new ItemStack(Material.AIR));
            entity.setPersistent(false);
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setTeleportDuration(teleportDuration);
            entity.addScoreboardTag(MOUNT_TAG);
            entity.getPersistentDataContainer().set(mountKey, PersistentDataType.BYTE, (byte) 1);
        });
        Carry carry = new Carry(carrier, passenger, mount);
        carries.put(carrier.getUniqueId(), carry);
        carriersByPassenger.put(passenger.getUniqueId(), carrier.getUniqueId());
        mounting = passenger.getUniqueId();
        boolean mounted;
        try {
            mounted = mount.addPassenger(passenger);
        } finally {
            mounting = null;
        }
        if (!mounted || carries.get(carrier.getUniqueId()) != carry
                || passenger.getVehicle() == null
                || !passenger.getVehicle().getUniqueId().equals(mount.getUniqueId())) {
            stop(carry, false);
            ((Audience) carrier).sendMessage(Component.text("抱っこできませんでした。", NamedTextColor.RED));
            return;
        }
        if (armPose != null) armPose.start(carrier);
        ((Audience) carrier).sendMessage(Component.text(passenger.getName() + " を抱っこしました。", NamedTextColor.GREEN));
        ((Audience) passenger).sendMessage(Component.text(carrier.getName() + " に抱っこされました。しゃがむと降りられます。", NamedTextColor.GREEN));
    }

    private String refusal(Player carrier, Player passenger) {
        if (carrier.getUniqueId().equals(passenger.getUniqueId())) return "自分は抱っこできません。";
        if (passenger.isInsideVehicle()) return "相手は乗り物に乗っています。";
        if (carries.containsKey(passenger.getUniqueId())) return "相手は抱っこ中です。";
        if (carriersByPassenger.containsKey(carrier.getUniqueId())) return "抱っこされている間は使えません。";
        if (carries.containsKey(carrier.getUniqueId())) return "すでに抱っこ中です。";
        if (!carrier.getWorld().equals(passenger.getWorld())) return "別ワールドの人は抱っこできません。";
        double distance = maxDistance * Math.max(scale(carrier), 1.0);
        if (carrier.getLocation().distanceSquared(passenger.getLocation()) > distance * distance) return "相手が遠すぎます。";
        if (passenger.getGameMode() == GameMode.SPECTATOR || passenger.isDead()) return "今はその人を抱っこできません。";
        if (carrier.getGameMode() == GameMode.SPECTATOR || carrier.isDead()) return "今は抱っこできません。";
        return null;
    }

    public boolean drop(Player carrier) {
        Carry carry = carries.get(carrier.getUniqueId());
        if (carry == null) return false;
        stop(carry, true);
        return true;
    }

    public void stopPlayer(UUID playerId) {
        stopPlayer(playerId, true);
    }

    public void stopPlayer(UUID playerId, boolean relocate) {
        Carry carry = carries.get(playerId);
        if (carry == null) {
            UUID carrierId = carriersByPassenger.get(playerId);
            if (carrierId != null) carry = carries.get(carrierId);
        }
        if (carry != null) stop(carry, relocate);
    }

    /** いま自分で乗せている最中の、自分の乗り物への乗車か。 */
    public boolean isOwnMount(Entity rider, Entity vehicle) {
        return mounting != null && rider.getUniqueId().equals(mounting)
                && vehicle instanceof ItemDisplay && vehicle.getScoreboardTags().contains(MOUNT_TAG);
    }

    public boolean isInternalTeleport(UUID playerId) {
        return internalTeleports.contains(playerId);
    }

    public boolean isCarrier(UUID playerId) {
        return carries.containsKey(playerId);
    }

    public void dismounted(Player player, Entity vehicle) {
        UUID carrierId = carriersByPassenger.get(player.getUniqueId());
        Carry carry = carries.get(carrierId);
        if (carry != null && carry.mount().getUniqueId().equals(vehicle.getUniqueId())) {
            // 降車イベント中の再 teleport を避け、実際の降車を次の tick で確認する。
            dismounted.add(carrierId);
        }
    }

    private void stop(Carry carry, boolean relocate) {
        UUID carrierId = carry.carrier().getUniqueId();
        if (!carries.remove(carrierId, carry)) return;
        if (armPose != null) armPose.stop(carry.carrier());
        Player passenger = carry.passenger();
        carriersByPassenger.remove(passenger.getUniqueId());
        dismounted.remove(carrierId);
        Location destination = dropLocation(carry.carrier(), passenger);
        // remove が降車イベントを発生させても、すでに管理状態を解除してある。
        carry.mount().remove();
        if (relocate && passenger.isOnline() && !passenger.isDead()) {
            internalTeleports.add(passenger.getUniqueId());
            try {
                passenger.setFallDistance(0);
                if (!passenger.teleport(destination)) {
                    plugin.getLogger().warning("抱っこの降車先への移動が取り消されました。");
                }
            } finally {
                internalTeleports.remove(passenger.getUniqueId());
            }
        }
    }

    private Location dropLocation(Player carrier, Player passenger) {
        Location destination = carrier.getLocation().add(0, 0.2, 0);
        destination.setYaw(passenger.getLocation().getYaw());
        destination.setPitch(passenger.getLocation().getPitch());
        // 足元と頭上が空いている位置を優先する。見つからない場合も運搬者の位置へ戻す。
        for (int dy = 0; dy <= 4; dy++) {
            Location candidate = destination.clone().add(0, dy, 0);
            if (candidate.getY() >= carrier.getWorld().getMinHeight()
                    && candidate.getY() + 1.8 < carrier.getWorld().getMaxHeight()
                    && candidate.getBlock().isPassable()
                    && candidate.clone().add(0, 1, 0).getBlock().isPassable()
                    && candidate.clone().add(0, 1.8, 0).getBlock().isPassable()) {
                return candidate;
            }
        }
        return destination;
    }

    private double scale(Player player) {
        AttributeInstance attribute = player.getAttribute(Attribute.SCALE);
        return attribute == null ? 1.0 : attribute.getValue();
    }

    private Location mountLocation(Player carrier, Player passenger) {
        Location location = carrier.getLocation();
        double yaw = Math.toRadians(carrier.getBodyYaw());
        double cs = scale(carrier);
        double ts = scale(passenger);
        double height = (GSitHook.isSitting(carrier) ? upSeated : up) * cs;
        // 乗客の体の中心（足元 + 0.9 × ts）を抱える点に合わせる。
        location.add(-Math.sin(yaw) * forward * cs, height - 0.9 * ts + RIDE_OFFSET * ts,
                Math.cos(yaw) * forward * cs);
        // 乗り物の回転で乗客の向きを変えない。体の向きは位置計算だけに使う。
        location.setYaw(0);
        location.setPitch(0);
        return location;
    }

    private void tick() {
        boolean checkPermission = ++ticks % 20 == 0;
        for (Carry carry : List.copyOf(carries.values())) {
            if (carries.get(carry.carrier().getUniqueId()) != carry) continue;
            Player carrier = carry.carrier();
            Player passenger = carry.passenger();
            Entity vehicle = passenger.getVehicle();
            boolean leftMount = vehicle == null || !vehicle.getUniqueId().equals(carry.mount().getUniqueId());
            if (dismounted.remove(carrier.getUniqueId()) && leftMount) {
                stop(carry, true);
                continue;
            }
            if (!carrier.isOnline() || !passenger.isOnline() || carrier.isDead() || passenger.isDead()
                    || carrier.getGameMode() == GameMode.SPECTATOR || passenger.getGameMode() == GameMode.SPECTATOR
                    || !carry.mount().isValid() || leftMount
                    || !carrier.getWorld().equals(passenger.getWorld())
                    || (checkPermission && !passenger.hasPermission("domcarry.carriable"))) {
                stop(carry, true);
                continue;
            }
            internalTeleports.add(passenger.getUniqueId());
            try {
                if (!carry.mount().teleport(mountLocation(carrier, passenger), TeleportFlag.EntityState.RETAIN_PASSENGERS)) {
                    stop(carry, true);
                }
            } finally {
                internalTeleports.remove(passenger.getUniqueId());
            }
        }
    }

    public void cleanup(Iterable<? extends Entity> entities) {
        Set<UUID> active = new HashSet<>();
        for (Carry carry : carries.values()) active.add(carry.mount().getUniqueId());
        for (Entity entity : entities) {
            if (entity instanceof ItemDisplay && !active.contains(entity.getUniqueId())
                    && (entity.getScoreboardTags().contains(MOUNT_TAG)
                        || entity.getPersistentDataContainer().has(mountKey, PersistentDataType.BYTE))) {
                entity.remove();
            }
        }
    }
}
