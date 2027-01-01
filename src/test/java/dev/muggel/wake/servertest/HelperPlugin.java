package dev.muggel.wake.servertest;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.NonNull;

import java.sql.DriverManager;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@SuppressWarnings("unused") // named in plugin.yml
public final class HelperPlugin extends JavaPlugin {
    @Override
    public void onLoad() {
        // DriverManager only looks for drivers once, and in this thread it finds none
        CompletableFuture.runAsync(DriverManager::drivers).join();
        // no server outlives the tests, not even one that started badly
        ProcessHandle.current().parent().ifPresent(tests -> tests.onExit().thenRun(() -> Runtime.getRuntime().halt(0)));
    }

    @Override
    public boolean onCommand(@NonNull CommandSender sender, Command command, @NonNull String label, String[] args) {
        if (command.getName().equals("permission")) {
            Player player = Objects.requireNonNull(getServer().getPlayerExact(args[0]));
            player.addAttachment(this, args[1], Boolean.parseBoolean(args[2]));
            player.updateCommands();
        } else if (command.getName().equals("permissions")) {
            sender.sendMessage(getServer().getPluginManager().getPermissions().stream().map(Permission::getName)
                    .filter(name -> name.startsWith("wake")).sorted().collect(Collectors.joining(" ")));
        } else {
            sender.sendMessage(HandlerList.getRegisteredListeners(Objects.requireNonNull(getServer().getPluginManager().getPlugin("wake"))).size() + " listeners");
        }
        return true;
    }
}