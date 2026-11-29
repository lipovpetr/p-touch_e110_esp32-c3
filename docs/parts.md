# Parts

## Core (needed for any build)
| Part | Notes |
|---|---|
| Brother P-touch E110 | The label maker being modified |
| ESP32-C3 Super Mini | ESP32-C3 (QFN32), 4 MB embedded flash |
| 3 x 10 kΩ resistors | Pull-downs on GPIO3 (STROBE), GPIO7 (brake), GPIO10 (motor run), soldered on the ESP32 board |
| Thin wire | 8 signal wires + GND |

## Power, as built in this unit (more complicated than it needs to be, see README)
| Part | Notes |
|---|---|
| 2 x 1000 mAh LiPo cells (1S, in parallel) | Salvaged from a Tattu R-Line 4S 1050 mAh pack |
| 2 x TP4056 USB-C charger modules with protection | Inputs, battery and outputs all in parallel; one USB-C port used |
| ATtiny13A | Latching power switch with 3.2 V cut-off (`power-switch/`) |
| IRL2505 N-MOSFET | Low-side switch driven by the ATtiny |
| Push button | Separate on/off button for the latch |
| Resistors 100 Ω, 100 kΩ, 1 MΩ, 220 kΩ | Gate resistor, gate pull-down, battery divider |
| USB-C 3S boost charger module | Fixed 12.6 V output, used here as 1S -> 12.6 V |
| 2 x Mini-360 buck converters | 12.6 V -> 9 V (label maker) and 12.6 V -> 5 V (ESP32 5V pin) |

## Simple power alternative (recommended)
| Part | Notes |
|---|---|
| 1 x small buck converter (e.g. Mini-360) | Label maker 9 V -> 5 V into the ESP32's 5V pin. Keep the 6 x AAA batteries. |
