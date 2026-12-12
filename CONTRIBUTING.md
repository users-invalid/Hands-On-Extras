# Contributing to Hands On Extras

Thanks for wanting to help. Bug reports, fixes and ideas are all welcome.

## Reporting a bug

Open an issue with the Bug report template. Please include:

- Minecraft version and loader (Forge 1.20.1 or NeoForge 1.21.1)
- Hands On Extras version, plus your Hands-On Delight / Hands On Vanilla and Diegesis versions
- What you did, what you expected, and what happened
- Your `latest.log` (and the crash report if it crashed)
- A screenshot or short clip if it's visual

## Suggesting something

Open an issue with the Feature request template and describe what you'd like and why.

## Sending a fix (pull request)

1. Fork the repo and make a branch for your change.
2. Keep each pull request to one fix or feature.
3. If the change applies to both versions, change both `forge-1.20.1/` and `neoforge-1.21.1/`. The 1.20.1 code uses SRG names (`m_xxxxx_`), the 1.21.1 code uses Mojang names.
4. Explain what you changed and how you tested it.
5. Open the pull request. usersinvalid reviews every one and may accept, ask for changes, or close it.

## Code layout

- `src/com/handsonextras/` : main mod class, config, recipes, tags
- `src/com/handsonextras/client/` : everything you see: the bag, hands and arms, 3D bowls, bottles, buckets, axe, sandwiches
- `src/com/handsonextras/station/` : server-side station logic (cutting board, pours, sandwich slam)
- `src/com/handsonextras/mixin/` : hooks into Hands-On Delight, Diegesis and Minecraft
- `resources/` : models, textures, sounds, data, mod metadata and the mixin config

## Note on the bowl-scooping classes

The classes in `com.handsonextras.serve` (BowlServe, MathLite) are included in the released jar but their source is not in this repo yet. `serve/Bridge.java` is how the rest of the mod talks to them.

## License of contributions

This project is All Rights Reserved. By opening a pull request you agree that your contribution may be included in Hands On Extras and distributed by usersinvalid under the project's license, and you confirm the work is your own.
