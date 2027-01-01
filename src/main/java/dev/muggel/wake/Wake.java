package dev.muggel.wake;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.muggel.wake.core.ConfigFiles;
import dev.muggel.wake.core.Database;
import dev.muggel.wake.core.Language;
import dev.muggel.wake.core.RootCommand;
import dev.muggel.wake.obu.Obu;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.NonNull;

import java.util.List;

@SuppressWarnings("UnstableApiUsage")
public final class Wake extends JavaPlugin {
    private final ConfigFiles files = new ConfigFiles(this);
    private final Language language = new Language();
    // WAL to keep up with /wobu spam
    private final Database database = new Database("jdbc:sqlite:" + getDataPath().resolve("wake.db") + "?journal_mode=WAL&synchronous=NORMAL",
            this::onMainThread, getLogger());
    private YamlConfiguration config;
    private Obu obu;

    @Override
    public void onEnable() {
        files.update();
        config = files.readConfig();
        language.load(files.readLanguage(config.getString("language")));
        RootCommand wakeCommand = new RootCommand("wake", List.of("wa"), "wake", language);
        wakeCommand.add("reload", command -> command.executes(this::reload));
        wakeCommand.register(this);
        if (config.getBoolean("features.obu")) {
            obu = new Obu(this, language, database);
            database.open();
            obu.start();
        }
    }

    @Override
    public void onDisable() {
        database.close();
    }

    @Override
    public @NonNull YamlConfiguration getConfig() {
        return config;
    }

    private int reload(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        try {
            YamlConfiguration newConfig = files.readConfig();
            language.load(files.readLanguage(newConfig.getString("language")));
            config = newConfig;
        } catch (IllegalArgumentException e) {
            throw RootCommand.error(language.text("wake.reload.failed", Placeholder.unparsed("error", e.getMessage())));
        }
        if (obu != null) {
            obu.reload();
        }
        context.getSource().getSender().sendMessage(language.text("wake.reload.success"));
        return 1;
    }

    private void onMainThread(Runnable task) {
        try {
            getServer().getScheduler().runTask(this, task);
        } catch (IllegalPluginAccessException e) {
            // server is stopping
        }
    }
}