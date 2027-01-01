package dev.muggel.wake.obu;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import io.github.openboatutils.protocol.OBUChannel;
import io.github.openboatutils.protocol.channels.OBUContextPacket;
import io.github.openboatutils.protocol.channels.OBUSettingsPacket;
import io.github.openboatutils.protocol.impl.DataOutputStreamWriter;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

final class SettingSender implements Listener {
    private static final String CHANNEL = OBUChannel.CONTEXT.getChannel();
    private static final String PLAYER_CONTEXT = "wake:player";
    private final Plugin plugin;
    private final SettingStorage storage;

    SettingSender(Plugin plugin, SettingStorage storage) {
        this.plugin = plugin;
        this.storage = storage;
    }

    void start() {
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    // usually too early, onChannel does this. But after reenterConfiguration() Paper doesn't report the channel again
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (hasObu(event.getPlayer())) {
            storage.load(event.getPlayer(), () -> sendOwn(event.getPlayer()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        storage.forget(event.getPlayer());
    }

    // boats that were in view before OBU's channel was known are still missing their settings
    @EventHandler
    public void onChannel(PlayerRegisterChannelEvent event) {
        Player player = event.getPlayer();
        if (event.getChannel().equals(CHANNEL)) {
            storage.load(player, () -> sendOwn(player));
            player.getWorld().getEntitiesByClass(Boat.class).stream()
                    .filter(boat -> boat.getTrackedBy().contains(player))
                    .forEach(boat -> sendBoat(player, boat));
        }
    }

    // OBU forgets everything when the client loads a world. The boats come back through onTrack
    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        sendOwn(event.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerPostRespawnEvent event) {
        sendOwn(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrack(PlayerTrackEntityEvent event) {
        if (event.getEntity() instanceof Boat boat) {
            sendBoat(event.getPlayer(), boat);
        }
    }

    boolean hasObu(Player player) {
        return player.getListeningPluginChannels().contains(CHANNEL);
    }

    void sendOwn(Player player) {
        Map<Setting, Float> settings = storage.get(player);
        if (!settings.isEmpty()) {
            send(player, new OBUContextPacket.Store(PLAYER_CONTEXT, payload(settings)));
            send(player, new OBUContextPacket.Switch(PLAYER_CONTEXT));
        }
    }

    void sendBoat(Player player, Boat boat) {
        Map<Setting, Float> settings = storage.get(boat);
        if (!settings.isEmpty()) {
            send(player, new OBUContextPacket.Entity(boat.getUniqueId(), payload(settings)));
        }
    }

    // Paper drops the message if the player has no OBU
    private void send(Player player, OBUContextPacket packet) {
        DataOutputStreamWriter writer = new DataOutputStreamWriter();
        try {
            packet.write(writer);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        player.sendPluginMessage(plugin, CHANNEL, writer.toBytes());
    }

    private static OBUSettingsPacket.CompoundPayload payload(Map<Setting, Float> settings) {
        return new OBUSettingsPacket.CompoundPayload(settings.entrySet().stream()
                .map(entry -> entry.getKey().packet().apply(entry.getValue())).toList());
    }
}