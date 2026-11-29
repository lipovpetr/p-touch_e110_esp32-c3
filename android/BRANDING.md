# Changing the look (one image each)

| What | File | Notes |
|---|---|---|
| Logo "P-touch E110 mod V5" (top left header and the pulsing splash) | `app/src/main/res/drawable-nodpi/brand.png` | One transparent PNG. Same file as `main/www/brand.png` in the firmware. |
| App icon | uses the same `brand.png`, centred | Size in `app/src/main/res/drawable/ic_launcher_foreground.xml` (width/height). |
| App icon background colour | `app/src/main/res/values/colors.xml` -> `icon_background` (black) | |

After replacing a file: Build -> Rebuild Project, then run.
