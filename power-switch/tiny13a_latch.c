// ATtiny13A soft-latch power switch for an IRL2505 (low side), 1S Li-ion / LiPo
// Low-battery cut-off: 3.20 V, self-calibrating (value stored in EEPROM)
//
// Pinout:
//   Pin 2 (PB3) - push button to GND (internal pull-up)
//   Pin 3 (PB4) - IRL2505 gate via 100R, 100k gate-to-GND pull-down
//   Pin 7 (PB2) - battery divider: Bat+ -1M- PB2 -220k- GND (no capacitor needed at 1.2 MHz)
//   Pin 8 VCC (battery +), Pin 4 GND (battery -), 100nF across them
//
// Calibration: set the supply to exactly 3.20 V, hold the button while powering up,
// keep holding 2 s -> output blinks 3x -> threshold saved to EEPROM.
// Reflashing erases the EEPROM unless the EESAVE fuse is set (lfuse 0x2A).

#ifndef F_CPU
#define F_CPU 1200000UL   // factory default: 9.6 MHz / 8
#endif

#include <avr/io.h>
#include <avr/sleep.h>
#include <avr/interrupt.h>
#include <avr/eeprom.h>
#include <util/delay.h>

#define BTN_PIN PB3
#define FET_PIN PB4

// ADC = Vbat * (220/1220) / 1.1 * 1024  ->  3.20 V ~ 537 (used until calibrated)
#define DEFAULT_LOW_BAT 537

uint16_t EEMEM eeLowBat;
uint16_t lowBat = DEFAULT_LOW_BAT;

EMPTY_INTERRUPT(PCINT0_vect);

uint16_t readBatAdc(void) {
  ADMUX  = (1 << REFS0) | (1 << MUX0);                 // 1.1 V internal ref, ADC1 (PB2)
  ADCSRA = (1 << ADEN) | (1 << ADPS2) | (1 << ADPS1);  // /64 prescaler
  _delay_ms(2);                                        // let reference settle

  ADCSRA |= (1 << ADSC);                               // dummy conversion
  while (ADCSRA & (1 << ADSC));
  ADCSRA |= (1 << ADSC);                               // real conversion
  while (ADCSRA & (1 << ADSC));

  uint16_t result = ADC;
  ADCSRA &= ~(1 << ADEN);                              // ADC off for low sleep current
  return result;
}

void waitForCleanRelease(void) {
  uint8_t highCount = 0;
  while (highCount < 50) {                             // released for 500 ms
    if (PINB & (1 << BTN_PIN)) highCount++;
    else highCount = 0;
    _delay_ms(10);
  }
}

void goToSleep(void) {
  PORTB &= ~(1 << FET_PIN);                            // load OFF
  ADCSRA &= ~(1 << ADEN);
  waitForCleanRelease();

  cli();
  GIFR  |= (1 << PCIF);
  PCMSK |= (1 << BTN_PIN);
  GIMSK |= (1 << PCIE);
  set_sleep_mode(SLEEP_MODE_PWR_DOWN);
  sleep_enable();
  sei();
  sleep_cpu();                                         // wakes on button press
  sleep_disable();
  GIMSK &= ~(1 << PCIE);
}

int main(void) {
  DDRB  |= (1 << FET_PIN);
  PORTB &= ~(1 << FET_PIN);
  DDRB  &= ~(1 << BTN_PIN);
  PORTB |= (1 << BTN_PIN);                             // pull-up on button
  DIDR0 |= (1 << ADC1D);                               // no digital input on PB2

  uint16_t stored = eeprom_read_word(&eeLowBat);
  if (stored > 300 && stored < 1000) lowBat = stored;  // use calibration if valid

  // Calibration mode: button held at power-up
  if (!(PINB & (1 << BTN_PIN))) {
    _delay_ms(2000);
    if (!(PINB & (1 << BTN_PIN))) {
      uint16_t sum = 0;
      for (uint8_t i = 0; i < 8; i++) sum += readBatAdc();
      lowBat = sum >> 3;
      eeprom_update_word(&eeLowBat, lowBat);

      for (uint8_t i = 0; i < 3; i++) {                // 3 blinks = saved
        PORTB |= (1 << FET_PIN);  _delay_ms(200);
        PORTB &= ~(1 << FET_PIN); _delay_ms(200);
      }
    }
  }

  goToSleep();

  while (1) {
    _delay_ms(50);                                     // debounce press
    if (!(PINB & (1 << BTN_PIN))) {
      if (readBatAdc() < lowBat) {                     // too low: don't turn on
        goToSleep();
        continue;
      }

      PORTB |= (1 << FET_PIN);                         // load ON
      waitForCleanRelease();

      uint8_t lowBatCount = 0;
      while (1) {
        if (!(PINB & (1 << BTN_PIN))) {                // second press: OFF
          _delay_ms(50);
          if (!(PINB & (1 << BTN_PIN))) {
            goToSleep();
            break;
          }
        }

        if (readBatAdc() < lowBat) {                   // 5 low readings in a row: OFF
          if (++lowBatCount >= 5) {
            goToSleep();
            break;
          }
        } else {
          lowBatCount = 0;
        }
        _delay_ms(100);
      }
    } else {
      goToSleep();
    }
  }
}
