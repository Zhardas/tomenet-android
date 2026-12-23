TomeNET
=======

TomeNET is an online multiplayer roguelike role-playing game, derived from MAngband (Multiplayer-Angband).

More information
----------------

1. Check out the [TomeNET website](https://www.tomenet.eu/).

2. Read the [TomeNET Guide](https://tomenet.eu/guide.php). The guide is also available as a text file [here](TomeNET-Guide.txt).

Compose Client — Android & Windows Desktop (Unofficial Fork)
------------------------------------------------------------

This repository is an **unofficial, non-commercial Android & Windows Desktop Compose client port/fork** of [TomeNET](https://github.com/TomenetGame/tomenet). It is not affiliated with or endorsed by the official TomeNET developers.

- All wrapper code lives under `compose/` and compiles the upstream TomeNET client source without modifying `src/` or `lib/`.
- Distributed strictly for non-commercial use under the upstream license terms in [COPYING](COPYING).

### Differences from the Classic TomeNET Client

**What works & improvements**
- **Single-window multi-pane workspace**: All 10 TomeNET terminal windows (`Term-0`–`Term-9`) are movable, resizable, toggleable panes rendered via GPU-accelerated Skia/Canvas on a separate UI thread from the native TomeNET engine, with leading-edge event-driven frame wakeup.
- **Per-window resize modes**: Sub-windows (`Term-1`–`Term-9`) support both **Reflow** (fixed font size, dynamically resizes TomeNET's `cols × rows`) and **Scale** (fixed grid, scales font to fit).
- **Dual keyboard support**: Full hardware/system IME keyboard support plus a customizable in-app virtual keyboard with visual layout/button editor, multi-layer layouts, macros, sticky modifiers, and an 8-way D-pad.
- **Native integrations**: Clipboard copy/paste (`xclip`) is bridged to the native Windows/Android clipboard, and server-pushed Lua/game file updates persist across restarts.
- **Resource footprint**: Because the UI runs on Compose + Skia (JVM on Desktop / ART on Android), RAM usage and cold startup time are higher than the classic C/Win32 client.

**Optional features currently unavailable**
Because the wrapper builds upstream in `-DUSE_X11` mode without spawning Linux desktop CLI tools via `system()` (which are blocked to prevent hangs or console popups), a few optional utility features are disabled:
- **Server browser ping column**: Metaserver latency probes (`ping`) are blocked, so pings show as `n/a`.
- **In-game Guide auto-updater (`=U`)**: `wget`/`sha256sum` updates are blocked; local browsing and searching of the bundled `TomeNET-Guide.txt` (`?` / `/?`) work normally.
- **Audio playback & audio pack installer**: Audio hooks (`USE_SOUND_2010`) use the dummy backend and `7z`/`ls` pack installation is blocked (planned for a future phase).
- **External app launchers**: Opening URLs, folders, or `.tomenetrc` externally (`xdg-open`) is blocked.
- **PNG screenshots**: X11 `import` screenshots are blocked; ASCII and HTML screenshots work normally.
- **In-game self-restart**: `execv()` restart is a no-op; restart by relaunching the Compose app.

