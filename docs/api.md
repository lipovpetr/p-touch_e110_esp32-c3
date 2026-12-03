# P-touch E110 ESP32 - HTTP API (firmware v5)

Base URL: `http://192.168.4.1` (Wi-Fi `PTouch-ESP`). All `/api/*` responses send
`Access-Control-Allow-Origin: *` and `Cache-Control: no-store`.
Errors return a plain-text body with an HTTP error status.

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/` | - | web UI |
| GET | `/api/status` | - | status JSON (below) |
| GET | `/api/settings` | - | settings JSON (below) |
| POST | `/api/settings?burn=..&period=..` | optional UI JSON object (max 2 KB) | settings JSON |
| POST | `/api/settings?reset=1` | - | settings JSON (defaults) |
| POST | `/api/upload?hash=H` | bitmap bytes | `{"stored":N,"hash":H}` |
| POST | `/api/print?hash=H` | - | `{"printing":N}`; 409 `not stored` / `busy printing` |
| POST | `/api/motor?ms=N` | - | `{"ok":true}` (N = 10..15000) |
| POST | `/api/feed` or `/api/feed?mm=X` | - | `{"ok":true,"mm":23.5,"ms":1185}` - feed tape (default 23.5 mm, head to blade) |
| POST | `/api/stop` | - | `{"ok":true}` |
| POST | `/api/mode?m=orig` or `m=esp` | - | `{"ok":true}` |
| POST | `/api/ota` | firmware `.bin` | `{"ok":true,...}` then reboot |

## Status
```json
{"ver":"5.8.0","mode":"original","printing":false,"running":false,
 "progress":0,"total":0,"stored":0,"clients":1,"idle_s":12,"sleep_in_s":888,"msg":"","temp":62.8}
```
`mode`: `original` (Brother firmware in control) or `esp`.
`temp`: ESP32-C3 chip temperature in °C from its internal sensor (5.8.0+), `null` if not available.
It measures the chip, not the air in the case; around 60-65 °C with Wi-Fi on is normal.
Polling status does NOT count as activity; every other call resets the 15-min sleep timer.

## Settings
```json
{"burn":2760,"period":7113,"lead":150,"tail":1000,"hist":440,"pre":0,"preus":600,
 "brake":100,"flip":0,"inv":0,"ui":{...}}
```
| key | unit | range | meaning |
|---|---|---|---|
| burn | us | 0-4400 | strobe time per line |
| period | us | 3000-20000 | line period (length calibration) |
| hist | us | 0-2000 | extra heat for dots that were white on the previous line |
| lead / tail | ms | 0-2000 / 0-5000 | motor run before / after printing |
| pre / preus | ms / us | 0-3000 / 0-1000 | preheat duration / pulse |
| brake | ms | 0-1000 | brake pulse after stopping |
| flip / inv | 0/1 | | reverse dot order / invert data |
| ui | object | | free-form, stored verbatim for the client (web UI uses it) |

## Bitmap format
- N columns x 8 bytes, N <= 6000 (one column = one 0.141 mm step of the tape).
- In column c, byte `c*8+k`, bit `b` (LSB first) = row `8k+b`; row 0 = top; 1 = black.
- `H` = FNV-1a 32-bit hash of the bytes (offset 0x811C9DC5, prime 16777619), decimal.
- Flow: `POST /api/print?hash=H` -> if 409 `not stored`: `POST /api/upload?hash=H` with the
  bytes, then `POST /api/print?hash=H` again. Identical labels are reprinted without upload.
- Rendering (fonts, margins, mirror, print area) is done by the client.

## Behaviour
- Power-up / wake: original mode, Wi-Fi AP at 2 dBm.
- Any print or motor call: switches to ESP mode and stays there.
- `POST /api/mode?m=orig` hands the label maker back.
- 15 min without activity: original mode, then deep sleep once the label maker is off;
  wakes when the label maker is switched on (LATCH line, GPIO0).

## Settings (5.5.0)
- `GET /api/settings` returns the **saved user defaults** `{"burn",...,"ui":{...}}`.
- `POST /api/settings?k=v&...` sets the **active** values for this session only (RAM), returns the active values.
- `POST /api/settings?save=1&k=v&...` with body = UI JSON (max 3900 B) also stores them as the user defaults.
- `POST /api/settings?reset=1` factory defaults.
- Apps should push their session values before each print (the web UI does).

## Name
The AP's DHCP gives the ESP32 as DNS server; `ptouch.mod`, `ptouch` and `ptouch.local` resolve to 192.168.4.1.

## Device info (5.6.0)
`GET /api/info` returns what the ESP32 reports about itself:
`{"chip","rev","cores","mhz","flash_mb","emb_flash","radio","mac","ap_mac","idf","built","slot","slot_kb","heap","heap_min","heap_total","uptime_s","reset"}`
