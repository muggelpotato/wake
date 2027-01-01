package dev.muggel.wake.core;

import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.MessageComponentSerializer;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.EntitySelectorArgumentResolver;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

@SuppressWarnings("UnstableApiUsage")
public final class RootCommand {
    private static final String TARGET_OTHERS = "target-others";
    private final Language language;
    private final String permission;
    private final List<String> aliases;
    private final Set<String> permissions = new LinkedHashSet<>();
    private final LiteralArgumentBuilder<CommandSourceStack> root;

    public RootCommand(String name, List<String> aliases, String permission, Language language) {
        this.language = language;
        this.permission = permission;
        this.aliases = aliases;
        permissions.add(permission);
        root = Commands.literal(name);
        root.requires(source -> root.getArguments().stream().anyMatch(subcommand -> subcommand.canUse(source)));
    }

    public void add(String name, Consumer<LiteralArgumentBuilder<CommandSourceStack>> build) {
        LiteralArgumentBuilder<CommandSourceStack> subcommand = Commands.literal(name).requires(source -> mayUse(source, name));
        build.accept(subcommand);
        root.then(subcommand);
        permissions.add(permission + "." + name);
    }

    // FALSE, with OP a denied wake.obu wouldn't apply to operators
    public void register(Plugin plugin) {
        PluginManager manager = plugin.getServer().getPluginManager();
        permissions.stream().filter(name -> manager.getPermission(name) == null)
                .forEach(name -> manager.addPermission(new Permission(name, PermissionDefault.FALSE)));
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> event.registrar().register(root.build(), aliases));
    }

    public <T extends ArgumentBuilder<CommandSourceStack, T>> T withTargets(T command, TargetCommand action) {
        permissions.add(permission + "." + TARGET_OTHERS);
        return command
                .executes(context -> action.run(context, List.of(executor(context))))
                .then(Commands.argument("target", ArgumentTypes.entities())
                        .requires(this::mayTargetOthers)
                        .executes(context -> {
                            List<Entity> targets = context.getArgument("target", EntitySelectorArgumentResolver.class).resolve(context.getSource());
                            if (targets.isEmpty()) {
                                throw error(language.text("targets.none"));
                            }
                            return action.run(context, targets);
                        }));
    }

    public Entity executor(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        Entity executor = source.getExecutor();
        if (executor == null || !executor.equals(source.getSender()) && !mayTargetOthers(source)) {
            throw error(language.text("targets.none"));
        }
        return executor;
    }

    public static CommandSyntaxException error(Component message) {
        return new SimpleCommandExceptionType(MessageComponentSerializer.message().serialize(message)).create();
    }

    private boolean mayTargetOthers(CommandSourceStack source) {
        return mayUse(source, TARGET_OTHERS);
    }

    // the closest permission decides: wake.obu.stepsize, then wake.obu, then wake
    // wake.obu.* == wake.obu, denial wins on disagreement
    private boolean mayUse(CommandSourceStack source, String name) {
        if (!(source.getSender() instanceof Player player)) {
            return source.getSender().isOp();
        }
        Map<String, Boolean> given = new HashMap<>();
        player.getEffectivePermissions().forEach(info -> given.put(info.getPermission(), info.getValue()));
        String full = permission + "." + name;
        for (String closest = full; !closest.isEmpty(); closest = closest.substring(0, Math.max(0, closest.lastIndexOf('.')))) {
            Boolean exact = given.get(closest);
            Boolean wildcard = given.get(closest + ".*");
            if (exact != null || wildcard != null) {
                return !Boolean.FALSE.equals(exact) && !Boolean.FALSE.equals(wildcard);
            }
        }
        return player.isPermissionSet(full) ? player.hasPermission(full) : player.isOp();
    }

    public interface TargetCommand {
        int run(CommandContext<CommandSourceStack> context, List<Entity> targets) throws CommandSyntaxException;
    }
}