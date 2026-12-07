# BodycamFX

Vanilla-client tactical chest body-camera engine for **Paper / Purpur** (`api-version: 1.21`) and **Folia** (`folia-supported: true`), powered by **PacketEvents** with zero client mods.

## Features
- **Optics Overlay** (`optics.enabled`): Head-mounted pumpkin/custom lens overlay with helmet preservation (`inject-into-worn-helmets`).
- **Chest-Lag Rotation & Movement Kinematics** (`kinematics`): Smooth chest inertia lag, stride/breath sway, landing dip, and damage flinch.
- **Tactical Raytraced Flashlight** (`flashlight`): Mid-beam & impact light nodes (`light` blocks), toggleable (`bodycamfx.use`), with configurable battery drain/recharge.
- **HUD Modes** (`/bodycam`): Axon-style BossBar HUD, lens control, battery readout, and world exclusions (`ignored-worlds`).

## Commands
- `/bodycam <toggle|mode|light|hud|lens|battery|status|reload>` (aliases: `/bc`, `/bcam`, `/axon`)

## Build
```bash
mvn clean package
```
Generate resource pack assets:
```bash
python3 resourcepack/build_bodycam_rp.py
```
