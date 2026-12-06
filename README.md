# ملعب القوى / Power Pitch

Goal Battle style offline soccer game for Android: quick 1v1 matches vs AI, power shots, keeper dives, cups, arena themes, Arabic UI.

- Pure Java, no game engine: custom 3D software renderer on Canvas (`src/ppitch/Render3D.java`)
- Simulation core (`Sim.java`) is UI-free and covered by JVM tests (`test/Tests.java`, 97 passing)
- Robolectric smoke test (`test/SmokeTest.java`) renders real frames to /tmp/shots
- Build: `./build.sh` (needs JDK 17 + Android SDK; produces PowerPitch-vX.XX.apk)

Current release: v0.16 (Dec 6, 2026)
