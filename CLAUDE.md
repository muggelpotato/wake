# Wake

Paper plugin for boat racing servers, made of separate features. One jar for Paper 1.21 to 26.x.

## Commands

- Build and test: `./gradlew build`
- Test on real servers with a fake client: `./gradlew serverTest`. For a single test
  `./gradlew serverTest1.21.1 --tests '*boatOverridesDriver'`
- Compile against every supported Paper version: `./gradlew checkVersions`
- List newer versions of Paper and the libraries: `./gradlew dependencyUpdates --refresh-dependencies`
- Test server: `./gradlew run26.4.1`, for any supported version, in `run/<version>`. Stop it with `stop` in its
  console (scripts can pipe it in). Ending the Gradle task kills the server without saving.

## Rules

- Write clean, readable and compact code that is robust and fast, without overengineering.
- Add an abstraction only when two places need it today.
- Start with the simplest version and say what each extra costs before building it. Push back when a request isn't the
  cleanest solution.
- Add a safeguard only for what can happen in normal use, and only if it would otherwise lose data, stop something or
  be hard to find.
- Look for a library before writing a lot of code for a simple feature. It has to be trustworthy, small, regularly
  updated and not hyper specific. Keep libraries few.
- Use only the Paper API, no NMS. The lag fix is the one exception.
- API added after Paper 1.21 is missing on older servers. Check that it exists before calling it.
- Use the Bukkit API only on the main thread.
- Run database, file and network work off the main thread. Only startup and `/wake reload` read files on it.
- Keep UUIDs in fields, not `Player` or `Entity` objects.
- React to events instead of checking every tick.
- Commands use vanilla argument types and selectors, act on the executor and check the sender's permission.
- Player text lives in the language file. Insert player input as plain text.
- SQL uses prepared statements and works on SQLite and MariaDB.
- Every feature is off by default and registers nothing while it is off.
- Each feature has its own root command. `/wake` only manages the plugin.
- Features use each other only through their public class, never in a circle.
- Never change a test only to make it pass. If behavior changes on purpose, say so.
- No javadoc. Comment only what the code can't show.
- Write texts, code and comments in American English.
