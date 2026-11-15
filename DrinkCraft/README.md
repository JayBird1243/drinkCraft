# DrinkCraft

A Paper plugin for **Minecraft Java 26.3 (Wilderness Bound)**. When a task is spun, the first player to finish it wins and everyone else drinks.

Your friends join with normal vanilla Minecraft 26.3. Only the server needs the plugin.

## 1. Install Java 25
Minecraft 26.x needs Java 25. Install the **Temurin JDK 25** from <https://adoptium.net>, and tick "Set JAVA_HOME" in the installer.

To check it worked, open PowerShell and run `java -version`. It should print `25`.

## 2. Build the plugin
Open PowerShell in this folder and run:

```powershell
.\gradlew.bat build
```

The first build takes a few minutes because it downloads Gradle and the Paper API. When it's done, the plugin is at:

```
build\libs\DrinkCraft-1.0.0.jar
```

## 3. Set up a server
1. Make a folder, e.g. `C:\mc-server`.
2. Download the latest **26.3** Paper jar from <https://papermc.io/downloads/paper> and put it in that folder, renamed to `paper.jar`.
3. In that folder, create `start.bat` containing:
   ```bat
   java -Xms2G -Xmx4G -jar paper.jar --nogui
   pause
   ```
4. Run `start.bat` once. It stops and asks you to accept the EULA. Open `eula.txt`, change it to `eula=true`, and run `start.bat` again.
5. Stop the server (type `stop`), copy `DrinkCraft-1.0.0.jar` into the `plugins` folder, and start the server again.

To let friends join:
- **Same Wi-Fi:** they connect to your PC's local IP (`ipconfig` → IPv4 address).
- **Different networks:** forward port **25565** on your router, or use a free tunnel like playit.gg.

## 4. Play
| Command | What it does |
|---|---|
| `/drink spin` | Rolls a rarity, then a task, and starts a round |
| `/drink spin legendary` | Forces a tier (good for testing each animation) |
| `/drink odds` | Shows each tier's chance and its punishment |
| `/drink skip` | Cancels this task (no drinks) and spins a new one |
| `/drink stop` | Cancels the round (no drinks) |
| `/drink auto 10` | Auto-spins a new task every 10 minutes (`/drink auto off` turns it off) |
| `/drink scores` | Shows wins and drinks per player |
| `/drink reset` | Resets scores and the drink cap |
| `/drink tasks` | Lists every task, grouped by tier |
| `/drink reload` | Reloads `config.yml` after you edit it |

`/dc` is a shortcut for `/drink`.

### Rarity tiers
Each spin rolls a rarity first, then picks a task from that tier.

| Tier | Chance | Losers | Spin animation |
|---|---|---|---|
| Common | 45% | Take a sip | Quick grey reveal |
| Uncommon | 28% | Take 3 sips | Green, chimes, sparkles |
| Rare | 15% | Drink half your drink | ✦ Blue, rising amethyst chimes, light particles |
| Epic | 8% | Finish your drink | ✦✦ Purple flicker, beacon sound, magic particles, chat announcement |
| Legendary | 4% | Take a shot | Screen goes dark, a heartbeat speeds up, then lightning, a dragon roar, gold flashing ★ LEGENDARY ★ and totem particles |

The odds, time limit and punishment for each tier are all set in `config.yml`. Losing an Epic or Legendary round also plays a thunder crack. The sidebar counts **sips**, where 12 sips is about one drink.

How a round works:
- A boss bar shows the task and the time left.
- Progress on counted tasks (e.g. "kill 3 zombies") shows above your hotbar.
- The winner gets a **YOU WIN!** screen and everyone else gets **DRINK!**
- The sidebar keeps a running drink count for each player.
- If nobody finishes before the timer runs out, everyone takes a sip. You can change this in the config.
- Each player has a cap of 60 sips, which you can change. A punishment that would push someone over it becomes a "water break" instead.
- Spectators are left out, so `/gamemode spectator` lets someone sit out.

## 5. Customize tasks
Edit `plugins/DrinkCraft/config.yml`, then run `/drink reload`. Each task looks like this:

```yaml
tasks:
  rare:
    - { type: KILL, target: zombie, amount: 5, name: "Kill 5 zombies" }
```

Put each task under `common`, `uncommon`, `rare`, `epic` or `legendary`.

The available types are listed at the top of the config.

If a target is misspelled, that task is skipped and a warning appears in the server console.

Fairness rules:
- For "get X" tasks, only items you pick up **after** the spin count.
- For Nether, End and Y-level tasks, a player who is already there when the task is spun has to leave and come back.

## Troubleshooting
- **"Unsupported API version" on startup:** your server isn't on 26.3. Update the Paper jar, or change `api-version` in `src/main/resources/plugin.yml` to match your server and rebuild.
- **Build error about the Java version:** run `java -version` and make sure it shows 25.
