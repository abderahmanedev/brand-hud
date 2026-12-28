# BrandHUD

Ultra-lightweight **zero-resource-pack** stylized typography **Tab List**, **Sidebar Scoreboard**, **Above-Head Nametags**, **Async Chat**, and **Nickname** plugin for **Paper 26.3+** (Java 25).

## Features
- **Full Nickname System (`/nick` & External Support):** Set built-in nicknames saved asynchronously to `nicknames.yml` OR automatically adopt external nicknames via `Player#displayName()` / PlaceholderAPI. Supports `{nick}`, `{real_name}`, and nickname-aware `{player}` everywhere.
- **Above-Head Rank + Nickname Nametags (`DISPLAY` & `TEAM` Modes):**
  - `DISPLAY` mode uses non-persistent self-hidden Paper `TextDisplay` passengers (`brandhud_nametag`) paired with weight-sorted `bh_*` teams (`NAME_TAG_VISIBILITY: NEVER`) to render custom ranks + nicknames above heads with sneak dimming, multi-line layout support (`\n`), and automatic orphan cleanup.
  - `TEAM` mode uses classic weight-sorted `bh_<weight>_<uuid8>` Adventure `Team`s synced across every per-player `Scoreboard` and the main scoreboard.
- **Modern Async Chat:** Paper `AsyncChatEvent` formatting with `{rank_tag}`, `{nick}`, hover identity cards (`{real_name}`), and click-to-message `/msg <real_name> ` safety.
- **8 Built-In Color Themes:** `SAFEZONE`, `EMERALD`, `AQUA`, `GOLD`, `CRIMSON`, `SUNSET`, `ROYAL`, plus `CUSTOM` hex color lists.
- **Live Color-Coded Tab & Sidebar Ping:** Displays live `{ping_colored}` next to every player in the Tab list (and footer/sidebar) with configurable thresholds (`70ms` / `150ms`), trimming empty prefix whitespace cleanly when LuckPerms is absent.
- **Live In-Game Branding Commands:** Change the server name (`/hud setname <name...>`), server IP (`/hud setip <ip>`), or color theme (`/hud style <preset>`) instantaneously with async `config.yml` saving.
- **Smart Multi-Rate Delta Engine:**
  - Runs a single repeating task on the Main Thread: advances gradient shimmer on `brand.animation.interval-ticks` (default `6` ticks) for animated elements while refreshing heavier placeholder/scoreboard lines on `update-interval-ticks` (default `20` ticks).
  - Uses Paper's modern `Score#customName(Component)` and `NumberFormat.blank()` (no legacy 16-character `Team` hacks, unlimited line length, full RGB/MiniMessage).
  - Skips unchanged Adventure parsing and packet writes via per-player `UUID` delta caching.
- **Unified Text Formatting:** Simultaneous legacy `&` / `&#RRGGBB` / `&x` codes and full `MiniMessage` tags, with full Arabic and Unicode support.
- **Zero Hard Dependencies:** Built-in placeholders (`{brand}`, `{brand_static}`, `{brand_sub}`, `{divider}`, `{ip}`, `{player}`, `{nick}`, `{real_name}`, `{online}`, `{max_online}`, `{ping}`, `{ping_colored}`, `{tps}`, `{tps_colored}`, `{world}`, `{x}`, `{y}`, `{z}`, `{ram_used}`, `{ram_max}`, `{date}`, `{time}`) plus optional **PlaceholderAPI** and **LuckPerms** soft-depends.

## Commands & Permissions

| Command | Description | Permission | Default |
| --- | --- | --- | --- |
| `/nick <name\|reset>` | Set or reset your nickname (`brandhud.nick.color` for colors) | `brandhud.nick` | `op` |
| `/nick <player> <name\|reset>` | Set or reset another player's nickname | `brandhud.nick.others` | `op` |
| `/realname <nick>` | Look up the real username behind a nickname | `brandhud.realname` | `true` |
| `/hud on [all\|tab\|scoreboard\|nametag]` | Enable BrandHUD globally or a module immediately | `brandhud.admin` | `op` |
| `/hud off [all\|tab\|scoreboard\|nametag]` | Disable BrandHUD globally or a module (0% CPU when off) | `brandhud.admin` | `op` |
| `/hud toggle [player]` | Toggle own sidebar (`brandhud.toggle`) or target (`brandhud.admin`) | `brandhud.toggle` / `brandhud.admin` | `true` / `op` |
| `/hud nick ...` | Subcommand alias for `/nick` | `brandhud.nick` / `.others` | `op` |
| `/hud preview` | Preview `{brand}`, `{brand_static}`, and `{brand_sub}` in chat | `brandhud.admin` | `op` |
| `/hud setname <name...>` | Live-update the brand name and save asynchronously | `brandhud.admin` | `op` |
| `/hud setip <ip>` | Live-update the server IP and save asynchronously | `brandhud.admin` | `op` |
| `/hud style <preset>` | Live-switch the brand preset and save asynchronously | `brandhud.admin` | `op` |
| `/hud reload` | Reload `config.yml` & `nicknames.yml` and refresh all players | `brandhud.admin` | `op` |
| `/hud info` | View active brand, preset, nametag mode, nick count, and hooks | `brandhud.admin` | `op` |

Aliases: `/hud` -> `/brandhud`, `/sb`, `/scoreboard` | `/nick` -> `/nickname`

## Quick Start
1. Drop `BrandHUD-1.0.0.jar` into your Paper `26.3+` server's `plugins/` folder (requires **Java 25**).
2. Start the server once to generate `plugins/BrandHUD/config.yml`.
3. Customize live in-game with `/hud setname MY REALM` and `/hud style emerald`, or edit `config.yml` and run `/hud reload`.

## Building from Source
```bash
./gradlew build
```
The compiled plugin JAR is produced at `build/libs/BrandHUD-1.0.0.jar`.
