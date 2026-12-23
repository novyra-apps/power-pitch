# ملعب القوى / Power Pitch

لعبة كرة قدم أندرويد بدون إنترنت: مباريات سريعة ضد الكمبيوتر، تسديدات قوية، تصديات للحارس، كأس، دوري، وتحديات، بواجهة عربية.
Offline Android football game: quick matches against the AI, power shots, keeper dives, a cup, a league and challenges, Arabic UI.

**الإصدار الحالي / Current release:** v0.29 (versionCode 29) - 23 Dec 2026

---

## العربية

### عن اللعبة
- كرة قدم أندرويد أفقية، تعمل بدون إنترنت بالكامل، واللعب باللمس.
- أوضاع اللعب: المسيرة (سلّم الخصوم)، التحديات، كأس القوى (خروج المغلوب من 8 فرق)، دوري النجوم (8 فرق، 7 جولات، جدول ترتيب حي).
- أول تشغيل: تختار اسم الفريق ولون الطقم وشكل الشعار، وتغيّرها لاحقاً من شاشة الفريق.
- تقدم اللاعب محفوظ محلياً: عملات، كؤوس، صناديق شخصيات، ترقية القدرات، ألقاب الدوري.

### متطلبات البناء
- JDK 17
- Android SDK: منصة android-35 و build-tools 35 (يُستخدم `aapt2`, `d8`, `zipalign`, `apksigner`)
- لا يحتاج Gradle لبناء الـ APK؛ الـ Gradle موجود فقط لتشغيل اختبارات Robolectric

### خطوات البناء
```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./build.sh          # ينتج PowerPitch-v<version>.apk في مجلد المشروع
```
`build.sh` يقرأ رقم الإصدار من `AndroidManifest.xml`، ويوقّع الحزمة بمفتاح الإصدار المحدد في متغيّر `PP_KEYSTORE` (أو `~/work/novyra-games.keystore`). المفتاح والحزم الجاهزة غير موجودة في المستودع.

### الاختبارات
```bash
# اختبارات المنطق على JVM عادي (بدون أندرويد)
javac -encoding UTF-8 -d /tmp/tc src/ppitch/Sim.java src/ppitch/Meta.java test/Tests.java test/LeagueTest.java
java -cp /tmp/tc ppitch.Tests        # 95 فحصاً
java -cp /tmp/tc ppitch.LeagueTest   # 32 فحصاً

# اختبار الشاشات (Robolectric) - يرسم كل الشاشات إلى /tmp/shots
./gradlew test --tests 'ppitch.SmokeTest.screenshots'
```

### بنية المشروع
```
src/ppitch/Sim.java        منطق المباراة بدون واجهة (يُختبر على JVM)
src/ppitch/Meta.java       التخزين المحلي، الفرق، الأسماء، النصوص العربية
src/ppitch/GameView.java   كل الشاشات والرسم بالـ Canvas
src/ppitch/Render3D.java   محرّك ثلاثي الأبعاد برمجي فوق Canvas
src/ppitch/MainActivity.java  نقطة الدخول
src/ppitch/Sfx.java        الأصوات
test/                      اختبارات المنطق واختبار الشاشات
res/                       أيقونة التطبيق
```

---

## English

### About
- Landscape Android football game, fully offline, touch controls.
- Modes: Ladder, Challenges, Power Cup (8-team knockout), Star League (8 teams, 7 rounds, live table).
- First run asks for team name, kit colour and crest; all editable later from the team screen.
- Progress is stored on the device: coins, trophies, player chests, ability upgrades, league titles.

### Build requirements
- JDK 17
- Android SDK: android-35 platform and build-tools 35 (`aapt2`, `d8`, `zipalign`, `apksigner`)
- Gradle is only needed for the Robolectric screen tests, not for the APK

### Build steps
```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./build.sh          # writes PowerPitch-v<version>.apk next to the sources
```
`build.sh` takes the version from `AndroidManifest.xml` and signs with the keystore in `PP_KEYSTORE` (default `~/work/novyra-games.keystore`). The signing key and built APKs are deliberately not in this repository.

### Tests
```bash
# Logic tests on a plain JVM (no Android)
javac -encoding UTF-8 -d /tmp/tc src/ppitch/Sim.java src/ppitch/Meta.java test/Tests.java test/LeagueTest.java
java -cp /tmp/tc ppitch.Tests        # 95 checks
java -cp /tmp/tc ppitch.LeagueTest   # 32 checks

# Screen test (Robolectric) - renders every screen into /tmp/shots
./gradlew test --tests 'ppitch.SmokeTest.screenshots'
```

### Layout
```
src/ppitch/Sim.java        UI-free match logic, covered by the JVM tests
src/ppitch/Meta.java       Local storage, teams, names, Arabic copy
src/ppitch/GameView.java   Every screen, drawn with Canvas
src/ppitch/Render3D.java   Software 3D renderer on top of Canvas
src/ppitch/MainActivity.java  Entry point
src/ppitch/Sfx.java        Sound effects
test/                      Logic tests and the screen test
res/                       App icon
```

### Version
| | |
|---|---|
| versionName | 0.29 |
| versionCode | 29 |
| package | com.novyra.powerpitch |
| minSdk / targetSdk | 24 / 34 |
