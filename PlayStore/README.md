# Google Play assets

- `listing-title.txt` (≤30), `listing-short.txt` (≤80), `listing-full.txt` (≤4000), `release-notes.txt`: the store
  listing text (en-GB), adapted from the iOS App Store listing.
- `screenshot-1…5.jpg` (1080×2160, Play's 2:1 limit): main, EQ picker, Graphic EQ, AutoEq, distortion guard, the
  same set as on iOS. Taken on the emulator (AVD `amx`) with a tone playing so the status reads Processing, then
  cropped by 120 px top and bottom (status and gesture bars): `sips -c 2160 1080 in.png --out out.png`.
- `icon-512.png`: the launcher icon's layers (`res/drawable/ic_launcher_*.xml`) as SVG in `icon.html`, cropped to
  the part a launcher shows; 32-bit RGBA (Chrome writes RGB; redraw it through CoreGraphics to add alpha).
- `feature-1024x500.jpg`: from `feature.html`, in the style of the iOS header.
- `CHECKLIST.md`: every Play Console step and answer.

Render (Chrome):
```sh
C="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
"$C" --headless=new --hide-scrollbars --force-device-scale-factor=1 --default-background-color=00000000 \
  --window-size=512,512 --screenshot=$PWD/icon-512.png "file://$PWD/icon.html"
"$C" --headless=new --hide-scrollbars --force-device-scale-factor=1 \
  --window-size=1024,500 --screenshot=$PWD/feature.png "file://$PWD/feature.html"
```

The App Bundle comes from `../play.sh` (signed with the upload key; see that script).
