# Image assets

| File | Used for | Source |
|---|---|---|
| `docs/plus/images/icon-1024.png` | Launcher icon master (1024 px, full-bleed navy background). `tools/plus/make_icons.py` derives the adaptive foreground and monochrome layers, the legacy mipmaps, the notification glyph and `icon-512.png` from it. | Generated with Codex CLI on 2026-11-30; no text or logos in the picture; approved by the user. |
| `docs/plus/images/icon-512.png` | 512 px copy of the icon (no fastlane image directory exists in this repo, so nothing else uses it yet). | Downscaled from `icon-1024.png` by `make_icons.py`. |
| `docs/plus/images/readme-hero.png` | Top of `README.md` (1600×900). | Generated with Codex CLI on 2026-11-30; no text or logos in the picture; approved by the user. |

Regenerate the icons: `python3 tools/plus/make_icons.py` (needs Pillow). The adaptive background colour
`ic_launcher_background` in `values/colors.xml` is the flat navy of the master image.
