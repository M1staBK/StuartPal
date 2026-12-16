# Stuart Pal

Open this folder in Android Studio (Hedgehog or newer), plug in your phone, press Run.
Then: Settings > Accessibility > Stuart Pal > On.

Sprite pieces live in app/src/main/assets (generated from your picture).

## What's new in this version
- New sprites (assets are now 2x and shrunk to the right size at load, so they stay sharp): clean turn-around with a real
  3D goggle tube in side view, rounded bottom, thick arms joined at the shoulder, round-toed shoes, denim cuffs.
- Drop him on an icon or widget and he hops up and stands on it (he used to fall through it).
- Widgets and dock icons are detected better (big wrapper boxes no longer swallow the icons inside them).
- Camera (landscape): drop him near the hole and he sits on it and stays - no wandering, no tap-fling, no jumping off,
  even when you leave and come back to the home screen. Pick him up to move him.

Rebuilding the art: `tools/sprite_builder` (python3 + numpy/opencv/scipy): `python3 sprites.py ../../app/src/main/assets`,
then paste the printed numbers into Spec.kt (spec.json is written next to the sprites).
