# Wake

Paper plugin for boat racing servers, made of separate features. One jar for Paper 1.21 to 26.x.

## Commands

- Build and test: `./gradlew build`
- Compile against every supported Paper version: `./gradlew checkVersions`
- Test server: `./gradlew runServer`. Stop it with `stop` over RCON (localhost:25575), because ending the
  Gradle task leaves the server running.

## Rules

- Write clean, readable and compact code that is robust and fast, without overengineering.
- Add an abstraction only when two places need it today.
- Use only the Paper API, no NMS. The lag fix is the one exception.
- API added after Paper 1.21 is missing on older servers. Check that it exists before calling it.
- Use the Bukkit API only on the main thread.
- Run database, file and network work off the main thread.
- Keep UUIDs in fields, not `Player` or `Entity` objects.
- React to events instead of checking every tick.
- Commands use vanilla argument types and selectors, act on the executor and check the sender's permission.
- Player text lives in the language file. Insert player input as plain text.
- SQL uses prepared statements and works on SQLite and MariaDB.
- Every feature is off by default and registers nothing while it is off.
- Each feature has its own root command. `/wake` only manages the plugin.
- Features use each other only through their public class, never in a circle.
- Never change a test only to make it pass. If behaviour changes on purpose, say so.
