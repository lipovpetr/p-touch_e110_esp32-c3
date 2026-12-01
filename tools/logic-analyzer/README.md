# Logic analyzer (reverse-engineering tool)

Separate from the main firmware. Turns the ESP32-C3 Super Mini into a 7-channel logic analyzer
that only listens to the label maker while the original controller prints.
Results and screenshots: [docs/reverse-engineering](../../docs/reverse-engineering/README.md).

```
cd tools/logic-analyzer
idf.py set-target esp32c3
idf.py build
idf.py -p COMx flash
```
Join Wi-Fi `PTouch-Sniff` (password `ptouch123`), open `http://192.168.4.1`, press
FAST or SLOW CAPTURE, then print a label on the label maker's own keyboard.

The web page shows, like the screenshots: samples and rate, per channel idle level, edge count,
HIGH/LOW pulse lengths (count: min / median / max), a clock guess with bursts, the other channels
sampled on each clock rising edge, and a zoomable waveform.

Flash the main firmware again afterwards - this tool replaces it.

This is a cleaned-up rewrite of the capture code that was part of the main firmware up to
version 4.x; it was removed from the mainline in 5.0.
