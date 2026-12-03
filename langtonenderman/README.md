# Langton's Enderman (NeoForge 1.21.1)

An Enderman whose vanilla brain is replaced by a blind, Langton's-ant style automaton.
He carries infinite orange concrete, sees only the column directly in front of him and
follows five rules:

| What he sees (dh = frontTop - feetY) | Action |
|---|---|
| dh >= 2  two-block wall  | place block under himself, step forward (jump if needed) |
| dh == 1  single wall     | dig under himself, step forward |
| dh == 0  level ground    | dig under himself, turn left, step forward |
| dh == -1 one block down  | place block under himself, turn left, step forward |
| dh <= -2 drop            | place block under himself, step forward |

## Commands (op level 2)

    /langton setspawn [x y z]   designate the start point (default: your feet)
    /langton start              spawn if needed and run
    /langton stop               pause
    /langton speed <n>          n steps per second (0.05 - 1000)
    /langton step               one manual step
    /langton restart            restore every changed block, respawn at the spawn point
    /langton status             show state

## Building

### Windows - one click, nothing pre-installed

Unzip the project and **double-click `build.bat`**. It automatically:

1. looks for Java **21 exactly** (`JAVA_HOME` / `PATH`) and otherwise downloads
   Eclipse Temurin JDK 21 to `.build\jdk` (no admin rights, no system changes).
   Java 22+ is deliberately ignored: Gradle 8.10.2 crashes on Java 25 with
   `Unsupported class file major version 69`, and NeoForge 1.21.1 targets 21;
2. downloads Gradle 8.10.2 to `.build\gradle` and generates the Gradle wrapper
   (`gradlew.bat`, `gradle/wrapper/...`) so the project is IDE-ready afterwards;
3. runs `gradlew --no-daemon build`, during which Gradle downloads NeoForge
   21.1.113, ModDevGradle and all Minecraft/library artifacts from the NeoForged
   and Mojang mavens;
4. copies the finished **`dist\langtonenderman-1.0.0.jar`** next to `mods`-ready,
   and prints the install path.

First run needs internet and roughly 1.5-2.5 GB of disk (JDK + Gradle + NeoForge
caches). Later builds are incremental and take seconds. Everything the script
downloads lives inside `.build\` - delete that folder to reclaim the space.

Flaky connections are handled: `gradle.properties` raises Gradle's HTTP timeouts
to 180 s and its repository retries to 10 with backoff, and both build scripts
re-run the whole build up to 3 times, keeping every artifact that already made
it into `.gradle\`. So a `Read timed out` on `maven.neoforged.net` usually just
means "run it again" - and the script does that for you.

If PowerShell is restricted on your machine, run it as:
`powershell -ExecutionPolicy Bypass -File .\build.bat` (or just allow scripts).
The build output jar is the non-`sources` entry in `dist\`.

### Linux / macOS

    chmod +x build.sh
    ./build.sh

Same behavior: JDK/Gradle are fetched only if missing, the jar lands in `dist/`.

### Manual / IDE build

    ./gradlew build     # or: gradlew.bat build
    # jar -> build/libs/langtonenderman-1.0.0.jar

Open the folder in IntelliJ IDEA and use the generated `runClient` / `runServer`
tasks to test without installing the jar.

### Ready-made jar via GitHub Actions (no local build at all)

The project includes `.github/workflows/build.yml`. Push it to GitHub and every
push to `main` compiles the mod on GitHub's runners (Temurin JDK 21 + Gradle
8.10.2, fast network - no local Java/Gradle needed) and uploads
`langtonenderman-1.0.0.jar` as a workflow artifact: Actions tab -> latest run ->
Artifacts -> `langtonenderman`.

Push a tag such as `v1.0.0` and the same jar is attached to a GitHub Release,
giving you a permanent direct download link:

    https://github.com/<USER>/<REPO>/releases/latest/download/langtonenderman-1.0.0.jar

### Test it in a dev client

    ./gradlew runClient      # Windows: gradlew.bat runClient
    # then in chat (needs cheats/op):
    /langton setspawn
    /langton speed 5
    /langton start

## Notes

* All logic is server side; the mod works on dedicated servers and in singleplayer.
* The chunk under the enderman is force-loaded so he keeps working while you are away.
* Original block states are saved (SavedData) so `restart` is lossless even after a reboot.
