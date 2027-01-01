package dev.muggel.wake.servertest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class Server implements AutoCloseable {
    private static final Path HOME = Path.of(System.getProperty("directory"));
    private static final String PAPER = System.getProperty("paper");
    static final List<String> PLUGINS = List.of(System.getProperty("plugins").split(File.pathSeparator));
    // whoever holds this port may use the 99 after it, so test runs at the same time don't clash
    private static final ServerSocket PORTS = reservePorts();
    private static final AtomicInteger LAST_PORT = new AtomicInteger(PORTS.getLocalPort());

    final Path folder;
    final int port = LAST_PORT.incrementAndGet();
    final int protocol;
    final JsonObject packets;
    private final int rconPort = LAST_PORT.incrementAndGet();
    private Process process;
    private Socket rcon;

    Server(String name, String config) throws Exception {
        folder = HOME.resolve(name);
        if (Files.exists(folder)) {
            try (Stream<Path> files = Files.walk(folder)) {
                for (Path old : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(old);
                }
            }
        }
        Files.createDirectories(folder);
        write("server.properties", """
                server-ip=127.0.0.1
                server-port=%d
                enable-rcon=true
                rcon.port=%d
                rcon.password=wake
                online-mode=false
                white-list=false
                network-compression-threshold=-1
                pause-when-empty-seconds=-1
                enable-command-block=true
                level-type=flat
                generate-structures=false
                gamemode=creative
                difficulty=peaceful
                spawn-protection=0
                view-distance=4
                """.formatted(port, rconPort));
        write("permissions.yml", "wake.obu: {default: false}"); // admins may already use the names
        if (config != null) {
            write("plugins/wake/config.yml", config);
        }
        try (JarFile jar = new JarFile(PAPER)) {
            protocol = json(new String(jar.getInputStream(jar.getEntry("version.json")).readAllBytes(), StandardCharsets.UTF_8))
                    .get("protocol_version").getAsInt();
        }
        packets = json(Files.readString(packetReport()));
        start();
    }

    // packet numbers change with every Minecraft version, the server jar can write a list of them
    private static synchronized Path packetReport() throws Exception {
        Path reports = HOME.resolve("reports-" + Path.of(PAPER).getFileName());
        Path packets = reports.resolve("generated/reports/packets.json");
        if (!Files.exists(packets)) {
            Files.createDirectories(reports);
            java(reports, "-DbundlerMainClass=net.minecraft.data.Main", "-jar", PAPER, "--reports").waitFor();
        }
        return packets;
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    void start() throws Exception {
        List<String> arguments = new ArrayList<>(List.of("-Xmx1G", "-XX:TieredStopAtLevel=1", "-Dcom.mojang.eula.agree=true", "-jar", PAPER, "--nogui"));
        for (String plugin : PLUGINS) {
            arguments.add("-add-plugin=" + plugin);
        }
        process = java(folder, arguments.toArray(String[]::new));
        await("the server to start", 180, () -> !process.isAlive() || logged("Done (") > 0);
        rcon = new Socket(InetAddress.getLoopbackAddress(), rconPort);
        rcon.setSoTimeout(20_000);
        rcon(3, "wake");
    }

    private static Process java(Path folder, String... arguments) throws IOException {
        List<String> command = new ArrayList<>(List.of(System.getProperty("java.home") + "/bin/java", "-DbundlerRepoDir=" + HOME.resolve("paper"), "-Djava.io.tmpdir=" + folder));
        command.addAll(List.of(arguments));
        return new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true)
                .redirectOutput(folder.resolve("console.log").toFile()).start();
    }

    String run(String command) {
        try {
            return rcon(2, command).replaceAll("§.", "").strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String rcon(int kind, String text) throws IOException {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        rcon.getOutputStream().write(ByteBuffer.allocate(body.length + 14).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(body.length + 10).putInt(1).putInt(kind).put(body).array());
        DataInputStream in = new DataInputStream(rcon.getInputStream());
        byte[] answer = in.readNBytes(Integer.reverseBytes(in.readInt()));
        return new String(answer, 8, answer.length - 10, StandardCharsets.UTF_8);
    }

    FakeClient join(String name) throws IOException {
        return new FakeClient(this, name, true);
    }

    String boat(FakeClient near, String tag) {
        run("execute at %s run summon %s ~ ~ ~2 {Tags:[%s]}".formatted(near.name, protocol == 767 ? "boat" : "oak_boat", tag));
        return "@e[tag=" + tag + ",type=!player,limit=1]";
    }

    void await(String what, BooleanSupplier check) {
        await(what, 10, check);
    }

    private static void await(String what, int seconds, BooleanSupplier check) {
        for (int i = 0; i < seconds * 100; i++) {
            if (check.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("Waited in vain for " + what);
    }

    int logged(String text) {
        try {
            return Files.readString(folder.resolve("console.log"), StandardCharsets.ISO_8859_1).split(Pattern.quote(text), -1).length - 1;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    String read(String file) throws IOException {
        return Files.readString(folder.resolve(file));
    }

    void write(String file, String text) throws IOException {
        Files.createDirectories(folder.resolve(file).getParent());
        Files.writeString(folder.resolve(file), text);
    }

    void restart() throws Exception {
        close();
        start();
    }

    void stop() throws IOException {
        run("stop");
        rcon.close();
        await("the server to stop", 60, () -> !process.isAlive());
    }

    @Override
    public void close() throws IOException {
        stop();
        assertEquals(0, logged("dev.muggel.wake"), "errors of Wake in " + folder.resolve("console.log"));
    }

    private static ServerSocket reservePorts() {
        for (int port = 20_000; ; port += 100) {
            try {
                return new ServerSocket(port, 1, InetAddress.getLoopbackAddress());
            } catch (IOException e) {
                // another test run has it
            }
        }
    }
}