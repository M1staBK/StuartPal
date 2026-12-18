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

## What changed in this version

- **No more see-through goggles / belly**: every turn-around sprite now has an opaque "underlay" (`under_N.png`) that fills
  all enclosed holes, so nothing behind him can show through, whatever angle he is at.
- **No more glitching frames**: 19 turn-around sprites (every 5 degrees) picked by nearest, instead of crossfading two
  sprites (which drew double goggle rings). The overlay window keeps one size while he moves, is placed with sub-pixel
  accuracy, and a frame drawn during a window resize is skipped. Sprites load on a background thread.
- **Arms have elbows** (`Limb.b`, `drawArm`). New moves: nyah-nyah taunt with hands by the ears, wave with a bending
  forearm, six dance styles (pump, disco point, twist, sway, jump, cha-cha) chosen by tempo, scaled by how lively the music is.
- **Climbing**: he turns side-on to the icon, reaches hand over hand, steps with his feet, leans in, and pushes himself over the top.
- **Dance AI** (`DanceBrain`, `MusicSense.features/playbackKind`): combines what Android says is playing (music / speech /
  video / game / system), the app in front, and (with the microphone permission) the sound itself - beat regularity, bass,
  treble, pauses, loudness jumps. Ignores podcasts, calls and talking videos. Live score is on the settings screen.
  The weights were tuned on synthetic audio; adjust `DanceBrain.audioLogit` if it is too eager or too shy on your music.
- **Icon / widget boxes** match the visible icon / widget (`CompanionService.platformFor`). Turn on the red-box debug view to check.
- `tools/sprite_builder/pose_preview.py` + `poses.py` render poses on a desktop to check them without building the app.

### Update 2
- **No more mirroring.** The sprites are rendered for real from -50 to +90 degrees (29 frames) with the light fixed on his upper
  left, so turning through the front view (dancing, taunting, walking the other way) is a smooth rotation: no flip, shadows and
  highlights never change sides. Arms are never flipped either.
- **Climb loop fixed.** Icons too close to the top of the screen to stand on (his head would hit the screen edge) are no longer
  climb / jump targets, there is a little head-room allowance, and a watchdog aborts any climb that takes more than 6 s and
  leaves that icon alone for 15 s.

### Update 3: rubbery arms
- **One continuous bendable arm** (`CompanionView.drawArm`, a `drawBitmapMesh` along a curve) instead of two hinged halves + an elbow ball.
- **Soft spring physics** (`Limb.drive`, `Limb.stepLag`): arms overshoot and settle, the forearm is looser than the upper arm,
  the hand trails behind the arm and wobbles into place, his own acceleration shoves the hands (start walking: they swing back),
  and landing flings them out. Tune the feel with the `ARM_*`, `FORE_*`, `LAG_*` constants in `Limb`, the `3f` push gain in `animate()`, and `380f` fling in `land()`.
- **Arm sprite**: slimmer, tapered, matte (same upper-left light as the body), no pipe seam at the wrist, softer glove.

### Update 4: jump height
- Every jump is now sized from his own height (`jumpV(h)`): a hop is exactly his height at any size (it was a fixed 174 dp before:
  2.7x his height at 64 dp). Chasing your finger is capped at his height, the bonk pop-up is smaller, and platform jumps only go
  to ledges up to 0.65 of his height (`jumpMax`); anything higher he walks round to the side of and climbs.
- The sprite set now also includes back-view frames (`Spec.YAWS`, 38 frames) for the coming couch / popcorn mode.

### Update 5: personality, tantrums, antics, couch
- **New moods** (`Mood.SAD/CRYING/FURIOUS/LAUGHING/MUNCHING`): crying (tears streaming, sobbing, rubbing his eye, wailing), tantrums
  (red face, stomping, pounding fists, steam, screen-shake), laughing, chewing. Face previews: `tools/sprite_builder/face_preview.py`.
- **Personality** (`moody` setting): he cries if nobody touches him for ~5 minutes, throws a tantrum if bonked too often, may cry after
  a big fall, and messes around now and then: banana (nibbles it, throws the peel), peekaboo, turns his back and wiggles his bottom,
  knocks on the glass from the inside, sneezes, gets hiccups. Tapping him while he cries comforts him (hearts).
- **Minion gibberish speech bubbles** (`speech` setting): Bello! Banana! Poopaye! Tulaliloo! Papoy! Kampai! ...
- **12 dance moves** (was 6): + Y.M.C.A., chicken dance, robot, booty shake (back to you), rock out, noodle flail. The AI picks them by tempo.
- **Watch mode**: he drops a couch in, sits back to you with a bucket of popcorn and watches the screen (eats popcorn, laughs, gasps,
  cheers, throws popcorn, dozes, turns round to look at you). Start it from the settings screen, or switch on "Watch videos with me
  automatically" (a video app in front with sound playing). Tap him to make him look round; drag him off to end it.
  Back-view sprites (`Spec.YAWS`: 38 frames incl. 100..180 degrees) and props (`tools/sprite_builder/props.py`) were added for it.
- Jump height fix (Update 4) is included.
- Preview tools: `pose_preview.py` + `poses.py` (poses), `face_preview.py` (faces), `watch_preview.py` (couch scene).
