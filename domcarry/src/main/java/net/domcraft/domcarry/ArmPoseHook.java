package net.domcraft.domcarry;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.EquipmentSlot;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.CrossbowMeta;

/** PacketEvents が有効で、腕の演出を使うときだけ読み込む。 */
final class ArmPoseHook {
    private final Map<Integer, UUID> carriers = new ConcurrentHashMap<>();
    private final com.github.retrooper.packetevents.protocol.item.ItemStack fakeItem;
    private final PacketListenerAbstract listener;

    ArmPoseHook() {
        ItemStack crossbow = new ItemStack(Material.CROSSBOW);
        CrossbowMeta meta = (CrossbowMeta) crossbow.getItemMeta();
        meta.addChargedProjectile(new ItemStack(Material.ARROW));
        meta.setItemModel(NamespacedKey.minecraft("air"));
        crossbow.setItemMeta(meta);
        fakeItem = SpigotConversionUtil.fromBukkitItemStack(crossbow);
        listener = new PacketListenerAbstract(PacketListenerPriority.HIGHEST) {
            @Override
            public void onPacketSend(PacketSendEvent event) {
                if (event.getPacketType() != PacketType.Play.Server.ENTITY_EQUIPMENT) return;
                WrapperPlayServerEntityEquipment packet = new WrapperPlayServerEntityEquipment(event);
                UUID carrierId = carriers.get(packet.getEntityId());
                if (carrierId == null || carrierId.equals(event.getUser().getUUID())) return;
                // パケットのスレッドでは Bukkit API を使わず、共有された元の装備も変更しない。
                List<Equipment> equipment = new ArrayList<>(packet.getEquipment());
                boolean replaced = false;
                for (int i = 0; i < equipment.size(); i++) {
                    if (equipment.get(i).getSlot() == EquipmentSlot.MAIN_HAND) {
                        equipment.set(i, new Equipment(EquipmentSlot.MAIN_HAND, fakeItem));
                        replaced = true;
                    }
                }
                if (!replaced) equipment.add(new Equipment(EquipmentSlot.MAIN_HAND, fakeItem));
                packet.setEquipment(equipment);
                event.markForReEncode(true);
            }
        };
    }

    void enable() {
        PacketEvents.getAPI().getEventManager().registerListener(listener);
    }

    void disable() {
        // CarryService.disable ですべての抱っこを終了し、本当の装備へ戻してから解除する。
        carriers.clear();
        PacketEvents.getAPI().getEventManager().unregisterListener(listener);
    }

    void start(Player carrier) {
        carriers.put(carrier.getEntityId(), carrier.getUniqueId());
        sendEquipment(carrier, fakeItem);
    }

    void stop(Player carrier) {
        if (carriers.remove(carrier.getEntityId()) == null) return;
        sendEquipment(carrier, SpigotConversionUtil.fromBukkitItemStack(carrier.getInventory().getItemInMainHand()));
    }

    private void sendEquipment(Player carrier, com.github.retrooper.packetevents.protocol.item.ItemStack item) {
        for (Player viewer : carrier.getTrackedBy()) {
            if (viewer.getUniqueId().equals(carrier.getUniqueId())) continue;
            PacketEvents.getAPI().getPlayerManager().sendPacket(viewer,
                    new WrapperPlayServerEntityEquipment(carrier.getEntityId(),
                            List.of(new Equipment(EquipmentSlot.MAIN_HAND, item))));
        }
    }
}
