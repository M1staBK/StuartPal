# Stuart Pal

Open this folder in Android Studio (Hedgehog or newer), plug in your phone, press Run.
Then: Settings > Accessibility > Stuart Pal > On.

Sprite pieces live in app/src/main/assets (generated from your picture).

## What's new in this version (4.0)
- **Goggle shadow fixed**: the dark shadow that was baked under the goggle (from the photo) is gone; the face is clean skin
  that the renderer lights itself, like your edited picture. (`tools/sprite_builder/common.py`, then `sprites.py`.)
- **Arms and denim fixed like your edited picture**: the bib, pocket, buttons and shoulder straps now come from your painted front view (turned into flat colour, so the lighting still matches at every turn angle). Smooth hip flare instead of the pocket flaps, no stray strap slivers, thicker shoulders and arms that hug the body. The dark smudge beside the right hip in your edit is left out.
- **Bigger mouth + tongue-out taunt**: the mouth is ~50% bigger and opens wider. New *taunt*: hands by the ears, eyes rolling,
  tongue out and wiggling ("nyah nyah"). He does it on his own sometimes, when he lands on an icon, and after you bonk him a lot.
- **Dances to music**: when anything plays music he starts dancing (pump, disco point, twist, jump - a new move every 8 beats)
  with floating music notes, and stops a few seconds after the music stops.
  - With *Dance to the beat* on and the microphone permission allowed, he follows the actual bass beat and tempo
    (only the bass strength is measured, nothing is recorded). Without it he dances at his own steady tempo.
- **Icons stay solid**: scanning is more tolerant (second, lenient pass for launchers that hide their icons from accessibility),
  a scan that comes back empty no longer drops him through the floor, and he stays glued to an icon when the launcher nudges it.
  The settings screen shows how many icons/widgets he can currently see, so you can tell if your launcher is being read.
- Settings has *Test* buttons for the dance and the tongue-out.

Rebuilding the art: `tools/sprite_builder` (python3 + numpy/opencv/scipy): `python3 sprites.py ../../app/src/main/assets`,
then paste the printed numbers into Spec.kt (spec.json is written next to the sprites).
