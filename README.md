<div align="center">
  <h1>BrandHUD</h1>
  <p>Ultra-lightweight stylized typography Tab List, Scoreboard, Nametag, Chat, and Nickname plugin for Paper 26.3+.</p>
  <p>
    <img src="https://img.shields.io/badge/Paper-26.3%2B-00AEEF?style=for-the-badge" alt="Paper 26.3+" />
    <img src="https://img.shields.io/badge/Language-Java-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java" />
    <img src="https://img.shields.io/badge/Visibility-Private-critical?style=for-the-badge" alt="Private" />
  </p>
</div>

---

## Overview

**BrandHUD** is a lightweight PaperMC plugin designed for stylized typography across the **Tab List**, **Scoreboard**, **Nametags**, and **Chat**, combined with a live server branding tool and a nickname system with anti-impersonation checks.

## Features

- **Unified Server Visuals:** Manages Tab List, sidebar Scoreboard, above-head Nametags, and Chat styling from one plugin.
- **Live Server Branding:** Update server name, IP, and visual style presets live in-game via `/hud`.
- **Nickname System:** Set or reset nicknames across Tab, Scoreboard, Chat, and Nametags with optional color codes, anti-impersonation checks, and `/realname` lookups.
- **Player Scoreboard Toggle:** Players can toggle the sidebar scoreboard individually (`brandhud.toggle`).
- **Soft Integrations:** Optional support for **PlaceholderAPI** and **LuckPerms**.

## Requirements & Soft Dependencies

| Component | Status | Notes |
| :--- | :--- | :--- |
| **Paper** | Required | API version `26.3+` |
| **Java** | Required | Verify target JDK version in `build.gradle` or `pom.xml` |
| **PlaceholderAPI** | Optional | Soft dependency for placeholders |
| **LuckPerms** | Optional | Soft dependency for ranks/prefixes integration |

## Commands

| Command | Aliases | Usage | Description |
| :--- | :--- | :--- | :--- |
| `/hud` | `brandhud`, `sb`, `scoreboard` | `/hud <on\|off\|toggle\|nick\|preview\|setname\|setip\|style\|reload\|info>` | Manage scoreboard, tab list, nametags, and live server branding |
| `/nick` | `nickname` | `/nick <name\|reset>` or `/nick <player> <name\|reset>` | Set or reset a player nickname across Tab, Scoreboard, Chat, and nametags |
| `/realname` | — | `/realname <nick>` | Look up the real username behind an active nickname |

### `/hud` Subcommands

| Subcommand | Purpose |
| :--- | :--- |
| `on` / `off` / `toggle` | Turn the sidebar scoreboard on, off, or toggle it |
| `nick` | Nickname management shortcut under `/hud` |
| `preview` | Preview branding/HUD styling |
| `setname` | Update the displayed server name live |
| `setip` | Update the displayed server IP live |
| `style` | Switch visual style presets |
| `reload` | Reload plugin configuration |
| `info` | Display plugin diagnostics/information |

## Permissions

| Permission | Description | Default |
| :--- | :--- | :--- |
| `brandhud.toggle` | Allows toggling the BrandHUD sidebar scoreboard | `true` |
| `brandhud.realname` | Allows checking the real account username of a nicknamed player | `true` |
| `brandhud.admin` | Allows live brand editing, preset switching, reloading, previewing, and diagnostics | `op` |
| `brandhud.nick` | Allows setting or resetting your own nickname | `op` |
| `brandhud.nick.others` | Allows setting or resetting another player's nickname | `op` |
| `brandhud.nick.color` | Allows using color and formatting codes inside nicknames | `op` |
| `brandhud.nick.bypass` | Allows bypassing nickname anti-impersonation checks | `op` |

## Privacy Note

- Keep this repository **Private** while its default configuration or assets remain tied to a specific server identity.
- Avoid committing live webhooks, private server credentials, or sensitive links.

## Building from Source

- **Gradle:** `.\gradlew.bat clean build` (output in `build/libs/`)
- **Maven:** `mvn clean package` (output in `target/`)

## Maintenance

- Archive tested `.jar` builds under **Releases** (e.g., `v1.0.0`) so you can roll back cleanly after updates.

## Author

**Abderrahmane** ([@abderahmanedev](https://github.com/abderahmanedev))  
Automation & Industrial Computing Engineering Student - University of Mohamed Khider Biskra, Algeria

- **Instagram:** [@eng_abderrahmane](https://www.instagram.com/eng_abderrahmane)
- **Email:** eng.abderahmane.dev@gmail.com
