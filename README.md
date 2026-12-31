<div align="center">
  <img width="650px" src="assets/banner.png" alt="HologramLib Banner">
  
  [![Discord](https://img.shields.io/badge/Discord_Server-7289DA?style=flat&logo=discord&logoColor=white)](https://discord.gg/2UTkYj26B4)
  [![Wiki](https://img.shields.io/badge/Documentation-Wiki-2dad10)](https://github.com/maximjsx/HologramLib/wiki)
  [![JitPack](https://jitpack.io/v/maximjsx/HologramLib.svg)](https://jitpack.io/#maximjsx/HologramLib)
  [![JavaDocs](https://img.shields.io/badge/API-Docs-2ECC71)](https://HologramLib.github.io/HologramLib/)
  [![GitHub Downloads](https://img.shields.io/github/downloads/maximjsx/HologramLib/total?color=2ECC71)](https://github.com/maximjsx/HologramLib/releases)


  <p>Leave a :star: if you like this library :octocat:</p>
  <h3>The Universal Hologram Plugin</h3>
  <p>Packet-based ✔ Customizable ✔ Easy to use ✔ Versions 1.19.4 - 26.3 ✔</p>
</div>

---

1. [Installation](https://github.com/maximjsx/HologramLib/wiki/1.-Installation)  
2. [Getting Started](https://github.com/maximjsx/HologramLib/wiki/2.-Getting-Started)  
   - [Creating Holograms](https://github.com/maximjsx/HologramLib/wiki/3.-Creating-Holograms)  
   - [Hologram Management](https://github.com/maximjsx/HologramLib/wiki/4.-Hologram-Management)  
   - [Leaderboards](https://github.com/maximjsx/HologramLib/wiki/5.-Leaderboards)  
   - [Animations](https://github.com/maximjsx/HologramLib/wiki/6.-Animations)  
   - [Interactions](https://github.com/maximjsx/HologramLib/wiki/7.-Interactions)  
   - [More Hologram Types](https://github.com/maximjsx/HologramLib/wiki/8.-More-Hologram-Types)  
3. [Persistent Holograms and Commands](https://github.com/maximjsx/HologramLib/wiki/9.-Persistent-Holograms-and-Commands)

<a href="https://github.com/maximjsx/HologramLib/releases/download/2.1.1/HologramLib-2.1.1.jar">
  <img width="200px" src="https://github.com/HologramLib/Addons/blob/main/download_jar.svg" alt="Download"/>
</a>


## Features
- **Types**    
Text, blocks, items, pictures and animated GIFs (as text or on maps), leaderboards (classic, paged, switchable, single display), podium, progress bars, paged holograms, hover menus, particle text and images, item labels  

<div align="center">
  <img width="800" src="assets/gifs/leaderboard.gif" alt="Two leaderboards switching between stats with different transitions, a podium with player heads between them">
  <br>
  <img width="640" src="assets/gifs/video.gif" alt="Three animals watching a film on a wall of maps">
  <br>
  <sub>A GIF on maps. Film: <a href="https://peach.blender.org/">Big Buck Bunny</a>, (c) Blender Foundation, <a href="https://creativecommons.org/licenses/by/3.0/">CC BY 3.0</a></sub>
</div>

- **Dynamic Content**  
MiniMessage formatting, per-player text with PlaceholderAPI, [MiniPlaceholders](https://modrinth.com/plugin/miniplaceholders) or neither, ItemsAdder emojis. With placeholders a packet is only sent when a viewer's text changed

- **Animations**  
Text presets: typing, blink, moving gradient, shine, scramble, rainbow, reveal, cycle  
Motion presets: spin, floating, bounce, pulse, stretch, swing, shake, jelly, pop in/out, or your own keyframes. Interpolated on the client, one packet per keyframe instead of per tick  
Path animations, transitions (flip, turn, squash, pop, slide, flap, drop, spin), shatter effect

<div align="center">
  <img width="800" src="assets/gifs/motions.gif" alt="Motion presets on items: spin, floating, bounce, pulse, stretch, swing, shake, jelly, pop in and out">
  <br>
  <img width="49%" src="assets/gifs/text.gif" alt="Text presets one after another: typing, shine, moving gradient, scramble, reveal, rainbow, blink, cycle">
  <img width="49%" src="assets/gifs/transitions.gif" alt="A sign changing its text with every transition">
  <br>
  <img width="49%" src="assets/gifs/paths.gif" alt="Items flying on a circle and a rocket following a curve">
  <img width="49%" src="assets/gifs/shatter.gif" alt="The word BOOM breaking into its letters">
</div>

- **Mechanics**  
Entity attachment, per-player visibility, view permission and view conditions, view distance control, click boxes with a cancellable `HologramInteractEvent`, `HologramShowEvent` and `HologramHideEvent` when a player starts or stops seeing a hologram

<div align="center">
  <img width="720" src="assets/gifs/menu.gif" alt="A player clicks menu buttons: the sun goes down, fireworks go off, the sun comes back up">
  <br>
  <img width="640" src="assets/gifs/nametags.gif" alt="Name tags with hearts attached to two sheep and an iron golem, losing hearts with every hit">
</div>

- **Standalone plugin**  
Persistent holograms in `holograms.yml`, saved off the main thread with a backup, `/hologramlib` command, click actions, import from DecentHolograms, FancyHolograms and HolographicDisplays    

---

## Performance

<img width="860" src="assets/bench-updates.svg" alt="300 holograms with live text: HologramLib 2.1.1 uses 7.8 times less CPU than FancyHolograms and 3 times less than DecentHolograms">
<img width="860" src="assets/bench-versions.svg" alt="HologramLib 2.1.1 is 13 times faster than 1.8.5 and 2.7 times faster than 2.1.0 with live text">
<img width="860" src="assets/bench-scale.svg" alt="10,000 holograms: HologramLib 2.1.1 uses 4 times less CPU than DecentHolograms and creates them 1.8 times faster than FancyHolograms">

<details>
<summary>Test setup and all numbers</summary>
<br>

Paper 1.21.11, Java 25, 4 GB, view distance 6, PacketEvents 2.14.0 in every run. 10 bots stand at spawn. Every plugin creates the same holograms through its own API: 3 lines of text, same spots, visible from 48 blocks.

| Test | Setup |
|---|---|
| Live text | 300 holograms around the players, each gets a new line every second |
| Static | the same 300 without changes |
| 10,000 holograms | spread over 1000 x 1000 blocks, about 70 near the players |

30 seconds per test, 3 runs per plugin on a fresh server, plugins take turns, median shown. Tick times from Paper's tick event, checked against `/spark tps`. CPU is the whole server process, threads of the plugins included. Run on a laptop (Ryzen 7 3700U), so compare the numbers with each other, not with your server.

**Live text**
| | Tick time | CPU per second | Server thread per update | Data per player |
|---|---|---|---|---|
| **HologramLib 2.1.1** | **3.1 ms** | **142 ms** | 34 µs | **58 KB/s** |
| FancyHolograms 2.12.0 | 3.3 ms | 1,104 ms | 9 µs * | 111 KB/s |
| DecentHolograms 2.10.2 | 4.8 ms | 433 ms | 140 µs | 83 KB/s |
| HologramLib 2.1.0 | 8.4 ms | 556 ms | 411 µs | 90 KB/s |
| HologramLib 2.0.3 | 8.1 ms | 533 ms | 392 µs | 90 KB/s |
| HologramLib 1.8.5 | 41.7 ms | 3,983 ms | 2,922 µs | 433 KB/s, players time out |

**10,000 holograms**
| | CPU per second | Create all 10,000 | Create 300 near the players |
|---|---|---|---|
| **HologramLib 2.1.1** | **91 ms** | **92 ms** | 220 ms |
| FancyHolograms 2.12.0 | 110 ms | 170 ms | 62 ms * |
| DecentHolograms 2.10.2 | 363 ms | 262 ms | 398 ms |

\* FancyHolograms does this work on its own thread.

Static holograms: all three stay at the 2.7 ms of an empty server.

</details>

---

## Technical specifications

**Compatibility**  
| Software | Versions       | 
|-----------------|--------------------------|
| **Paper**       | 1.19.4 → 26.3 ✔️         |
| **Purpur**      | 1.19.4 → 26.3 ✔️         | 
| **Folia**       | 1.20.1 → 26.3 ✔️         | 
| **Spigot**      | ❌ Not supported         | 
| **Bedrock**     | ❌ Not supported         | 
| **Legacy**      | ❌ (1.8 - 1.19.3)        | 

**Dependencies**  
- [PacketEvents](https://www.spigotmc.org/resources/80279/) 2.14.0 or newer (Required)

If you want to learn how to use HologramLib in your plugin, check out the detailed guide here:  
[HologramLib Wiki](https://github.com/maximjsx/HologramLib/wiki)

Using an AI assistant? Give it [`llms.txt`](llms.txt), a compact reference of the whole API.

---

## Integration

**Step 1: Add the dependency**
```kotlin
repositories {
    maven("https://jitpack.io")
}

dependencies {
    compileOnly("com.github.maximjsx:HologramLib:2.1.1")
}
```

<details>
<summary>Gradle (Groovy)</summary>

```gradle
repositories {
    maven { url 'https://jitpack.io' }
}

dependencies {
    compileOnly 'com.github.maximjsx:HologramLib:2.1.1'
}
```

</details>

<details>
<summary>Maven</summary>

```xml
<repository>
    <id>jitpack.io</id>
    <url>https://jitpack.io</url>
</repository>

<dependency>
    <groupId>com.github.maximjsx</groupId>
    <artifactId>HologramLib</artifactId>
    <version>2.1.1</version>
    <scope>provided</scope>
</dependency>
```

</details>

Shading HologramLib is not recommended. Install it on the server and add `depend: [HologramLib]` to your `plugin.yml`.

**Step 2: Spawn a hologram**
```java
HologramManager manager = HologramLib.getManager().orElseThrow();

TextHologram hologram = new TextHologram("unique_id")
    .setMiniMessageText("<aqua>Hello world!")
    .setSeeThroughBlocks(false)
    .setShadow(true)
    .setScale(1.5F, 1.5F, 1.5F)
    .setTextOpacity((byte) 200)
    .setBackgroundColor(Color.fromARGB(60, 255, 236, 222).asARGB())
    .setMaxLineWidth(200);

manager.spawn(hologram);
```

**Step 3: Make it move and react**
```java
hologram.setTextProvider(player -> "<gold>Hey " + player.getName());
manager.applyMotion(hologram, MotionAnimation.floating(0.2F, 40));
manager.applyAnimation(hologram, TextAnimation.typing("<aqua>", "Welcome to the server"));

@EventHandler
public void onClick(HologramInteractEvent event) {
    event.getHologram().ifPresent(clicked -> event.getPlayer().sendMessage("You clicked " + clicked.getId()));
}
```

Run `/hl demo` on a test server to see every hologram type and animation spawned around you.

---

## Commands (standalone plugin)

Permission `hologramlib.admin`, alias `/hl`.

| Command | Description |
|---------|-------------|
| `/hl create <id> <text\|item\|block> [content]` | Creates a saved hologram where you stand |
| `/hl create <id> image <text\|map> <file\|link> [pixels]` | Picture or animated GIF from `plugins/HologramLib/images` or a link |
| `/hl delete\|info\|tp\|movehere <id>` | Manage a hologram |
| `/hl copy <id> <new id>` | Copies a hologram |
| `/hl list [page]`, `/hl near [radius]` | Lists all holograms, 50 a page, or the ones close to you |
| `/hl stats` | Counts holograms, sleeping ones, viewers and animations |
| `/hl content\|scale\|billboard\|background\|shadow\|placeholders\|permission <id> <value>` | Edits a hologram |
| `/hl action <id> add <type:data>`, `/hl action <id> clear` | Click actions: `message`, `command`, `console`, `sound`, `teleport`, `connect`, `permission`, e.g. `command:spawn` |
| `/hl import <decentholograms\|fancyholograms\|holographicdisplays>` | Imports holograms from another plugin |
| `/hl demo [clear]` | Spawns a showcase of every feature |
| `/hl help` | Lists every command |

---

## Resources

<img width="536px" src="https://github.com/user-attachments/assets/e4d108d3-e6cb-4d33-b91b-aa989e5e4475" alt="HologramLib Banner">

| Resource | Description | 
|----------|-------------|
| [Wiki](https://github.com/maximjsx/HologramLib/wiki) | Setup guides and detailed examples |
| [Example plugin](https://github.com/HologramLib/ExamplePlugin) | A plugin using the API |

---

## Featured Implementations
- **TypingInChat** ([Modrinth](https://modrinth.com/plugin/typinginchat-plugin)) - Real-time typing visualization

*[Your Project Here 🫵]* - Submit via PR or <a href="https://discord.gg/2UTkYj26B4">Discord</a>!

---

## Roadmap
**Done in 2026**
- ✔️ Single text display leaderboards (`TextLeaderboard`)
- ✔️ Interactive holograms (click events, hover menus, click actions)
- ✔️ Improved animation system (text and motion presets, paths, transitions)
- ✔️ Persistent holograms and `/hologramlib` command
- ✔️ Particle holograms
- ✔️ Import from DecentHolograms, FancyHolograms and HolographicDisplays
- ✔️ Player heads as object components (`<head:name>`, no resource pack, 1.21.9+)
- ✔️ Flicker-free page switching in `PagedLeaderboard` and `SwitchableLeaderboard`
- ✔️ Pictures and animated GIFs (`ImageHologram`, as text or on maps)

**Next**
- More leaderboard options
- `HologramSpawnEvent` and `HologramRemoveEvent`
- Multi-line editing in `/hl` (`line add|set|remove`), `/hl reload`
- Paged holograms and menus for saved holograms
- Shader text effects through an optional resource pack (26.3+)

> [!WARNING]
> Persistent holograms are new. Keep a backup of `holograms.yml` when you update.

## Contributors
Contributions to this repo or the example plugin are welcome!

<!-- CONTRIBUTORS:START -->

| Avatar | Username |
|--------|----------|
| [![](https://avatars.githubusercontent.com/u/114857048?v=4&s=50)](https://github.com/maximjsx) | [maximjsx]( https://github.com/maximjsx ) |
| [![](https://avatars.githubusercontent.com/u/67076970?v=4&s=50)](https://github.com/feeeedox) | [feeeedox]( https://github.com/feeeedox ) |
| <img src="https://avatars.githubusercontent.com/u/153451816?v=4" width="50" /> | [misieur]( https://github.com/misieur ) |
| [![](https://avatars.githubusercontent.com/u/116300577?v=4&s=50)](https://github.com/WhyZerVellasskx) | [WhyZerVellasskx]( https://github.com/WhyZerVellasskx ) |
| [![](https://avatars.githubusercontent.com/u/46348263?v=4&s=50)](https://github.com/RootException) | [RootException]( https://github.com/RootException ) |
| [![](https://avatars.githubusercontent.com/u/50980887?v=4&s=50)](https://github.com/parallela) | [parallela]( https://github.com/parallela ) |
| [![](https://avatars.githubusercontent.com/u/13736324?v=4&s=50)](https://github.com/matt11matthew) | [matt11matthew]( https://github.com/matt11matthew ) |

<!-- CONTRIBUTORS:END -->

**Used by:**
| Server |   |
|--------|----------|
| [rangemc]( https://www.rangemc.net/ ) | <img src="https://github.com/user-attachments/assets/c65bc715-02da-4c69-94f7-7c3b96ab9d14" width="50" /> | 
| [hysteria]( https://hysteria-gaming.org/ ) | <img src="https://github.com/user-attachments/assets/de4eaf62-267b-4b11-95e2-7e3ad275c0cc" width="50" /> | 

<div align="center"><sup>Live Statistics</sup></div>

[![img](https://bstats.org/signatures/bukkit/HologramAPI.svg)](https://bstats.org/plugin/bukkit/HologramAPI/19375)

---

<div align="center">

  <a alt="o7studios" href="https://o7.studio"><img src="https://i.imgur.com/pniirmi.png"></a>
  
  <sub>Used by 100+ servers | 15,000+ downloads across platforms</sub><br>
  <a href="https://www.spigotmc.org/resources/111746/">SpigotMC</a> •
  <a href="https://hangar.papermc.io/maximjsx/HologramLib">Hangar</a> •
  <a href="https://modrinth.com/plugin/hologramlib">Modrinth</a> •
  <a href="https://maximjsx.com/projects/hologramlib">Maxim.jsx</a> •
  <a href="https://github.com/maximjsx/HologramLib/releases/latest">Latest Release</a> •
  <a href="https://discord.gg/2UTkYj26B4">Support</a><br>
  <sub>License: GPL-3.0 | © 2026 <a href="https://github.com/maximjsx/">Maxim</a></sub>
</div>

