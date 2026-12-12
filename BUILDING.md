# Building Hands On Extras

## NeoForge 1.21.1 (Gradle)

1. Install a JDK 21, or let Gradle fetch one by itself.
2. Download these mods for NeoForge 1.21.1 and put the jars in `neoforge-1.21.1/libs/`:
   - Hands-On Delight (1.8.0 or newer)
   - Diegesis (1.0.0-beta.22 or newer)
   - Farmer's Delight
3. In `neoforge-1.21.1/`:
   - `./gradlew build` builds the jar into `build/libs/`
   - `./gradlew runClient` starts a test game with the mod (and everything in `libs/`)
   - Open the `neoforge-1.21.1` folder in IntelliJ IDEA as a Gradle project to work on it in the IDE.

`compat-stubs/compat-stubs.jar` holds only the method signatures (no code) of the optional mods Hands On Extras
supports, so it compiles without all of them installed. It is never packed into the mod.

If the build fails, please open an issue with the error: the Gradle setup is new.

## Forge 1.20.1 (Gradle)

Same as above, in `forge-1.20.1/`, with a JDK 17 and the Forge 1.20.1 versions of the mods in `forge-1.20.1/libs/`:
Hands-On Delight (1.7.0 or newer), Diegesis (1.0.0-beta.19 or newer) and Farmer's Delight (1.20.1-1.3.1 or newer).
It uses ModDevGradle's Forge flavour: the code is in readable Mojang names, and the built jar gets Forge's SRG names.

Some reflection and mixin target names in the 1.20.1 code are written as strings with both names (for example
`{"render", "m_114384_"}`) on purpose: the SRG one is what Forge uses in a real game. Keep both when you change them.

The 1.20.1 code was converted from SRG names (`m_91087_()`) to Mojang names (`getInstance()`) for this Gradle setup,
so a name or two may come out wrong: if it fails to compile, open an issue with the error.
