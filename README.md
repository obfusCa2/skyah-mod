# SkyAH Mod

Fabric mod for Hypixel SkyBlock (Minecraft 26.3 and 26.2). Brings the auction flips [SkyAH](https://skyah.net) finds into your game chat, along with in-game AH & Bazaar price charts, local item values and relist tools.

Works without a key on the free feed (5s delay), or live with a free key from [skyah.net/mod](https://skyah.net/mod).

![In-game AH price chart and hover lore](media/02_ah_comps_chart_lore.webp)

## Download

- Minecraft 26.3: [skyah-mod-0.4.0-mc26.3.jar](https://github.com/obfusCa2/skyah-mod/releases/download/v0.4.0/skyah-mod-0.4.0-mc26.3.jar)
- Minecraft 26.2: [skyah-mod-0.4.0-mc26.2.jar](https://github.com/obfusCa2/skyah-mod/releases/download/v0.4.0/skyah-mod-0.4.0-mc26.2.jar)

Same files as on [skyah.net/mod](https://skyah.net/mod). SHA-256 checksums are on the [release page](https://github.com/obfusCa2/skyah-mod/releases/tag/v0.4.0).

## What it does

- Live flips in chat and optional screen alerts with profit after tax, buy price, sell target, floor, sales per day and sell time. Click the chat line or press your hotkey to open the auction.
- Press `G` while hovering any Auction House or Bazaar item to open its price history chart with matched comps, base history and up to 20 live BINs. Hover any dot or listing for scrollable item lore (`Shift+Scroll` or arrow keys).
- A deal panel next to BIN Auction View with a 7d sparkline and 1-click Chart and Report buttons. Move, resize or hide any panel with `/skyah panels`.
- Local SkyAH item value tooltips for thousands of SkyBlock items and pets, computed on your PC. Hold `Shift` for the full upgrade breakdown, plus AH LBIN and Bazaar prices.
- AH relist panel in Create BIN Auction (matched by item UUID) showing buy price, sell target, AH fee and net profit, plus `/skyah buys` for recent tracked purchases.
- Optional tools under `K` -> Tools: click-anywhere BIN overlay (Off, Bed only with a live 0.1s countdown, or All BINs), undercut badges in Manage Auctions and Bazaar Orders, and a movable Session HUD.

![Deal alert and chat line](media/01_deal_alert_and_chat.webp)

![Deal panel next to BIN Auction View](media/03_deal_panel_bin_view.webp)

![AH relist panel in Create BIN Auction](media/05_ah_relist_panel.webp)

<details>
<summary>More screenshots (Live BINs, Recent buys, Menu)</summary>

![Live BINs tab in the in-game chart](media/04_live_bins_tab.webp)

![Recent buys panel](media/06_recent_buys_panel.webp)

![SkyAH main menu](media/07_main_menu_v040.webp)

</details>

## Install

1. Put the jar for your Minecraft version in your `mods` folder. Updating? Delete the old SkyAH jar first.
   You also need Fabric Loader 0.19.5+, Fabric API and Java 25.
2. Start the game. Without a key, deals arrive 5 seconds late on the free feed and `G` chart checks use the free rate limit (5 checks, refills every 15s).
3. For instant deals, bed flips and higher chart limits (15 checks, refills every 5s), get a free key on [skyah.net/mod](https://skyah.net/mod) (needs a linked Minecraft account), copy it, press `K`, open Settings and click Paste key.

Use at your own risk.

## Commands

| Command | What it does |
| --- | --- |
| `/skyah` | Open the menu (or press `K`) |
| `/skyah tools` | Buy overlay, relist, undercut check, Session HUD, chart key |
| `/skyah buys` | Recent tracked AH buys and copy sell prices |
| `/skyah panels` | Move, resize or hide panels on screen |
| `/skyah value` | Local item value tooltips and table status |
| `/skyah flip` | Turn deals in chat on or off |
| `/skyah minprofit 2m` | Set minimum profit |
| `/skyah profile <name>` | Switch profile (Starter, Balanced, Big flips or your own) |
| `/skyah bl / wl add <item>` | Never / only show an item (`remove`, `list`) |
| `/skyah test` | Show two example deals in chat |
| `/skyah status` | Connection and key status (`/skyah reconnect`, `/skyah logs copy`) |

Run `/skyah help` in game for the full list.

## Privacy & safety

- Never touches your Minecraft login or session token.
- Never buys or sells on its own. Every action requires your own click.
- Connects only to `skyah.net` (including `api.skyah.net`) and only reads or writes its own files in Minecraft's `config` folder.
- Details on what data the mod sends to `skyah.net` are in the [Privacy Policy](https://skyah.net/privacy).

## Build it yourself

Needs JDK 25.

```bash
./gradlew build
./gradlew build -Pminecraft_version=26.2 -Pfabric_api_version=0.161.0+26.2
```

The first line builds for Minecraft 26.3, the second for 26.2. The jar ends up in `build/libs/`.

Builds are reproducible. With Temurin 25.0.3 you get the same jar byte for byte, so its SHA-256 matches the checksum listed on [skyah.net/mod](https://skyah.net/mod) and on the GitHub release.

## Links & license

- Website & key: [skyah.net/mod](https://skyah.net/mod)
- Discord: [discord.gg/P7VjPKH4CH](https://discord.gg/P7VjPKH4CH)
- License: MIT, see [LICENSE](LICENSE)
