# GuardAC
Staff tools and lightweight cheat alerts for Paper 1.21.11.

## Features
- `/punish <player>`: menu with mutes, bans, major bans, warnings, history and offence ladders
- Animated "ban hammer" mace when an online player is banned
- `/banhammer`: owner-only mace that permanently bans whoever you hit, after a confirmation (set `owners` in config.yml)
- `/angelsword`: owner-only sword that defeats anything in one hit
- `/vanish` or `/v`: hidden from non-staff, with flight
- `/sus`: flagged players, click to spectate (`/sus back` to return)
- `/anticheat alerts`, `/gms`, `/gmsp`, `/gmc`, `/unban`, `/unmute`
- Basic checks: fly, speed, reach, kill aura, crystal speed, auto totem, nuker, ore ratio, oversized stacks, join floods, chat spam

## Limits
GuardAC is not a replacement for a dedicated anti-cheat. Checks only alert staff (reach hits are cancelled and fly is set back), and false positives are possible. It cannot detect freecam. Anti-ESP is experimental and off by default. For X-ray, enable Paper's built-in anti-xray.

## Permissions
- `guardac.staff` (default: op): staff commands and alerts
- `guardac.admin` (default: op): major bans, unban, unmute

## Settings
Edit `plugins/GuardAC/config.yml` and restart.
