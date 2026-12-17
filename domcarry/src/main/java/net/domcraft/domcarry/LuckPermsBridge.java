package net.domcraft.domcarry;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.user.UserManager;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.matcher.NodeMatcher;

/** LuckPerms の非同期処理だけを扱い、Bukkit オブジェクトへは触れない。 */
public final class LuckPermsBridge {
    private static final String PERMISSION = "domcarry.carriable";
    private final UserManager users = LuckPermsProvider.get().getUserManager();

    public CompletableFuture<UUID> setAllowed(String name, boolean allowed) {
        return users.lookupUniqueId(name).thenCompose(id -> {
            if (id == null) return CompletableFuture.completedFuture(null);
            return users.modifyUser(id, user -> {
                Node node = Node.builder(PERMISSION).value(true).build();
                if (allowed) {
                    // 同じ全サーバー・永続ノードの false があれば置き換える。
                    user.data().remove(Node.builder(PERMISSION).value(false).build());
                    user.data().add(node);
                } else {
                    user.data().remove(node);
                }
            }).thenApply(unused -> id);
        });
    }

    public CompletableFuture<List<String>> list() {
        return users.searchAll(NodeMatcher.key(PERMISSION)).thenCompose(found -> {
            List<CompletableFuture<String>> names = found.entrySet().stream()
                    .filter(entry -> entry.getValue().stream().anyMatch(node -> node.getValue() && !node.hasExpired()))
                    .map(entry -> {
                        // LuckPerms は名前を小文字で持つので、サーバーが覚えている表記を先に使う
                        String known = org.bukkit.Bukkit.getOfflinePlayer(entry.getKey()).getName();
                        return known != null ? CompletableFuture.completedFuture(known)
                                : users.lookupUsername(entry.getKey())
                                        .thenApply(name -> name == null ? entry.getKey().toString() : name);
                    })
                    .toList();
            return CompletableFuture.allOf(names.toArray(CompletableFuture[]::new))
                    .thenApply(unused -> names.stream().map(CompletableFuture::join)
                            .sorted(String.CASE_INSENSITIVE_ORDER).toList());
        });
    }
}
