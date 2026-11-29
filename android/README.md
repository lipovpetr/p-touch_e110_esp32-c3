# P-touch mod (Android)

Native Android app for the ESP32-C3 modified Brother P-touch E110.
Package `mod.ptouch.esp32`, Kotlin + Jetpack Compose (Material 3), minimum Android 10.

## Build
1. Android Studio -> Open -> this folder. Let it sync (it downloads Gradle and the libraries).
   If Android Studio offers to upgrade the Android Gradle Plugin, accept it.
2. Run on a phone (USB debugging) or Build -> Build APK(s).

## How it connects
- On start it looks for a network that already reaches 192.168.4.1 (if you joined
  PTouch-ESP by hand). Otherwise it asks Android for the `PTouch-ESP` network
  (password `ptouch123`); Android shows a "connect to device" dialog once - tap Connect.
- The app binds itself to that network, so it works even though the access point has no
  internet, and mobile data stays available to other apps.
- Status is checked every 1.5 s; after 3 misses it reconnects automatically.

## How it prints
Every label is rendered on the phone, packed into the firmware's column format,
then `POST /api/print?hash=H`. If the label maker does not hold that bitmap yet (409),
it is uploaded with `POST /api/upload?hash=H` and printed from the ESP32's memory.
Nothing is printed live while it streams.

## Settings
Same session model as the web page: changes apply to this session; Settings ->
"Save as my defaults" stores them on the label maker (shared with the web page).
App-only settings (screen on, auto reconnect, theme) are stored on the phone.

## Fonts
"Helsinki-style" is GNU FreeSans Bold (GPL v3 with font exception), `app/src/main/res/font/helsinki.ttf`.
