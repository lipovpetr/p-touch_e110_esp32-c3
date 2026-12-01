# Reverse engineering: the ESP32-C3 as a logic analyzer

Before writing the printing firmware, the ESP32-C3 was turned into a simple logic analyzer
to watch how Brother's own controller (Renesas R5F100MHA) drives the printhead and the motor
while the label maker prints normally. This is how the pinout and the timing in the main
firmware were found. None of this is needed to build the mod.

The capture firmware is in [`tools/logic-analyzer`](../../tools/logic-analyzer). Every pin is a
plain input with no pull-ups or pull-downs, so the ESP32 only listens.

## Setup

| Channel | ESP32-C3 | Brother board |
|---|---|---|
| STB | GPIO3 | CN1 pin 8 (STROBE) |
| DATA | GPIO4 | CN1 pin 2 |
| CLK | GPIO5 | CN1 pin 3 |
| RESET | GPIO6 | controller RESET |
| brake | GPIO7 | Q2 base (motor brake) |
| run | GPIO10 | Q4 base (motor run) |
| LATCH | GPIO0 | CN1 pin 4 |

Two capture modes, 49 152 samples each, started by the first STROBE or LATCH edge:
- **Fast:** about 3.6 MS/s for 13.5 ms - individual clock pulses, data bits and latch pulses.
- **Slow:** 100 kS/s for 490 ms - line timing, strobe lengths and the motor.

<p>
<img src="board_printhead_cn1.jpg" width="200">
<img src="board_back.jpg" width="260">
<img src="board_sniff_wiring_1.jpg" width="260">
<img src="board_sniff_wiring_2.jpg" width="260">
</p>

## Captures

### First session (16-17 Nov 2026), early channel names
<img src="capture1_fast.png" width="380"> <img src="capture1_slow.png" width="380">

### Second session (21 Nov 2026), final channel names
<img src="capture2_fast.png" width="380"> <img src="capture2_slow.png" width="380">

## What the data showed

**Fast capture (3.633 MS/s, 13.53 ms):**
- **CLK (pin 3)** idles low and comes in **bursts of exactly 64 pulses** (0.28 µs high, period about
  0.55 µs, roughly 1.8 MHz). 64 clocks = 64 dots: the head is a 64-dot shift register.
- **LATCH (pin 4)** idles high and gives one **0.28 µs low pulse** after each 64-clock burst, so it is
  an active-low latch that copies the shifted bits into the head.
- **STROBE (pin 8)** idles low and is **high for about 2760 µs** - that is the heating (burn) time;
  it is active high.
- There are **two 64-bit loads per printed line.** The second one comes about 2320 µs after the first,
  while the strobe is still on (2760 − 440 µs): the controller re-sends the line with only the dots that
  were white on the previous line, so already-hot dots get less energy (heat-history control).
- **RESET** stays high (controller running), **brake** and **run** don't change within 13 ms.

**Slow capture (100 kS/s, 491 ms):**
- About **70 strobes in 491 ms**: one line every **~7020 µs** (2760 µs on, ~4260 µs off).
  The main firmware's calibrated line period, 7113 µs, matches this closely.
- Strobe length stays **2740-2810 µs** for the whole label.
- **DATA (pin 2)** only toggles while dots are black; with blank tape it stays low, so
  **1 = black dot**.
- The bits sampled on the clock rising edges confirm that data is **read on the rising edge**.

These numbers became the firmware's defaults: burn 2760 µs, line period 7113 µs (after length
calibration), heat-history reload 440 µs before the end of the strobe, active-low latch,
active-high strobe, data on the rising clock edge.
