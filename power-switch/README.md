# ATtiny13A latching power switch

Push-button on/off for the whole mod, with a low-battery cut-off at 3.2 V.
One press latches the IRL2505 on, the next press switches it off. It refuses to switch on
below the cut-off and switches off after 5 low readings in a row. Off current is a few µA.

See `../docs/schematics/power.svg` for the wiring.

## Build and flash
Arduino IDE + MicroCore (ATtiny13, 1.2 MHz), or avr-gcc:
```
avr-gcc -mmcu=attiny13a -Os -DF_CPU=1200000UL -o latch.elf tiny13a_latch.c
avr-objcopy -O ihex latch.elf latch.hex
avrdude -c usbasp -p t13 -U flash:w:latch.hex
```
Optional: keep the calibration across reflashing with the EESAVE fuse: `avrdude -c usbasp -p t13 -U lfuse:w:0x2A:m`

## Calibrate (3.2 V)
1. Disconnect the load (or put an LED + resistor in its place to see the blinks).
2. Power the circuit from exactly 3.20 V (check with a multimeter at the chip).
3. Hold the button, apply power, keep holding 2 s.
4. Three blinks = saved. Test by slowly lowering the supply: the output switches off at about 3.2 V.
