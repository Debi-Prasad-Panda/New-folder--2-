# LuminaTV for LG webOS TV

A 10-foot TV web application for **LG webOS Smart TVs** supporting **Live TV**, **Movies (VOD)**, and **Web Series** via Xtream Codes, M3U/M3U8, or REST JSON + API Key.

## Features
- **Obsidian Broadcast** 1080p/4K TV UI with high-contrast D-pad / Magic Remote focus rings
- **Live TV, Movies & Web Series** tabs with search and 14 Indian language filters
- **HTML5 `<video>` + `hls.js`** playback with channel zapping, VOD seekbar, and webOS `Back` key (`461`) handling

## Package & Install on LG webOS TV
1. Install the [webOS TV CLI (`@webos-tools/cli`)](https://webostv.developer.lge.com/develop/tools/cli-introduction):
   ```bash
   npm install -g @webos-tools/cli
   ```
2. Package the `.ipk`:
   ```bash
   ares-package webos/
   ```
3. Install & launch on your LG TV (with Developer Mode enabled):
   ```bash
   ares-install --device <tv-name> com.luminatv.webos_1.0.0_all.ipk
   ares-launch --device <tv-name> com.luminatv.webos
   ```
