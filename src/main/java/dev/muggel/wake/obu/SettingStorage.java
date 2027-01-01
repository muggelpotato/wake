package dev.muggel.wake.obu;

import dev.muggel.wake.core.Database;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class SettingStorage {
    private final Map<UUID, Map<Setting, Float>> players = new HashMap<>();
    private final Plugin plugin;
    private final Database database;

    SettingStorage(Plugin plugin, Database database) {
        this.plugin = plugin;
        this.database = database;
        database.createTable("""
                CREATE TABLE IF NOT EXISTS wake_obu_player_settings (
                    player CHAR(36) NOT NULL,
                    setting VARCHAR(64) NOT NULL,
                    value DOUBLE NOT NULL,
                    PRIMARY KEY (player, setting)
                )""");
    }

    void reload() {
        if (!keepsPlayers()) {
            database.update("DELETE FROM wake_obu_player_settings");
        }
    }

    Map<Setting, Float> get(Player player) {
        return players.getOrDefault(player.getUniqueId(), Map.of());
    }

    Map<Setting, Float> get(Boat boat) {
        Map<Setting, Float> settings = new HashMap<>();
        PersistentDataContainer data = boat.getPersistentDataContainer();
        for (Setting setting : Setting.ALL) {
            if (data.has(key(setting), PersistentDataType.FLOAT)) { // /summon and /data can put anything there
                settings.put(setting, data.get(key(setting), PersistentDataType.FLOAT));
            }
        }
        return settings;
    }

    void set(Player player, Setting setting, float value) {
        players.computeIfAbsent(player.getUniqueId(), id -> new HashMap<>()).put(setting, value);
        if (keepsPlayers()) {
            database.update("REPLACE INTO wake_obu_player_settings (player, setting, value) VALUES (?, ?, ?)",
                    player.getUniqueId().toString(), setting.name(), value);
        }
    }

    void set(Boat boat, Setting setting, float value) {
        boat.getPersistentDataContainer().set(key(setting), PersistentDataType.FLOAT, value);
    }

    // whatever the player set before the database answered stays
    void load(Player player, Runnable afterwards) {
        if (!keepsPlayers()) {
            return;
        }
        database.query("SELECT setting, value FROM wake_obu_player_settings WHERE player = ?",
                row -> Map.entry(row.getString("setting"), row.getFloat("value")),
                rows -> {
                    if (player.isConnected()) {
                        Map<Setting, Float> settings = players.computeIfAbsent(player.getUniqueId(), id -> new HashMap<>());
                        for (Setting setting : Setting.ALL) {
                            rows.stream().filter(row -> row.getKey().equals(setting.name()))
                                    .forEach(row -> settings.putIfAbsent(setting, row.getValue()));
                        }
                        afterwards.run();
                    }
                }, player.getUniqueId().toString());
    }

    void forget(Player player) {
        players.remove(player.getUniqueId());
    }

    private boolean keepsPlayers() {
        return plugin.getConfig().getBoolean("obu.persistent-player-states");
    }

    private NamespacedKey key(Setting setting) {
        return new NamespacedKey(plugin, "obu." + setting.name());
    }
}