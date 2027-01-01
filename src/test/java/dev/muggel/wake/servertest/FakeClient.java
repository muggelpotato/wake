package dev.muggel.wake.servertest;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

final class FakeClient implements AutoCloseable {
    private static final int OBU_VERSION = 22;

    final String name;
    final UUID uuid;
    final List<String> chat = new CopyOnWriteArrayList<>();
    final List<String> obuMessages = new CopyOnWriteArrayList<>();
    private final Server server;
    private final boolean obu;
    private final Socket socket;
    private final Map<Integer, UUID> entities = new HashMap<>();
    private final Map<String, Float> contexts = new HashMap<>();
    private final Map<UUID, Float> boats = new HashMap<>();
    private volatile String state = "login";
    private volatile boolean joined;
    private volatile Exception error;
    private volatile String commands = "";
    private volatile int respawns;
    private float ownStepSize;
    private UUID vehicle;
    private int id;

    FakeClient(Server server, String name, boolean obu) throws IOException {
        this.server = server;
        this.name = name;
        this.obu = obu;
        uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        socket = new Socket(InetAddress.getLoopbackAddress(), server.port);
        socket.setTcpNoDelay(true);
        send("handshake", "intention", out -> {
            varInt(out, server.protocol);
            string(out, "127.0.0.1");
            out.writeShort(server.port);
            varInt(out, 2);
        });
        send("login", "hello", out -> {
            string(out, name);
            uuid(out, uuid);
        });
        Thread.ofPlatform().daemon().name(name).start(this::listen);
        await("join", () -> joined);
        command("ready"); // unknown, but once it is answered the server has read everything before it
    }

    synchronized float stepSize() {
        Float boat = vehicle == null ? null : boats.get(vehicle);
        return boat != null ? boat : ownStepSize;
    }

    void awaitStepSize(double value) {
        await("step size " + value, () -> stepSize() == (float) value);
    }

    void ride(String boat) {
        server.run("ride %s mount %s".formatted(name, boat));
        await("the boat", this::rides);
    }

    synchronized boolean rides() {
        return vehicle != null;
    }

    // in the packet the length of a name comes first
    boolean seesCommand(String name) {
        return commands.contains((char) name.length() + name);
    }

    String command(String command) {
        int before = chat.size();
        commandWithoutAnswer(command);
        await("an answer to /" + command, () -> chat.size() > before);
        return chat.get(before);
    }

    // /execute as never shows why the command behind it failed
    void commandWithoutAnswer(String command) {
        send("chat_command", out -> string(out, command));
    }

    void awaitRespawn(Runnable cause) {
        int before = respawns;
        cause.run();
        await("respawn", () -> respawns > before);
    }

    void registerObu() {
        payload("openboatutils:settings", ByteBuffer.allocate(7).putShort((short) 0).putInt(OBU_VERSION).array());
        payload("minecraft:register", "openboatutils:settings\0openboatutils:context".getBytes(StandardCharsets.UTF_8));
    }

    void clickRespawn() {
        send("client_command", out -> varInt(out, 0));
    }

    void await(String what, BooleanSupplier check) {
        server.await(what + " for " + name + ", step size " + stepSize() + ", chat " + chat, () -> {
            if (error != null) {
                throw new AssertionError(name + " got disconnected", error);
            }
            return check.getAsBoolean();
        });
    }

    @Override
    public void close() throws IOException {
        socket.close();
        server.await(name + " to leave", () -> !server.run("list").contains(name));
    }

    private void listen() {
        try {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            while (!socket.isClosed()) {
                ByteBuffer packet = ByteBuffer.wrap(in.readNBytes(varInt(in)));
                handle(name(varInt(packet)), packet);
            }
        } catch (Exception e) {
            if (error == null) {
                error = e;
            }
        }
    }

    private String name(int number) {
        return server.packets.getAsJsonObject(state).getAsJsonObject("clientbound").entrySet().stream()
                .filter(packet -> packet.getValue().getAsJsonObject().get("protocol_id").getAsInt() == number)
                .findFirst().orElseThrow().getKey().substring("minecraft:".length());
    }

    private synchronized void handle(String packet, ByteBuffer in) {
        switch (packet) {
            case "game_profile", "login_finished" -> {
                send("login_acknowledged", out -> { });
                state = "configuration";
                send("client_information", out -> {
                    string(out, "en_us");
                    out.write(new byte[]{4, 0, 1, 0x7F, 1, 0, 1});
                    if (server.protocol > 767) {
                        varInt(out, 0);
                    }
                });
            }
            case "select_known_packs" -> send("select_known_packs", out -> varInt(out, 0));
            case "code_of_conduct" -> send("accept_code_of_conduct", out -> { });
            case "keep_alive" -> send("keep_alive", out -> out.writeLong(in.getLong()));
            case "ping" -> send("pong", out -> out.writeInt(in.getInt()));
            case "finish_configuration" -> {
                send("finish_configuration", out -> { });
                state = "play";
            }
            case "disconnect", "login_disconnect" -> error = new IOException("Kicked: " + text(in));
            case "login" -> {
                id = in.getInt();
                if (obu) {
                    registerObu();
                }
            }
            case "player_position" -> {
                if (server.protocol == 767) {
                    in.position(in.position() + 33);
                }
                int teleport = varInt(in);
                send("accept_teleportation", out -> {
                    varInt(out, teleport);
                    if (server.protocol > 776) { // since 26.3
                        out.write(in.array(), in.position(), 24);
                        out.write(in.array(), in.position() + 48, 8);
                    }
                });
                loaded();
                joined = true;
            }
            case "chunk_batch_finished" -> send("chunk_batch_received", out -> out.writeFloat(20));
            case "respawn" -> {
                entities.clear();
                contexts.clear();
                boats.clear();
                ownStepSize = 0;
                vehicle = null;
                respawns++;
                loaded();
            }
            case "system_chat" -> {
                String message = text(in);
                if (!message.contains("multiplayer.player")) {
                    chat.add(message);
                }
            }
            case "commands" -> commands = text(in);
            case "add_entity" -> entities.put(varInt(in), new UUID(in.getLong(), in.getLong()));
            case "set_passengers" -> {
                UUID ridden = entities.get(varInt(in));
                boolean riding = false;
                for (int i = varInt(in); i > 0; i--) {
                    riding |= varInt(in) == id;
                }
                if (riding) {
                    vehicle = ridden;
                } else if (ridden != null && ridden.equals(vehicle)) {
                    vehicle = null;
                }
            }
            case "custom_payload" -> {
                String channel = string(in);
                if (channel.startsWith("openboatutils:")) {
                    obuMessages.add(channel);
                    obuContext(in);
                }
            }
            default -> { }
        }
    }

    // as in OBU, new values of a context only count after the next switch to it
    private void obuContext(ByteBuffer in) {
        switch (in.getShort()) {
            case 0 -> ownStepSize = 0;
            case 1 -> ownStepSize = contexts.getOrDefault(string(in), 0F);
            case 3 -> contexts.put(string(in), obuStepSize(in));
            case 4 -> boats.put(UUID.fromString(string(in)), obuStepSize(in));
            default -> throw new IllegalStateException("Unknown OBU message");
        }
    }

    private static float obuStepSize(ByteBuffer in) {
        if (in.getInt() != 1 || in.getShort() != 1) {
            throw new IllegalStateException("Expected exactly one step size");
        }
        return in.getFloat();
    }

    private void loaded() {
        if (server.packets.getAsJsonObject("play").getAsJsonObject("serverbound").has("minecraft:player_loaded")) {
            send("player_loaded", out -> { });
        }
    }

    private void payload(String channel, byte[] data) {
        send("custom_payload", out -> {
            string(out, channel);
            out.write(data);
        });
    }

    private void send(String packet, Writer content) {
        send(state, packet, content);
    }

    private void send(String state, String packet, Writer content) {
        try {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(body);
            varInt(out, server.packets.getAsJsonObject(state).getAsJsonObject("serverbound")
                    .getAsJsonObject("minecraft:" + packet).get("protocol_id").getAsInt());
            content.write(out);
            ByteArrayOutputStream frame = new ByteArrayOutputStream();
            varInt(new DataOutputStream(frame), body.size());
            body.writeTo(frame);
            synchronized (socket) {
                socket.getOutputStream().write(frame.toByteArray());
            }
        } catch (IOException e) {
            error = e;
        }
    }

    private static String text(ByteBuffer in) {
        return StandardCharsets.UTF_8.decode(in).toString();
    }

    private static String string(ByteBuffer in) {
        byte[] text = new byte[varInt(in)];
        in.get(text);
        return new String(text, StandardCharsets.UTF_8);
    }

    private static int varInt(ByteBuffer in) {
        int value = 0;
        for (int shift = 0; ; shift += 7) {
            byte part = in.get();
            value |= (part & 0x7F) << shift;
            if (part >= 0) {
                return value;
            }
        }
    }

    private static int varInt(DataInputStream in) throws IOException {
        int value = 0;
        for (int shift = 0; ; shift += 7) {
            byte part = in.readByte();
            value |= (part & 0x7F) << shift;
            if (part >= 0) {
                return value;
            }
        }
    }

    private static void varInt(DataOutputStream out, int value) throws IOException {
        for (; (value & ~0x7F) != 0; value >>>= 7) {
            out.writeByte(value & 0x7F | 0x80);
        }
        out.writeByte(value);
    }

    private static void string(DataOutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        varInt(out, bytes.length);
        out.write(bytes);
    }

    private static void uuid(DataOutputStream out, UUID uuid) throws IOException {
        out.writeLong(uuid.getMostSignificantBits());
        out.writeLong(uuid.getLeastSignificantBits());
    }

    private interface Writer {
        void write(DataOutputStream out) throws IOException;
    }
}