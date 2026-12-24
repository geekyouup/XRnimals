# AuraWild XR — Interactive 3D Animal Menagerie for XREAL AURA

**AuraWild XR** (`com.aurawild.xr`) is an immersive **Android XR** spatial application built for **XREAL AURA** optical see-through XR glasses (and compatible Android XR headsets / emulators). Browse a catalog of 3D PBR animals, anchor them onto real-world tables, floors, and walls detected in your room, and interact with them through taps, direct hand-tracking petting, two-hand pinch sculpting, animations, coat finishes, and 3D positional audio.

## Key Capabilities
- **6 Bundled 3D glTF 2.0 Animals + Luminous 3D Surface Reticle**:
  - **Red Fox** (`models/fox.glb` — rigged & animated `Survey`, `Walk`, `Run`)
  - **Sunny Duck** (`models/duck.glb` — textured PBR mallard duck)
  - **Savanna Elephant** (`models/elephant.glb` — articulated trunk, flapping ears, animated `Idle`, `Interact`, `Roam`)
  - **Scarlet Macaw** (`models/parrot.glb` — articulated wings & tail feathers, animated `Idle`, `Interact`, `Roam`)
  - **Emerald Sea Turtle** (`models/turtle.glb` — swimming flippers & domed scute shell, animated `Idle`, `Interact`, `Roam`)
  - **Meadow Lop Bunny** (`models/bunny.glb` — articulated lop ears & hop cycle, animated `Idle`, `Interact`, `Roam`)
- **Real Room Surface Detection & Anchoring (`androidx.xr.arcore`)**:
  - Subscribes to `Plane.subscribe(session)` with `PlaneTrackingMode.HORIZONTAL_AND_VERTICAL` (`Table`, `Floor`, `Wall`).
  - Live gaze raycasting via `Interaction.hitTest(session, ray)` positions `models/reticle.glb` flush on physical surfaces.
  - Anchors placed animals with `plane.createAnchor(...)` + `AnchorSpace.create(session, anchor)` and enables drag-and-snap relocation via `MovableComponent.createAnchorable(...)`.
- **Hand Tracking & Spatial Interactions (`Hand` + `InteractableComponent`)**:
  - **Aim & Place**: Lock reticle on a real table/floor/wall and tap **Place** or air-pinch to spawn.
  - **Interact & Pet**: Tap any animal in 3D or reach an open hand within petting distance to trigger happy animations, tricks, bond increase, and **3D positional audio** (`SpatialSoundPool` + `PointSourceParams`).
  - **Hand Sculpt**: One-hand pinch grabs and moves; two-hand pinch scales and rotates upright on the horizontal plane with hysteresis (`0.025m` / `0.045m`) and re-baselining.
  - **PBR Coat Customization**: Switch at runtime between **Natural**, **Arctic Snow**, **Solar Gold**, and **Aura Glow** (`KhronosPbrMaterial` with emissive highlight for optical see-through clarity).
- **XREAL AURA Optical See-Through (OST) Spatial UI**:
  - High-contrast obsidian-glass `SpatialPanel` + top/bottom `Orbiter`s with a **Compact HUD** mode that leaves 85%+ of your physical room unobstructed.
  - Full 2D / Home Space interactive sandbox fallback when outside Full Space.

## Building & Deploying to XREAL AURA

### 1. Build & Run Tests
```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
```
The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

### 2. Deploy to XREAL AURA Hardware
1. On your XREAL AURA Compute Puck, open **Settings > About device** and tap **Build number** 7 times, then enable **USB debugging** in **Developer options**.
2. Keep the XREAL AURA glasses plugged into the **Glasses Port** (right side of the Compute Puck) and connect your computer to the **Charging Port** (left side of the Compute Puck) via a data-capable USB-C cable.
3. Install and launch:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   adb shell am start -n com.aurawild.xr/.MainActivity
   ```
4. Accept **Scene Understanding**, **Hand Tracking**, and **Head Tracking** permissions when prompted, then look around the room so XREAL AURA maps nearby tables, floors, and walls.
