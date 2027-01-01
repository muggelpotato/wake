package dev.muggel.wake.core;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Entity;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@SuppressWarnings("UnstableApiUsage")
public final class TargetReport {
    private static final int MAX_NAMES = 20;
    private final Language language;

    public TargetReport(Language language) {
        this.language = language;
    }

    // the action returns null if it worked, otherwise the key of the reason why the target was skipped
    public int apply(CommandContext<CommandSourceStack> context, List<Entity> targets, Function<Entity, @Nullable String> action, Component success) throws CommandSyntaxException {
        List<Entity> done = new ArrayList<>();
        Map<String, List<Entity>> skipped = new LinkedHashMap<>();
        for (Entity target : targets) {
            String reason = action.apply(target);
            (reason == null ? done : skipped.computeIfAbsent(reason, key -> new ArrayList<>())).add(target);
        }
        List<Component> lines = new ArrayList<>();
        if (done.size() == 1) {
            lines.add(success);
        } else if (!done.isEmpty()) {
            lines.add(language.text("targets.many", Placeholder.component("message", success), countAndNames(done)));
        }
        skipped.forEach((reason, entities) -> lines.add(language.text("targets.skipped",
                Placeholder.component("reason", language.text(reason)), countAndNames(entities))));
        Component message = Component.join(JoinConfiguration.newlines(), lines);
        if (done.isEmpty()) {
            throw RootCommand.error(message);
        }
        context.getSource().getSender().sendMessage(message);
        return done.size();
    }

    private TagResolver countAndNames(List<Entity> targets) {
        Map<Component, Integer> names = new LinkedHashMap<>();
        targets.forEach(target -> names.merge(target.name(), 1, Integer::sum));
        List<Component> lines = new ArrayList<>();
        int remaining = targets.size();
        for (Map.Entry<Component, Integer> entry : names.entrySet().stream().sorted(Map.Entry.comparingByValue(Comparator.reverseOrder())).toList()) {
            if (lines.size() == MAX_NAMES) {
                lines.add(language.text("targets.more", count(remaining)));
                break;
            }
            lines.add(entry.getValue() == 1 ? entry.getKey() : language.text("targets.same", Placeholder.component("name", entry.getKey()), count(entry.getValue())));
            remaining -= entry.getValue();
        }
        return TagResolver.resolver(count(targets.size()), Placeholder.component("names", Component.join(JoinConfiguration.newlines(), lines)));
    }

    private static TagResolver count(int count) {
        return Placeholder.unparsed("count", String.valueOf(count));
    }
}