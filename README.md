# 꼬리열화상 TailThermalImaging — for FLIR ONE

![꼬리열화상 TailThermalImaging](docs/plus/images/readme-hero.png)

> **꼬리열화상 / TailThermalImaging** is a modified version of [Kelvinscope](https://github.com/fluxfilament/kelvinscope)
> 0.3.0 (fluxfilament, GPL-3.0) by BBQ-MAN, GPL-3.0 like upstream; see NOTICE. It installs beside the original
> (`kr.bbqman.kelvinscope`) and adds a Korean interface, elliptical measurement areas with
> their own emissivity and names, re-analysis of saved snapshots, and an **optional LAN viewer**.
> What changed and why: `docs/plus/decisions.md` and `docs/plus/progress.md`.
>
> FLIR와 FLIR ONE은 Teledyne FLIR의 상표이며, 이 앱은 제조사와 무관한 개인 프로젝트입니다.
> (FLIR and FLIR ONE are trademarks of Teledyne FLIR; this app is a personal project, not affiliated with the manufacturer. "FLIR ONE" only names the camera the app works with.)
>
> **This fork does not keep upstream's "no network" rule.** The LAN viewer is off by default;
> when switched on in Settings it opens a small HTTP server on the phone's Wi-Fi address so a
> browser on the same network can watch the picture. It asks for `INTERNET`,
> `ACCESS_NETWORK_STATE` and (Android 17) `ACCESS_LOCAL_NETWORK`; it uses a fresh random token
> in the address each time, answers only the same subnet, is not encrypted, keeps running in the background under a foreground-service notification
> (copy address / share / turn off), and stops by itself after a set time without a connection. Details and the threat model: `docs/plus/decisions.md` D-13.

## 주요 화면 / Screenshots

녹화 장면 재생(LEPTON playback)으로 찍은 화면이며, 실제 카메라 화면도 구성은 같다. (Shot with the debug recorded-scene source.)

<table>
<tr><td align="center"><img src="docs/plus/shots/m1-live-ko-light.png" width="240" alt="실시간 측정 — 원형·사각 영역별 최대/평균/최소, 영역별 방사율"><br><sub>실시간 측정 — 원형·사각 영역별 최대/평균/최소, 영역별 방사율</sub></td><td align="center"><img src="docs/plus/shots/r2-live-ko-light.png" width="240" alt="사진+등온선 겹치기"><br><sub>사진+등온선 겹치기</sub></td><td align="center"><img src="docs/plus/shots/m3-review.png" width="240" alt="촬영 후 재분석"><br><sub>촬영 후 재분석</sub></td></tr>
<tr><td align="center"><img src="docs/plus/shots/r3-conditions-dialog-ko-light.png" width="240" alt="측정 조건 — 거리·습도·대기·보호창 온도"><br><sub>측정 조건 — 거리·습도·대기·보호창 온도</sub></td><td align="center"><img src="docs/plus/shots/m4-lan-page-ko.png" width="240" alt="LAN 뷰어 — 아이폰·맥 브라우저로 보기"><br><sub>LAN 뷰어 — 아이폰·맥 브라우저로 보기</sub></td><td align="center"><img src="docs/plus/shots/brand-first-screen.png" width="240" alt="첫 화면 — 꼬리열화상 · for FLIR ONE"><br><sub>첫 화면 — 꼬리열화상 · for FLIR ONE</sub></td></tr>
</table>

The text below is upstream's README; where it says "no network" or "one permission", read the
note above.


[![CI](https://github.com/fluxfilament/kelvinscope/actions/workflows/ci.yml/badge.svg)](https://github.com/fluxfilament/kelvinscope/actions/workflows/ci.yml)

Open-source Android app for the **FLIR ONE for Android** thermal camera
(gen 3, USB-C). It talks to the camera directly over USB, without FLIR's
SDK, and reads the sensor at its native resolution.

**Not affiliated with or endorsed by Teledyne FLIR.** FLIR and FLIR ONE
are trademarks of Teledyne FLIR; they are used here only to say which
camera the app works with.

## What it does

- **Live view** at the sensor's own resolution (80×60 on the gen 3),
  about 9–10 frames per second. The size is read from the camera, not
  hardcoded.
- **Temperatures in °C.** Up to nine spot meters you drag with a finger,
  each averaging 3×3 pixels. Minimum, centre and maximum are in the
  status line.
- **Emissivity** from 0.10 to 1.00.
- **Temperature range:** automatic, or a fixed window in °C, with a
  scale bar under the picture.
- **Visible-light overlay** from the camera's second lens, mixed in at any
  share from 5 % to visible only, with field-of-view and alignment
  adjustment.
- **Snapshots.** Each press saves a card to `Pictures/Kelvinscope` with the
  picture, spots, scale and settings on it. The bare sensor picture,
  nothing drawn over, goes to `Pictures/Kelvinscope/raw` under the same
  name.
- **Calibration.** Import your camera's own constants from a JPEG saved
  by the official app, then correct readings against melting ice,
  boiling water or a contact thermometer.
- Palettes: grayscale, iron, rainbow, arctic and lava. Interface in English,
  Korean (Kelvinscope+), Russian, German, Spanish, French and Portuguese (the last four
  machine-assisted and not yet reviewed by native speakers; corrections welcome).
- **Upstream: no network, and one permission: vibration**, for the alarm (granted
  at install, no prompt). *In Kelvinscope+ the LAN viewer adds network permissions, see the note at the top.* Snapshots go through the system
  media store, and a JPEG for calibration is opened through the system
  file picker, one file at a time. Settings are left out of the cloud
  backup; a direct transfer to a new phone carries them.

## What has been tested, and what has not

| | |
|---|---|
| Tested | one FLIR ONE gen 3 (USB-C) on a Samsung Galaxy S21 |
| Not tested | FLIR ONE **Pro** (Lepton 3, 160×120): the frame size comes from the camera, so it should work, but it has never been run |
| Unknown | other FLIR ONE models with the same USB ID (`09cb:1996`) |
| Not supported | iPhone and Lightning models |

## Accuracy

The app converts sensor counts to temperature with FLIR's own radiometric
model: the Planck equation with emissivity, reflected temperature, the
protective window in front of the lens and the air. Its constants differ
from one camera to the next.

- **Built-in constants belong to the unit this app was developed on.**
  On another camera, readings can be off by degrees until you load your
  own. Save any picture with the official FLIR ONE app, then open
  *Calibration → Camera constants → From snapshot* and pick that JPEG.
- On the development unit, the model matches the official app within
  0.2 °C on three reference shots: melting ice at emissivity 0.60 and
  0.95, and boiling water. `PlanckTest` keeps it there.
- Treat readings as indicative, not as a certified measurement. The
  camera's own accuracy limits still apply, and emissivity matters more
  than anything else: bare metal reads tens of degrees off at the
  default.

## Building

Requires JDK 17+ and the Android SDK (compileSdk 37). The Gradle wrapper
is bundled.

```
./gradlew assembleDebug        # build
./gradlew installDebug         # install on a connected phone
./gradlew testDebugUnitTest    # unit tests, no camera needed
```

What changed between versions is in [CHANGELOG.md](CHANGELOG.md); how a
release is built and signed is in [RELEASING.md](RELEASING.md).

`tools/fff_parse.py` prints a camera's constants from a JPEG saved by
the official app, without exiftool. It leaves out the serial number.

## Contributing

Issues and pull requests are welcome. Please enable the pre-commit hook
once per clone:

```
git config core.hooksPath .githooks
```

It refuses a commit that carries a known camera serial number, or a JPEG
saved by the official FLIR app: those embed the serial number of the
camera that took them. CI runs the same check over the whole history.

## Credits and license

GPL-3.0-or-later, see [LICENSE](LICENSE). The USB protocol work builds on
two GPL-2.0-or-later reverse-engineering projects, credited in full in
[NOTICE](NOTICE):

- [fnoop/flirone-v4l2](https://github.com/fnoop/flirone-v4l2)
- [Miso98/hw-flir-one-gen3](https://github.com/Miso98/hw-flir-one-gen3)
