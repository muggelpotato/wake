package dev.muggel.wake.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Language {
    private static final Pattern COLOR = Pattern.compile("\\$([a-z0-9_-]+)");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z_]+)}");
    private YamlConfiguration texts;
    private Map<String, String> colors;
    private MiniMessage miniMessage;

    @SuppressWarnings("PatternValidation")
    public void load(YamlConfiguration file) {
        file.getValues(true).forEach((key, text) -> {
            if (text.toString().contains("§")) {
                throw new IllegalArgumentException("the text " + key + " has to use tags like <red> instead of color codes");
            }
            if (!(text instanceof String) && file.getDefaults() instanceof Configuration english && english.isString(key)) {
                throw new IllegalArgumentException("the text " + key + " has to be in quotes");
            }
        });
        Map<String, String> newColors = readSection(file, "colors");
        TagResolver.Builder tags = TagResolver.builder().resolver(StandardTags.defaults());
        newColors.replaceAll((name, code) -> {
            TextColor color = TextColor.fromCSSHexString(code);
            if (color == null) {
                throw new IllegalArgumentException("the color " + name + " has to look like \"#33B5FF\"");
            }
            tags.tag(name, Tag.styling(color));
            return color.asHexString();
        });
        readSection(file, "templates").forEach((name, text) -> {
            String template = toMiniMessage(text, newColors);
            if (template.contains("<" + name + ">")) {
                throw new IllegalArgumentException("the template " + name + " contains itself");
            }
            tags.tag(name, (arguments, context) -> Tag.preProcessParsed(
                    template.replace("<text>", arguments.hasNext() ? arguments.pop().value() : "")));
        });
        miniMessage = MiniMessage.builder().tags(tags.build()).build();
        colors = newColors;
        texts = file;
    }

    public Component text(String key, TagResolver... values) {
        return miniMessage.deserialize(toMiniMessage(Objects.requireNonNullElse(texts.getString(key), key), colors), values);
    }

    private static Map<String, String> readSection(YamlConfiguration file, String name) {
        ConfigurationSection section = file.getConfigurationSection(name);
        if (section == null) {
            throw new IllegalArgumentException(name + " has to be a list of names and values");
        }
        Map<String, String> values = new HashMap<>();
        section.getKeys(false).forEach(key -> values.put(key, String.valueOf(section.getString(key))));
        return values;
    }

    private static String toMiniMessage(String text, Map<String, String> colors) {
        return COLOR.matcher(PLACEHOLDER.matcher(text).replaceAll("<$1>")).replaceAll(variable ->
                Matcher.quoteReplacement(colors.getOrDefault(variable.group(1), variable.group())));
    }
}