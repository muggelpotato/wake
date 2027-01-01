package dev.muggel.wake.servertest;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerTest {
    private static Server server;

    @BeforeAll
    static void start() throws Exception {
        server = new Server("main", "features:\n  obu: true\n");
    }

    @AfterAll
    static void stop() throws Exception {
        server.close();
    }

    @Test
    void jarOnlyContainsWakeAndObuLibrary() throws IOException {
        try (JarFile jar = new JarFile(Server.PLUGINS.getFirst())) {
            List<String> strangers = jar.stream().filter(file -> !file.isDirectory()).map(Object::toString)
                    .filter(file -> !file.matches("(dev/muggel/wake|io/github/openboatutils)/.*|META-INF/(MANIFEST.MF|licenses/openboatutils.txt)|(plugin|config).yml|lang/en_us.yml")).toList();
            assertEquals(List.of(), strangers);
            assertNotNull(jar.getEntry("META-INF/licenses/openboatutils.txt"));
        }
    }

    @Test
    void changesOwnSettingAtOnce() throws IOException {
        try (FakeClient client = server.join("Owner")) {
            server.run("permission Owner wake.obu.stepsize true");
            client.command("wobu stepsize 1.2");
            client.awaitStepSize(1.2);
        }
    }

    @Test
    void acceptsNamesUuidsAndSelectors() throws IOException {
        try (FakeClient first = server.join("TargetA"); FakeClient second = server.join("TargetB")) {
            server.run("wobu stepsize 1.1 TargetA");
            first.awaitStepSize(1.1);
            server.run("wobu stepsize 1.2 " + first.uuid);
            first.awaitStepSize(1.2);

            String boat = server.boat(first, "targets");
            server.run("tag TargetA add targets");
            server.run("tag TargetB add targets");
            server.run("execute at TargetA run summon armor_stand ~ ~ ~ {Tags:[targets]}");
            String answer = server.run("wobu stepsize 1.3 @e[tag=targets]");
            assertEquals("Wake » stepsize 1.3 [3]\nWake » Skipped 1: not a player or boat", answer);
            first.awaitStepSize(1.3);
            second.awaitStepSize(1.3);
            server.run("wobu stepsize 1.4 @a[tag=targets]");
            first.awaitStepSize(1.4);
            server.run("kill @e[tag=targets,type=armor_stand]");
            first.ride(boat);
            first.awaitStepSize(1.3);
        }
    }

    @Test
    void worksFromExecuteCommandBlocksAndConsole() throws IOException {
        try (FakeClient client = server.join("Executor")) {
            server.run("execute as Executor run wobu stepsize 1.1");
            client.awaitStepSize(1.1);
            server.run("execute at Executor run setblock ~ ~3 ~ command_block{auto:1b,Command:\"wobu stepsize 1.2 Executor\"}");
            client.awaitStepSize(1.2);
            client.ride(server.boat(client, "executor"));
            server.run("execute as Executor on vehicle run wobu stepsize 1.3");
            client.awaitStepSize(1.3);
            assertEquals("Wake » No target found", server.run("wobu stepsize 1.4"));
            assertEquals("Wake » No target found", server.run("wobu stepsize 1.4 @a[name=Nobody]"));
        }
    }

    @Test
    void showsValueSourceAndDefault() throws IOException {
        try (FakeClient client = server.join("Reader")) {
            String show = "execute as Reader run wobu stepsize";
            assertEquals("Wake » stepsize 0.0 (default)", server.run(show));
            server.run("wobu stepsize 1.2 Reader");
            assertEquals("Wake » stepsize 1.2 (0.0)", server.run(show));
            String boat = server.boat(client, "reader");
            client.ride(boat);
            assertEquals("Wake » stepsize 1.2 (0.0)", server.run(show));
            server.run("wobu stepsize 1.3 " + boat);
            assertEquals("Wake » stepsize 1.3 (0.0) from boat", server.run(show));
            String config = server.read("plugins/wake/config.yml");
            server.write("plugins/wake/config.yml", config.replace("show-defaults: true", "show-defaults: false"));
            server.run("wake reload");
            assertEquals("Wake » stepsize 1.3 from boat", server.run(show));
            server.write("plugins/wake/config.yml", config);
            server.run("wake reload");
        }
    }

    @Test
    void refusesNegativeNumbers() throws IOException {
        try (FakeClient client = server.join("Negative")) {
            server.run("wobu stepsize 1.2 Negative");
            assertTrue(server.run("wobu stepsize -1 Negative").contains("Float must not be less than 0.0"));
            client.awaitStepSize(1.2);
        }
    }

    @Test
    void boatOverridesDriver() throws IOException {
        try (FakeClient first = server.join("DriverA"); FakeClient second = server.join("DriverB")) {
            server.run("wobu stepsize 1.2 DriverA");
            String boat = server.boat(first, "driven");
            server.run("wobu stepsize 1.5 " + boat);
            first.ride(boat);
            first.awaitStepSize(1.5);
            server.run("wobu stepsize 1.6 " + boat);
            first.awaitStepSize(1.6);
            server.run("ride DriverA dismount");
            first.awaitStepSize(1.2);
            second.awaitRespawn(() -> server.run("execute in the_nether run tp DriverB 0 100 0"));
            second.awaitRespawn(() -> server.run("tp DriverB DriverA"));
            second.ride(boat);
            second.awaitStepSize(1.6);
        }
    }

    @Test
    void ignoresOtherKindsOfNumbersOnBoats() throws IOException {
        try (FakeClient client = server.join("Summoner")) {
            String boat = server.boat(client, "summoned");
            server.run("data merge entity " + boat + " {BukkitValues:{\"wake:obu.stepsize\":1.25}}");
            assertEquals("Wake » stepsize 0.0 (default)", server.run("execute as " + boat + " run wobu stepsize"));
            assertEquals("Wake » stepsize 1.3", server.run("wobu stepsize 1.3 " + boat));
        }
    }

    @Test
    void skipsPlayersWithoutObu() throws IOException {
        try (FakeClient client = new FakeClient(server, "Vanilla", false)) {
            assertEquals("Wake » Skipped 1: no OBU", server.run("wobu stepsize 1.2 Vanilla"));
            assertEquals("Wake » stepsize 0.0 (default)", server.run("execute as Vanilla run wobu stepsize"));
            String boat = server.boat(client, "vanilla");
            server.run("wobu stepsize 1.2 " + boat);
            client.ride(boat);
            assertEquals(List.of(), client.obuMessages);
        }
    }

    @Test
    void neverWaitsForDatabase() throws Exception {
        try (FakeClient client = server.join("Saver")) {
            try (FakeClient other = server.join("Loader")) {
                server.run("wobu stepsize 1.4 Loader");
                other.awaitStepSize(1.4);
            }
            try (Connection lock = DriverManager.getConnection("jdbc:sqlite:" + server.folder.resolve("plugins/wake/wake.db"))) {
                lock.createStatement().execute("BEGIN EXCLUSIVE");
                long start = System.nanoTime();
                server.run("wobu stepsize 1.1 Saver");
                server.run("wobu stepsize 1.2 Saver");
                client.awaitStepSize(1.2);
                assertTrue(System.nanoTime() - start < 1_000_000_000);
                server.await("the warning", () -> server.logged("The database failed") == 1);
                try (FakeClient other = server.join("Loader")) {
                    other.awaitStepSize(1.4);
                }
                assertEquals(0, server.logged("The database works again"));
            }
            server.run("wobu stepsize 1.3 Saver");
            client.awaitStepSize(1.3);
            server.await("the database", () -> server.logged("The database works again") == 1);
        }
    }

    @Test
    void needsPermission() throws IOException {
        try (FakeClient client = server.join("Visitor")) {
            assertFalse(client.seesCommand("wobu"));
            assertTrue(client.command("wobu stepsize 1.2").contains("command.unknown"));
            server.run("permission Visitor wake.obu.stepsize true");
            client.await("/wobu", () -> client.seesCommand("wobu") && client.seesCommand("stepsize"));
            client.command("wobu stepsize 1.2");
            client.awaitStepSize(1.2);
        }
    }

    @Test
    void needsPermissionForOthers() throws IOException {
        try (FakeClient client = server.join("Racer"); FakeClient other = server.join("Other")) {
            server.run("permission Racer wake.obu.stepsize true");
            client.await("/wobu", () -> client.seesCommand("wobu"));
            assertFalse(client.seesCommand("target"));
            assertTrue(client.command("wobu stepsize 1.1 Other").contains("command.unknown.argument"));
            server.run("permission Racer minecraft.command.execute true");
            client.commandWithoutAnswer("execute as Other run wobu stepsize 1.1");
            client.command("wobu stepsize 1.2");
            client.awaitStepSize(1.2);
            assertEquals(0, other.stepSize());

            server.run("permission Racer minecraft.command.execute false");
            server.run("permission Racer wake.obu.target-others true");
            client.await("the target", () -> client.seesCommand("target"));
            client.command("wobu stepsize 1.3 Other");
            other.awaitStepSize(1.3);
            client.command("wobu stepsize 1.4 " + other.uuid);
            other.awaitStepSize(1.4);
            assertTrue(client.command("wobu stepsize 1.5 @a").contains("argument.entity.selector.not_allowed"));
        }
    }

    @Test
    void sendsOneMessageForManyTargets() throws IOException {
        try (FakeClient first = server.join("ManyA"); FakeClient ignored = server.join("ManyB")) {
            server.boat(first, "many");
            server.boat(first, "many");
            server.run("tag ManyA add many");
            server.run("tag ManyB add many");
            server.run("permission ManyA wake.obu true");
            server.run("permission ManyA minecraft.command.selector true");
            String answer = first.command("wobu stepsize 1.2 @e[tag=many]");
            assertEquals("Wake » stepsize 1.2 [4]", server.run("wobu stepsize 1.2 @e[tag=many]"));
            assertTrue(answer.contains("ManyA") && answer.contains("ManyB") && answer.contains("x2"));
        }
    }

    @Test
    void shortensLongLists() throws IOException {
        try (FakeClient client = server.join("Crowded")) {
            for (int i = 0; i < 24; i++) {
                server.run("execute at Crowded run summon armor_stand ~ ~ ~" + i + " {Tags:[crowd],CustomName:'\"Stand" + Math.min(i, 22) + "\"'}");
            }
            server.run("permission Crowded wake.obu true");
            server.run("permission Crowded minecraft.command.selector true");
            String answer = client.command("wobu stepsize 1.2 @e[tag=crowd,sort=nearest]");
            assertTrue(answer.contains("x2") && answer.contains("... and 3 more"));
            server.run("kill @e[tag=crowd]");
        }
    }

    @Test
    void reloadsFiles() throws Exception {
        try (FakeClient client = server.join("Admin")) {
            assertTrue(client.command("wake reload").contains("command.unknown"));
            server.run("permission Admin wake.reload true");
            String language = server.read("plugins/wake/lang/en_us.yml");
            server.write("plugins/wake/lang/en_us.yml", language.replace("Reloaded", "Read again"));
            assertTrue(client.command("wake reload").contains("Read again"));
            server.write("plugins/wake/lang/en_us.yml", "reload: [");
            assertTrue(server.run("wake reload").contains("Reload failed: "));
            server.write("plugins/wake/lang/en_us.yml", "reload: !failed");
            assertTrue(server.run("wake reload").contains("Reload failed: "));
            server.write("plugins/wake/lang/en_us.yml", language.replace("set: \"", "set: \"§9"));
            assertEquals("Wake » Reload failed: the text obu.set has to use tags like <red> instead of color codes", server.run("wake reload"));
            assertTrue(server.run("wobu stepsize 1.2 Admin").contains("stepsize 1.2"));
            server.write("plugins/wake/lang/en_us.yml", language);
            assertEquals("Wake » Reloaded configuration", server.run("wake reload"));
        }
    }

    @Test
    void closestPermissionDecides() throws IOException {
        try (FakeClient client = server.join("Member"); FakeClient operator = server.join("Operator")) {
            server.run("permission Member wake true");
            client.await("everything", () -> client.seesCommand("wake") && client.seesCommand("stepsize") && client.seesCommand("target"));
            server.run("permission Member wake.obu false");
            client.await("no /wobu", () -> client.seesCommand("wake") && !client.seesCommand("wobu"));
            server.run("permission Member wake.obu.stepsize true");
            client.await("/wobu without targets", () -> client.seesCommand("stepsize") && !client.seesCommand("target"));

            server.run("permission Member wake.obu.* true");
            assertTrue(client.command("wobu stepsize 1 Member").contains("command.unknown.argument"));
            server.run("permission Member wake.obu true");
            client.await("the target", () -> client.seesCommand("target"));
            server.run("permission Member wake.obu.* false");
            client.await("no targets", () -> client.seesCommand("stepsize") && !client.seesCommand("target"));

            server.run("op Operator");
            operator.await("/wobu", () -> operator.seesCommand("wobu"));
            server.run("permission Operator wake.obu false");
            operator.await("no /wobu", () -> !operator.seesCommand("wobu") && operator.seesCommand("wake"));
        }
    }

    @Test
    void aliasesWork() throws IOException {
        try (FakeClient client = server.join("Short")) {
            server.run("wakeobu stepsize 1.1 Short");
            client.awaitStepSize(1.1);
            server.run("wo stepsize 1.2 Short");
            client.awaitStepSize(1.2);
            assertEquals("Wake » Reloaded configuration", server.run("wa reload"));
        }
    }

    @Test
    void configPicksLanguage() throws IOException {
        String config = server.read("plugins/wake/config.yml");
        server.write("plugins/wake/lang/de_de.yml", "wake:\n  reload:\n    success: <reply>Neu geladen\n");
        server.write("plugins/wake/config.yml", config.replace("en_us", "de_de"));
        assertEquals("Wake » Neu geladen", server.run("wake reload"));
        assertEquals("Wake » No target found", server.run("wobu stepsize 1.2"));
        server.await("the warning", () -> server.logged("lang/de_de.yml is missing colors.primary") == 1);
        server.write("plugins/wake/config.yml", config.replace("en_us", "missing"));
        assertEquals("Wake » Reloaded configuration", server.run("wake reload"));
        server.write("plugins/wake/config.yml", config);
    }

    @Test
    void registersPermissions() {
        assertEquals("wake wake.obu wake.obu.stepsize wake.obu.target-others wake.reload", server.run("permissions"));
    }
}