<p align="center"><img src="firmware/main/www/brand.png" height="90" alt="P-touch E110 mod"></p>

<p align="center"><b>Give a new life to your old labeling tool for 4$</b></p>

# P-touch E110 mod

Wireless label printing for a **Brother P-touch E110** handheld label maker, using an
**ESP32-C3 Super Mini** hidden inside it. Print text, images, cable flags and breaker-panel
strips from a phone - through a web page served by the label maker itself, or a native
Android app - while the label maker still works normally on its own keyboard.

> Independent hobby project. Not affiliated with or endorsed by Brother Industries.
> Brother and P-touch are trademarks of Brother Industries, Ltd.

---

> [!IMPORTANT]
> **The power supply in this build is far more complicated than it needs to be.**
> Two salvaged LiPo cells, two TP4056 chargers, an ATtiny13A latching switch, an IRL2505 MOSFET,
> a USB-C 3S boost charger and two buck converters - that is simply what I had lying around.
>
> **The easy way:** keep the label maker's normal 6 x AAA batteries (9 V) and power the ESP32-C3
> from that 9 V through **one small buck converter set to 5 V**, into the ESP32's **5V** pin
> (GND to the label maker's GND). That's it. The firmware already puts the ESP32 into deep sleep
> when the label maker is switched off and wakes it when you switch it on, so it doesn't need its
> own power switch.

---

<p align="center">
<img src="docs/photos/photo_05.jpg" width="260">
<img src="docs/photos/app2.jpg" width="160">
<img src="docs/photos/app3.jpg" width="160">
<img src="docs/photos/webui.jpg" width="160">
</p>

## Features

- **Original mode / ESP mode:** the label maker works as designed until you print from the phone;
  then the ESP32 holds the original controller in reset and drives the printhead and motor itself.
  It hands control back afterwards (or after 15 minutes idle).
- **Web page** at `http://192.168.4.1` or `http://ptouch.mod` on its own Wi-Fi (`PTouch-ESP`).
- **Android app "P-touch mod"** (`mod.ptouch.esp32`) - connects to the label maker by itself.
- **Every label is sent to the ESP32 first and printed from its memory** (no live streaming);
  unchanged labels reprint without re-uploading.
- **Text** with 8 fonts (incl. a Helsinki-style font, pixel, dot-matrix and 14-segment), emoji,
  rotation, separators, optional date/time stamp.
- **Cable wrap** labels: text, blank part = cable circumference + 4 mm, text again.
- **Panel strips** for circuit breakers (`Name*N` = N modules wide, `|` = second line).
- **Images** with 7 dithering modes, levels, gamma, sharpen, zoom/pan.
- **Length calibration**, save-tape mode, feed-to-blade (23.5 mm head-to-blade).
- **Settings per session**, "save as my defaults" stored on the label maker.
- **Firmware updates over Wi-Fi** (two 1.94 MB slots with automatic rollback).
- **About page** with live details the ESP32 reports about itself.

## Repository

| Folder | What |
|---|---|
| `firmware/` | ESP-IDF 6.x firmware (C) + the web page (`main/www/index.html`) |
| `android/` | Android Studio project for the app (Kotlin, Jetpack Compose, Material 3) |
| `power-switch/` | ATtiny13A latching power switch (only for the complicated power setup) |
| `docs/schematics/` | Power, signal and CN1 pinout schematics (SVG + PNG) |
| `docs/api.md` | HTTP API used by the web page and the app |
| `docs/parts.md` | Parts list |
| `docs/photos/` | Build photos |

## Wiring

### ESP32-C3 to the label maker
![Signals](docs/schematics/signals.png)

| ESP32-C3 | Brother E110 board | Extra |
|---|---|---|
| GPIO0 | CN1 pin 4 **LATCH** (controller side of its 330 Ω, controller pin 50) | also deep-sleep wake |
| GPIO3 | CN1 pin 8 **STROBE** | 10 kΩ to GND |
| GPIO4 | CN1 pin 2 **DATA** | |
| GPIO5 | CN1 pin 3 **CLK** | |
| GPIO6 | Original controller **RESET** pad | |
| GPIO7 | **Q2** base resistor, controller side (motor brake) | 10 kΩ to GND |
| GPIO10 | **Q4** base resistor, controller side (motor run) | 10 kΩ to GND |
| GPIO20 | **Q5** base resistor, pin-77 side (board power hold, active low) | |
| GND | Board GND | |

**Do not add pull-ups to 3.3 V on any of these lines** - they back-feed the Brother board and it
won't switch on. The 10 kΩ pull-downs sit directly on the ESP32 board.

### Printhead connector CN1
![CN1](docs/schematics/cn1_pinout.png)

### Power (as built - see the note above for the easy way)
![Power](docs/schematics/power.png)

## Inside
<p align="center">
<img src="docs/photos/photo_12.jpg" width="260">
<img src="docs/photos/photo_13.jpg" width="260">
<img src="docs/photos/photo_20.jpg" width="260">
</p>

More in [docs/photos](docs/photos/README.md).

## Printhead facts
- 64 dots at 180 dpi (0.141 mm per dot), printable rows 0-59 on 12 mm tape
- Line period about 7.1 ms (calibrated per unit), strobe about 2.76 ms with heat-history control
- Head to blade: 23.5 mm

## Building

### Firmware (ESP-IDF 6.x)
```
cd firmware
idf.py set-target esp32c3
idf.py build
idf.py -p COMx flash        # first time over USB (new partition table)
```
Later updates: upload `build/ptouch_esp.bin` from the web page or the app (Settings -> Firmware update).

### Android app
Open `android/` in Android Studio, let Gradle sync, press Run. Minimum Android 10.

### Power switch (optional)
See `power-switch/README.md`.

## Using it
1. Switch the label maker on - the ESP32 wakes up and starts the `PTouch-ESP` Wi-Fi (password `ptouch123`, change it in `firmware/main/main.c`).
2. Open the app, or browse to `http://192.168.4.1` / `http://ptouch.mod`.
3. Settings -> Length calibration: print the two test lines, measure with a caliper, apply, save as your defaults.

## Changing the look
The header logo is one image: `firmware/main/www/brand.png` (web page) and
`android/app/src/main/res/drawable-nodpi/brand.png` (app header, splash and icon).
See `BRANDING.md` in each folder.

## Credits
Made with ❤️ **@lipovpetr**. Fonts and libraries: see [THIRD_PARTY.md](THIRD_PARTY.md).

## License
MIT - see [LICENSE](LICENSE). The bundled font has its own license (see THIRD_PARTY.md).

---

## Appendix: reverse engineering with the ESP32 as a logic analyzer
Not part of the mod itself. Before the printing firmware existed, the ESP32-C3 was used as a
7-channel logic analyzer to watch the original Brother controller print - that's where the pinout,
the 64-dot shift register, the active-low latch, the 2760 µs strobe, the ~7 ms line period and the
heat-history reload came from.

- Capture firmware: [`tools/logic-analyzer`](tools/logic-analyzer)
- Screenshots, board photos and what the data showed: [`docs/reverse-engineering`](docs/reverse-engineering/README.md)

<p>
<img src="docs/reverse-engineering/capture2_fast.png" width="360">
<img src="docs/reverse-engineering/capture2_slow.png" width="360">
</p>
