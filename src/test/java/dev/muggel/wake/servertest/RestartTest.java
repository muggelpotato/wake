package dev.muggel.wake.servertest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Execution(ExecutionMode.CONCURRENT)
class RestartTest {
    private static final String OBU_ON = "features:\n  obu: true\n";
    private static final String FORGETFUL = OBU_ON + "obu:\n  persistent-player-states: false\n";

    @Test
    void doesNothingWhileObuIsOff() throws Exception {
        try (Server server = new Server("off", null); FakeClient client = server.join("Visitor")) {
            assertTrue(server.read("plugins/wake/config.yml").contains("obu: false"));
            assertFalse(client.seesCommand("wobu"));
            assertTrue(server.run("wobu stepsize 1.2 Visitor").contains("Unknown"));
            assertEquals("0 listeners", server.run("listeners"));
            assertFalse(Files.exists(server.folder.resolve("plugins/wake/wake.db")));
            assertEquals(List.of(), client.obuMessages);
        }
    }

    @Test
    void playerKeepsSettings() throws Exception {
        try (Server server = new Server("player", OBU_ON)) {
            try (FakeClient client = server.join("Racer")) {
                server.run("wobu stepsize 1.2 Racer");
                client.awaitStepSize(1.2);
                server.run("kill Racer");
                client.awaitRespawn(client::clickRespawn);
                client.awaitStepSize(1.2);
                client.awaitRespawn(() -> server.run("execute in the_nether run tp Racer 0 100 0"));
                client.awaitStepSize(1.2);
            }
            try (FakeClient client = server.join("Racer")) {
                client.awaitStepSize(1.2);
            }
            try (FakeClient ignored = new FakeClient(server, "Racer", false)) {
                Thread.sleep(500); // time for the database to answer
                assertEquals("Wake » stepsize 0.0 (default)", server.run("execute as Racer run wobu stepsize"));
            }
            server.restart();
            try (FakeClient client = server.join("Racer")) {
                client.awaitStepSize(1.2);
            }
        }
    }

    @Test
    void forgetsPlayersWithoutPersistentStates() throws Exception {
        try (Server server = new Server("forget", FORGETFUL)) {
            try (FakeClient client = server.join("Racer"); FakeClient other = server.join("Other")) {
                server.run("wobu stepsize 1.2 Racer");
                client.awaitStepSize(1.2);
                server.write("plugins/wake/config.yml", OBU_ON);
                server.run("wake reload");
                server.run("wobu stepsize 1.3 Other");
                other.awaitStepSize(1.3);
            }
            try (FakeClient client = server.join("Racer"); FakeClient other = server.join("Other")) {
                other.awaitStepSize(1.3);
                assertEquals(0, client.stepSize());
                server.write("plugins/wake/config.yml", FORGETFUL);
                server.run("wake reload");
            }
            try (FakeClient other = server.join("Other")) {
                Thread.sleep(500); // time for the database to answer
                assertEquals(0, other.stepSize());
                server.write("plugins/wake/config.yml", OBU_ON);
                server.run("wake reload");
            }
            try (FakeClient other = server.join("Other")) {
                Thread.sleep(500);
                assertEquals(0, other.stepSize());
                server.run("wobu stepsize 1.3 Other");
                other.awaitStepSize(1.3);
            }
            server.write("plugins/wake/config.yml", FORGETFUL);
            server.restart();
            server.write("plugins/wake/config.yml", OBU_ON);
            server.run("wake reload");
            try (FakeClient other = server.join("Other")) {
                Thread.sleep(500);
                assertEquals(0, other.stepSize());
            }
        }
    }

    @Test
    void boatKeepsSettings() throws Exception {
        try (Server server = new Server("boat", OBU_ON)) {
            try (FakeClient client = server.join("Driver")) {
                String boat = server.boat(client, "driver");
                server.run("wobu stepsize 1.4 " + boat);
                client.ride(boat);
            }
            server.restart();
            // the server sends the boat before it knows about OBU
            try (FakeClient client = new FakeClient(server, "Driver", false)) {
                client.await("the boat", client::rides);
                client.registerObu();
                client.awaitStepSize(1.4);
            }
        }
    }

    @Test
    void updatesFiles() throws Exception {
        try (Server server = new Server("update", null)) {
            String config = server.read("plugins/wake/config.yml").replace("\r\n", "\n");
            String english = server.read("plugins/wake/lang/en_us.yml").replace("\r\n", "\n");
            assertEquals(0, server.logged("Updated"));

            server.write("plugins/wake/.defaults/config.yml", config.replaceAll("(?s)\n\nobu:.*", "").replace("en_us", "en_gb"));
            server.write("plugins/wake/config.yml", "# mine\n" + config.replaceAll("(?s)\n\nobu:.*", "").replace("en_us", "en_gb").replace("obu: false", "obu:   true"));
            server.write("plugins/wake/.defaults/lang/en_us.yml", english.replace("Reloaded configuration", "Old text"));
            server.write("plugins/wake/lang/en_us.yml", english.replace("Reloaded configuration", "Old text").replace("No target found", "Who?"));
            server.restart();
            assertEquals("# mine\n" + config.replace("obu: false", "obu:   true"), server.read("plugins/wake/config.yml"));
            assertEquals(english.replace("No target found", "Who?"), server.read("plugins/wake/lang/en_us.yml"));
            assertEquals("Wake » Who?", server.run("wobu stepsize 1"));
        }
    }

    @Test
    void updatesRepairedFiles() throws Exception {
        try (Server server = new Server("repaired", null)) {
            String fourSpaces = "obu:\n    persistent-player-states: true\n";
            server.write("plugins/wake/.defaults/config.yml", server.read("plugins/wake/config.yml").replaceAll("\n.*show-defaults.*", ""));
            server.write("plugins/wake/config.yml", fourSpaces);
            server.restart();
            assertEquals(fourSpaces, server.read("plugins/wake/config.yml"));
            assertEquals(1, server.logged("Couldn't update config.yml"));

            server.write("plugins/wake/config.yml", "obu:\n  persistent-player-states: true\n");
            server.restart();
            assertTrue(server.read("plugins/wake/config.yml").contains("show-defaults"));
        }
    }

    @Test
    @SuppressWarnings("resource")
    void needsDatabaseAtStartup() throws Exception {
        Server server = new Server("broken", null);
        server.stop();
        server.write("plugins/wake/config.yml", OBU_ON);
        server.write("plugins/wake/wake.db", "not a database".repeat(100));
        server.start();
        assertTrue(server.run("wobu").contains("Unknown"));
        assertEquals(1, server.logged("the database can't be opened"));
        server.stop(); // close() would complain about the error in the log
    }
}