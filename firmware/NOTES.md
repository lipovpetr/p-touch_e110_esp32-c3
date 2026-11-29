# Project notes

## Measured on this E110
- Printhead to cutter blade: **23.5 mm** (~167 columns at 180 dpi, ~1170 ms of motor
  at ~20 mm/s).
- Line period (length calibration): 7113 us.
- Bottom head rows: images last row 59.

## Done
- **"Feed to blade" button** (v5.2.0, POST /api/feed): run the tape motor just long enough to move the last
  printed column from the head to the blade (23.5 mm), so a label printed with
  lead = 0 and tail = 0 can be cut without cutting into it. Compute the time from
  the calibrated speed: ms = 23.5 / (0.1411 mm x 1e6 / period_us) x 1000
  (about 1185 ms at 7113 us).

## 5.4.0
- Save tape mode toggle (Print tab): lead/tail -> 0, off restores the previous values (150/1000 if none).
- Text: cable wrap = [text] [blank = cable circumference] [text]. Cable sizes are typical outer diameters; use Custom with a measured value.
- Settings store on the device raised to 3900 bytes; saves are flushed when the page is closed; header shows "saved".

## 5.5.0
- Front menu: Text / Image / Cable wrap / Panel strip / Settings (browser back button works).
- Settings are per browser session (RAM + sessionStorage). New session = saved user defaults.
  Settings > SAVE AS MY DEFAULTS stores them in flash; FACTORY DEFAULTS erases them.
- Emoji in text, cable and strip labels (rendered as black/white line art).
- Cable wrap: blank part = circumference + 4 mm.
- Web UI at http://ptouch.mod (own DNS server on the AP) or http://192.168.4.1.

## 5.5.1
- Builds with ESP-IDF 6.x (deep-sleep GPIO wake + wake cause APIs changed) and still with 5.5.
- After switching IDF versions: delete sdkconfig and the build folder (idf.py fullclean).

## 5.5.2
- Own partition table (partitions.csv): two 0x1F0000 (~1.94 MB) OTA slots, no factory slot.
  nvs/otadata/phy_init unchanged -> settings and calibration survive. Needs ONE USB flash.
- No debugging: -Os, assertions off, no logs (app + bootloader), silent reboot on crash, no error-name table.
  USB flashing still works (the USB download mode is in the chip ROM).
- Delete sdkconfig before building, otherwise the old config is kept.

## 5.6.0
- GET /api/info: the ESP32 reports chip, revision, cores, MHz, flash, radio, MACs, IDF version,
  build time, running slot, heap, uptime and reset reason. About page reads it.
- Helsinki-style font (FreeSans Bold subset, see THIRD_PARTY.md).
- Header "P-touch E110 mod v<major>", About page (under Settings).
- Text/Cable wrap: "add date" / "add time" ticks; formats + position in Settings
  (default DD/MM/YYYY HH:MM:SS, 24 h). Uses the phone/PC clock at print time.

## 5.7.0
- Header logo "P-touch E110 mod V5" is one image: main/www/brand.png, served at /brand.png (see BRANDING.md).
- "Made with ❤️" / "@lipovpetr" on two lines.
