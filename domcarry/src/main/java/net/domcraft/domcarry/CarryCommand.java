package net.domcraft.domcarry;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;

public final class CarryCommand implements CommandExecutor, TabCompleter {
    private final DomCarry plugin;
    private final CarryService carries;
    private final LuckPermsBridge permissions;

    public CarryCommand(DomCarry plugin, CarryService carries, LuckPermsBridge permissions) {
        this.plugin = plugin;
        this.carries = carries;
        this.permissions = permissions;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("domcarry.use")) {
            error(sender, "使う権限がありません。");
            return true;
        }
        if (args.length == 0) {
            usage(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("drop")) {
            if (args.length != 1) usage(sender);
            else if (!(sender instanceof Player player)) error(sender, "プレイヤーから実行してください。");
            else if (!carries.drop(player)) error(sender, "誰も抱っこしていません。");
            else ((Audience) sender).sendMessage(Component.text("降ろしました。", NamedTextColor.GREEN));
            return true;
        }
        if (!List.of("allow", "deny", "list").contains(sub)) {
            usage(sender);
            return true;
        }
        if (!sender.hasPermission("domcarry.admin")) {
            error(sender, "運営用の権限が必要です。");
            return true;
        }
        if (sub.equals("list")) {
            if (args.length != 1) usage(sender);
            else complete(sender, permissions.list(), names -> ((Audience) sender).sendMessage(Component.text(
                    names.isEmpty() ? "指定されたプレイヤーはいません。" : "抱っこできる人: " + String.join("、", names),
                    NamedTextColor.YELLOW)));
            return true;
        }
        if (args.length != 2) {
            usage(sender);
            return true;
        }
        String name = args[1];
        boolean allow = sub.equals("allow");
        complete(sender, permissions.setAllowed(name, allow), id -> {
            if (id == null) {
                error(sender, "そのプレイヤーは見つかりません");
                return;
            }
            if (!allow) carries.stopPlayer(id);
            ((Audience) sender).sendMessage(Component.text(name + (allow
                    ? " を抱っこできる人に指定しました（全サーバー）"
                    : " の抱っこ指定を解除しました（全サーバー）"), NamedTextColor.GREEN));
        });
        return true;
    }

    private <T> void complete(CommandSender sender, CompletableFuture<T> future, Consumer<T> action) {
        future.whenComplete((result, failure) -> {
            // 無効化との競合時は通知を捨てる。Bukkit への結果反映は必ず同期タスク内。
            if (!plugin.isEnabled()) return;
            try {
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (failure != null) {
                        error(sender, "権限の処理に失敗しました。もう一度お試しください。");
                        plugin.getLogger().warning("LuckPerms の非同期処理に失敗しました。");
                    } else {
                        action.accept(result);
                    }
                });
            } catch (IllegalPluginAccessException ignored) {
                // 非同期処理の完了直前にプラグインが無効化された。
            }
        });
    }

    private void usage(CommandSender sender) {
        ((Audience) sender).sendMessage(Component.text(sender.hasPermission("domcarry.admin")
                ? "使い方: /dakko allow <名前> | deny <名前> | list | drop"
                : "使い方: /dakko drop", NamedTextColor.YELLOW));
    }

    private void error(CommandSender sender, String text) {
        ((Audience) sender).sendMessage(Component.text(text, NamedTextColor.RED));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("domcarry.use")) return List.of();
        List<String> choices = new ArrayList<>();
        if (args.length == 1) {
            choices.add("drop");
            if (sender.hasPermission("domcarry.admin")) choices.addAll(List.of("allow", "deny", "list"));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("allow") && sender.hasPermission("domcarry.admin")) {
            for (Player player : plugin.getServer().getOnlinePlayers()) choices.add(player.getName());
        } else return List.of();
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return choices.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(prefix))
                .sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }
}
