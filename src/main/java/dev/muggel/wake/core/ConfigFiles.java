package dev.muggel.wake.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

@SuppressWarnings("UnstableApiUsage")
public final class ConfigFiles {
    private static final String CONFIG = "config.yml";
    private static final String ENGLISH = "lang/en_us.yml";
    private final Plugin plugin;

    public ConfigFiles(Plugin plugin) {
        this.plugin = plugin;
    }

    public void update() {
        update(CONFIG);
        update(ENGLISH);
    }

    public YamlConfiguration readConfig() {
        return read(CONFIG, CONFIG);
    }

    public YamlConfiguration readLanguage(@Nullable String language) {
        String name = "lang/" + language + ".yml";
        if (!Files.exists(plugin.getDataPath().resolve(name))) {
            plugin.getLogger().warning(name + " doesn't exist, using " + ENGLISH);
            name = ENGLISH;
        }
        YamlConfiguration texts = read(name, ENGLISH);
        texts.options().copyDefaults(true);
        List<String> missing = texts.getKeys(true).stream()
                .filter(key -> !texts.isConfigurationSection(key) && !texts.contains(key, true)).toList();
        if (!missing.isEmpty()) {
            plugin.getLogger().warning(name + " is missing " + String.join(", ", missing));
        }
        return texts;
    }

    private void update(String name) {
        Path file = plugin.getDataPath().resolve(name);
        Path lastDefaults = plugin.getDataPath().resolve(".defaults/" + name);
        if (!Files.exists(file)) {
            plugin.saveResource(name, false);
        }
        try (InputStream shipped = Objects.requireNonNull(plugin.getResource(name))) {
            String newDefaults = new String(shipped.readAllBytes(), StandardCharsets.UTF_8);
            String oldDefaults = Files.exists(lastDefaults) ? Files.readString(lastDefaults) : "";
            if (newDefaults.equals(oldDefaults)) {
                return;
            }
            String current = Files.readString(file);
            String updated = FileUpdate.update(current, oldDefaults, newDefaults);
            if (!updated.equals(current)) {
                new YamlConfiguration().loadFromString(updated);
                Files.writeString(file, updated);
                plugin.getLogger().info("Updated " + name + " for Wake " + plugin.getPluginMeta().getVersion());
            }
            Files.createDirectories(lastDefaults.getParent());
            Files.writeString(lastDefaults, newDefaults);
        } catch (Exception e) {
            plugin.getLogger().warning("Couldn't update " + name + ": " + e);
        }
    }

    private YamlConfiguration read(String name, String defaultsName) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(plugin.getDataPath().resolve(name).toFile());
            InputStream defaults = Objects.requireNonNull(plugin.getResource(defaultsName), "the jar of Wake is gone, restart the server");
            yaml.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(defaults, StandardCharsets.UTF_8)));
            return yaml;
        } catch (Exception e) {
            throw new IllegalArgumentException(name + ": " + e.getMessage());
        }
    }
}