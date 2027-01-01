package dev.muggel.wake.obu;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.muggel.wake.core.Database;
import dev.muggel.wake.core.Language;
import dev.muggel.wake.core.RootCommand;
import dev.muggel.wake.core.TargetReport;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

@SuppressWarnings("UnstableApiUsage")
public final class Obu {
    private final Plugin plugin;
    private final Language language;
    private final SettingStorage storage;
    private final SettingSender sender;
    private final RootCommand wakeobuCommand;
    private final TargetReport report;

    public Obu(Plugin plugin, Language language, Database database) {
        this.plugin = plugin;
        this.language = language;
        storage = new SettingStorage(plugin, database);
        sender = new SettingSender(plugin, storage);
        wakeobuCommand = new RootCommand("wakeobu", List.of("wobu", "wo"), "wake.obu", language);
        report = new TargetReport(language);
    }

    public void start() {
        sender.start();
        for (Setting setting : Setting.ALL) {
            wakeobuCommand.add(setting.name(), command -> command
                    .executes(context -> show(context, setting))
                    .then(wakeobuCommand.withTargets(Commands.argument("value", FloatArgumentType.floatArg(0)),
                            (context, targets) -> set(context, targets, setting))));
        }
        wakeobuCommand.register(plugin);
        reload();
    }

    public void reload() {
        storage.reload();
    }

    private int show(CommandContext<CommandSourceStack> context, Setting setting) throws CommandSyntaxException {
        Entity target = wakeobuCommand.executor(context);
        Entity source = target.getVehicle() instanceof Boat boat && !storage.get(boat).isEmpty() ? boat : target;
        Float value = settings(source).get(setting);
        String origin = value == null ? "default" : source == target ? "own" : "boat";
        context.getSource().getSender().sendMessage(language.text("obu.show." + origin, Placeholder.unparsed("setting", setting.name()),
                Placeholder.unparsed("value", Float.toString(value == null ? setting.defaultValue() : value)),
                Placeholder.component("default", plugin.getConfig().getBoolean("obu.show-defaults")
                        ? language.text("obu.show.parentheses", Placeholder.unparsed("value", Float.toString(setting.defaultValue())))
                        : Component.empty())));
        return 1;
    }

    private int set(CommandContext<CommandSourceStack> context, List<Entity> targets, Setting setting) throws CommandSyntaxException {
        float value = FloatArgumentType.getFloat(context, "value");
        return report.apply(context, targets, target -> setOne(target, setting, value),
                language.text("obu.set", Placeholder.unparsed("setting", setting.name()), Placeholder.unparsed("value", Float.toString(value))));
    }

    private @Nullable String setOne(Entity target, Setting setting, float value) {
        if (target instanceof Boat boat) {
            storage.set(boat, setting, value);
            boat.getTrackedBy().forEach(player -> sender.sendBoat(player, boat));
            return null;
        }
        if (!(target instanceof Player player)) {
            return "obu.reasons.no_settings";
        }
        if (!sender.hasObu(player)) {
            return "obu.reasons.no_obu";
        }
        storage.set(player, setting, value);
        sender.sendOwn(player);
        return null;
    }

    private Map<Setting, Float> settings(Entity target) {
        return target instanceof Boat boat ? storage.get(boat) : target instanceof Player player ? storage.get(player) : Map.of();
    }
}