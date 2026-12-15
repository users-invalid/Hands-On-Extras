<p align="center">
  <img src=".github/assets/banner.png" alt="Hands On Extras" width="100%">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Forge-1.20.1-1E2E3E?style=for-the-badge" alt="Forge 1.20.1">
  <img src="https://img.shields.io/badge/NeoForge-1.21.1-D7742F?style=for-the-badge" alt="NeoForge 1.21.1">
  <br>
  <img src="https://img.shields.io/badge/license-All%20Rights%20Reserved-8B5A2B?style=for-the-badge" alt="All Rights Reserved">
  <a href="https://github.com/users-invalid/Hands-On-Extras/issues"><img src="https://img.shields.io/github/issues/users-invalid/Hands-On-Extras?style=for-the-badge&color=C8A060" alt="Issues"></a>
  <a href="https://discord.gg/dHavSkcbzA"><img src="https://img.shields.io/badge/Discord-Join-5865F2?style=for-the-badge&logo=discord&logoColor=white" alt="Discord"></a>
</p>

<h3 align="center">Cook, chop and pour with your own two hands.</h3>

---

## About

**Hands On Extras** is an add-on for Hands-On Delight and Hands On Vanilla that makes cooking and crafting even more hands-on. Instead of clicking through menus, you reach into a food bag, swing an axe into a log, tip a bottle over your sandwich and fillet a fish one cut at a time. Everything you work with is a real 3D object you can see in your hands and on the station.

It's built on Diegesis, and it leaves Hands-On Delight's own code untouched.

> **Tip:** to make a chopping block, hold an axe over a log and press **R**.

## Features

### 🎒 3D food bag
Reach into a bag for your ingredients instead of scrolling an item strip. At cooking stations it shows what fits a recipe; at furnaces, crafting tables, chests and the like it shows everything. Set its spot and size once per station and it stays there.

### 🪓 Chopping blocks for every wood
- Carve one from any log with your axe (**R**).
- Split logs with a real two-handed axe swing.
- The axe can get stuck in the log, leaving a real crack, and stays there until you pull it out.
- Press **R** to leave the axe in the log on purpose.
- The log, axe and planks stay on the block when you walk away.

### 🐟 Fish prep and spearfishing
- Scale, gut, behead, split and fillet a fish on the cutting board, one step at a time.
- Catch fish with a spear, then press **G** to take them off.

### 🥣 3D bowls, bottles and buckets
Tip and pour them by hand, right onto the board, pot or plate. Each one can be turned off in the settings if you want the original look.

### 🥪 Sandwiches and skewers
Build them piece by piece, then slam the sandwich together. 3D bread can be turned off too.

### 🔪 And a few more
- Knife tricks on the cutting board (**R**)
- Salt your steak in the pan
- Karate-chop a melon (**R**)
- Full-length arms option
- A couple of secrets on the cutting board...

## Controls

| Control | Default key |
|---|---|
| Make a chopping block (hold an axe, look at a log) | **R** |
| Leave the axe in the log (at the chopping block) | **R** |
| Knife tricks (at the cutting board) | **R** |
| Take fish off your spear | **G** |
| Reset the bag setup (at a station) | **B** |
| Mastery panel (at a chopping block) | **M** |
| Settings | Not set: pick one, or open Mods > Hands On Extras > Config |

Every key can be changed in Controls > Hands On Extras.

## Languages

English, Spanish, Russian and Ukrainian, following Minecraft's own language setting. To add another, copy `en_us.json` from `assets/handsonextras/lang/`, translate it and open a pull request.

## Requirements

| Mod | |
|---|---|
| Hands-On Delight | **Required** |
| Diegesis | **Required** (comes with Hands-On Delight) |
| Farmer's Delight | **Required** on 1.20.1 |
| Hands On Vanilla | Optional: its stations use the food bag |
| Extra Delight | Optional: 3D Extra Delight buckets |

**Loaders:** Minecraft 1.20.1 Forge, or Minecraft 1.21.1 NeoForge.

**Recommended:** the Fresh Buckets resource pack for the most consistent bucket look, and Punchy (Animation Mod) for smoother hand animations.

## Installing

1. Install Hands-On Delight (and its requirements) for your Minecraft version.
2. Download the Hands On Extras jar for the same version and loader.
3. Drop it into your `mods` folder and launch.

## Repository layout

```
forge-1.20.1/       Forge 1.20.1 version (Gradle, Mojang names)
  src/              Java code, including the mixins
  resources/        textures, models, sounds, data, mod metadata
neoforge-1.21.1/    NeoForge 1.21.1 version (Gradle, Mojang names)
  src/
  resources/
```

## Bugs, ideas and contributing

- **Join the Discord:** https://discord.gg/dHavSkcbzA for help, bug reports and updates.
- **Found a bug?** [Open an issue](https://github.com/users-invalid/Hands-On-Extras/issues/new/choose) and attach your `latest.log`.
- **Have an idea?** Open a feature request.
- **Want to fix something?** Fork the repo and open a pull request. See [CONTRIBUTING.md](CONTRIBUTING.md) and [BUILDING.md](BUILDING.md).

## Credits

- **usersinvalid**: creator, design and direction. Built with help from AI (Claude) for parts of the code.
- **Hands-On Delight** by Pocky: the mod this builds on. Hands On Extras is a fan add-on, not affiliated with or endorsed by its author.
- **Fresh Buckets ("3D Buckets in UI")** by cyberia: the 3D bucket models and textures, bundled with full credit.
- **Farmer's Delight, Extra Delight and Hands On Vanilla**: the mods this plays nicely with.

## License

**All Rights Reserved.** © 2026 usersinvalid.
The code is public so it can be read, reviewed and improved through pull requests to this repo. Please don't copy, reupload or repackage Hands On Extras anywhere else. See [LICENSE](LICENSE).

<p align="center">
  <img src=".github/assets/logo.png" alt="" width="96">
</p>
