package dev.muggel.wake.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FileUpdateTest {
    private static final String OLD_DEFAULTS = """
            # old header
            language: en_us

            boats:
              # old comment
              speed: 5
              color: red # old hint
              worlds: [ice]
              title: "Race #1"
              unused: 1
              old:
                size: 1
            """;
    private static final String NEW_DEFAULTS = """
            # new header
            language: en_us

            boats:
              # new comment
              speed: 6
              # how high they jump
              jump: 2
              color: blue # new hint
              worlds: [ice, nether]
              title: "Lap #1"

            # where Wake saves
            database:
              type: "sqlite" # or mariadb
              login:
                name: wake
            """;

    @Test
    void updatesWhatNobodyChanged() {
        assertEquals(NEW_DEFAULTS.replace("en_us", "de_de"), FileUpdate.update(OLD_DEFAULTS.replace("en_us", "de_de"), OLD_DEFAULTS, NEW_DEFAULTS));
    }

    @Test
    void keepsWhatAdminsChanged() {
        assertEquals("""
                # mine
                language:   "de_de"

                boats:
                  # new comment
                  speed: 6 # ask Tom
                  # how high they jump
                  jump: 2
                  worlds:
                    # home
                    - ice # the best
                    #- end
                  # my note

                  title: "Race #2"
                  #color: red
                  older: 1

                # where Wake saves
                database:
                  type: "sqlite" # or mariadb
                  login:
                    name: wake
                # the end
                """, FileUpdate.update("""
                # mine
                language:   "de_de"

                boats:
                  # old comment
                  speed: 5 # ask Tom
                  worlds:
                    # home
                    - ice # the best
                    #- end
                  # my note

                  # not for long
                  unused: 3 # really
                  title: "Race #2"
                  old:
                    size: 3
                    own: 2
                  #color: red
                  older: 1
                # the end
                """, OLD_DEFAULTS, NEW_DEFAULTS));
    }

    @Test
    void treatsListsAsOneValue() {
        String oldDefaults = "models:\n  - a\n  - b # hint\nspeed: 5\n";
        String newDefaults = "models:\n  - name: c\n    size: 2\n  - d\n  - e\nspeed: 5\n";
        String current = "models:\n  - a\n  # my own\n  - f\n  - g\n  - h\n  - i\nspeed: 5\n";
        assertEquals(newDefaults, FileUpdate.update(oldDefaults, oldDefaults, newDefaults));
        assertEquals(oldDefaults, FileUpdate.update(newDefaults, newDefaults, oldDefaults));
        assertEquals(current, FileUpdate.update(current, oldDefaults, newDefaults));
        assertEquals(current, FileUpdate.update(current, oldDefaults, "models: []\nspeed: 5\n"));
        assertEquals("speed: 5\n", FileUpdate.update(current, oldDefaults, "speed: 5\n"));
    }

    @Test
    void addsOptionsToSectionsWithComment() {
        String current = "obu: # physics\n  a: 5\n";
        String oldDefaults = "obu:\n  a: 1\n";
        String newDefaults = "obu:\n  a: 1\n  b: 2\n";
        assertEquals("obu: # physics\n  a: 5\n  b: 2\n", FileUpdate.update(current, oldDefaults, newDefaults));
    }

    @Test
    void addsOptionsAtTheTop() {
        String oldDefaults = "# header\nb: 2\n";
        String newDefaults = "# header\na: 1\n\nb: 2\n";
        assertEquals(newDefaults, FileUpdate.update(oldDefaults, oldDefaults, newDefaults));
    }

    @Test
    void readsLongTextsAndByteOrderMarks() {
        String current = "a: \"" + "x".repeat(100_000) + "\"\n";
        assertEquals(current + "b: 2\n", FileUpdate.update("\uFEFF" + current, "", "a: 1\nb: 2\n"));
    }

    @Test
    void refusesToMoveOptions() {
        String fourSpaces = "obu:\n    a: 5\n";
        String oldDefaults = "obu:\n  a: 1\n";
        String newDefaults = "obu:\n  limits:\n    b: 2\n  a: 1\n";
        assertThrows(IllegalArgumentException.class, () -> FileUpdate.update(fourSpaces, oldDefaults, newDefaults));
    }

    @Test
    void leavesDeletedSectionsOut() {
        assertEquals("language: en_us\n" + NEW_DEFAULTS.substring(NEW_DEFAULTS.indexOf("\n# where")), FileUpdate.update("language: en_us\n", OLD_DEFAULTS, NEW_DEFAULTS));
    }
}