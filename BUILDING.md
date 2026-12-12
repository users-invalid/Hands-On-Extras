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

## Forge 1.20.1

Not on Gradle yet. Its code is written against Forge's SRG names (`m_91087_()` and so on) instead of readable
Mojang names, so it has to be converted first. That's planned. Until then, fixes for 1.20.1 are welcome as pull
requests (mirror your 1.21.1 change by hand) and the author builds them.
