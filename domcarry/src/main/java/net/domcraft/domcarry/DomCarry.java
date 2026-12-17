package net.domcraft.domcarry;

import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class DomCarry extends JavaPlugin {
    private CarryService carries;
    private ArmPoseHook armPose;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        LuckPermsBridge permissions = new LuckPermsBridge();
        if (getConfig().getBoolean("arm-pose", true)
                && getServer().getPluginManager().isPluginEnabled("packetevents")) {
            armPose = new ArmPoseHook();
            armPose.enable();
        }
        carries = new CarryService(this, armPose);
        getServer().getPluginManager().registerEvents(new CarryListener(carries), this);
        CarryCommand executor = new CarryCommand(this, carries, permissions);
        PluginCommand command = Objects.requireNonNull(getCommand("dakko"), "dakko が未登録です");
        command.permissionMessage(Component.text("使う権限がありません。", NamedTextColor.RED));
        command.setExecutor(executor);
        command.setTabCompleter(executor);
        carries.enable();
    }

    @Override
    public void onDisable() {
        if (carries != null) {
            carries.disable();
        }
        if (armPose != null) {
            armPose.disable();
        }
    }
}
