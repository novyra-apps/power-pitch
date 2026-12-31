# هاتريك / Hat Trick

لعبة كرة قدم أندرويد بدون إنترنت: مباريات سريعة ضد الكمبيوتر، تسديدات قوية، تصديات للحارس، كأس، دوري، وتحديات، بواجهة عربية.
Offline Android football game: quick matches against the AI, power shots, keeper dives, a cup, a league and challenges, Arabic UI.

**الإصدار الحالي / Current release:** v0.58 (versionCode 58) - 1 Jan 2027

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
- لا يحتاج Gradle لبناء الـ APK؛ الـ Gradle موجود فقط لتشغيل اختبارات Robolectric، والـwrapper (`./gradlew`) بينزّل Gradle 8.10.2 أول مرة

### خطوات البناء
```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./build.sh          # ينتج HatTrick-v<version>.apk في مجلد المشروع
```
ما في ولا مسار مكتوب لجهاز معيّن. `build.sh` بياخد الـSDK من `ANDROID_HOME` (أو `ANDROID_SDK_ROOT`، أو `~/Android/Sdk`)، وبيختار أحدث `platforms/*/android.jar` وأحدث `build-tools/*/` لحاله. للتحكم اليدوي: `ANDROID_JAR` و`ANDROID_BUILD_TOOLS`.
رقم الإصدار بينقرأ من `AndroidManifest.xml`. التوقيع بمفتاح `PP_KEYSTORE` (الافتراضي `~/work/novyra-games.keystore`) وكلمة السر من متغيّر `PP_KEYSTORE_PASS` (إلزامي عند التوقيع، بلا قيمة افتراضية)؛ إذا المفتاح مش موجود بيبني APK غير موقّع وبيحذّرك. المفتاح والحزم الجاهزة مش موجودين بالمستودع.

### الاختبارات
```bash
# اختبارات المنطق على JVM عادي (بدون أندرويد)
javac -encoding UTF-8 -d /tmp/tc src/ppitch/Sim.java src/ppitch/Meta.java test/Tests.java test/LeagueTest.java
java -cp /tmp/tc ppitch.Tests        # 95 فحصاً
java -cp /tmp/tc ppitch.LeagueTest   # 32 فحصاً

# اختبار الشاشات (Robolectric) - يرسم كل الشاشات إلى /tmp/shots
export ANDROID_HOME=/path/to/android-sdk
./gradlew test --tests 'ppitch.SmokeTest.screenshots'
```
اختبار الشاشات بيحتاج `monitor-classes.jar` من `tools/lib` جوّا الـSDK، أو تحدّده بـ`MONITOR_JAR`.

### بنية المشروع
```
src/ppitch/Sim.java        منطق المباراة بدون واجهة (يُختبر على JVM)
src/ppitch/Meta.java       التخزين المحلي، الفرق، الأسماء، النصوص العربية
src/ppitch/GameView.java   كل الشاشات والرسم بالـ Canvas
src/ppitch/Render3D.java   محرّك ثلاثي الأبعاد برمجي فوق Canvas
src/ppitch/MainActivity.java  نقطة الدخول
src/ppitch/Sfx.java        الأصوات
test/                      اختبارات المنطق واختبار الشاشات
res/                       أيقونة التطبيق (adaptive: خلفية + مقدمة، وكل الكثافات)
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
- Gradle is only needed for the Robolectric screen tests, not for the APK; the wrapper (`./gradlew`) fetches Gradle 8.10.2 on first run

### Build steps
```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./build.sh          # writes HatTrick-v<version>.apk next to the sources
```
Nothing in the build is machine-specific. `build.sh` reads the SDK from `ANDROID_HOME` (or `ANDROID_SDK_ROOT`, or `~/Android/Sdk`) and picks the newest `platforms/*/android.jar` and `build-tools/*/` itself. Override with `ANDROID_JAR` and `ANDROID_BUILD_TOOLS` if you keep them elsewhere.
The version comes from `AndroidManifest.xml`. Signing uses `PP_KEYSTORE` (default `~/work/novyra-games.keystore`) and `PP_KEYSTORE_PASS` (required to sign; no default); without a keystore it still builds, unsigned, and says so. The signing key and built APKs are deliberately not in this repository.

### Tests
```bash
# Logic tests on a plain JVM (no Android)
javac -encoding UTF-8 -d /tmp/tc src/ppitch/Sim.java src/ppitch/Meta.java test/Tests.java test/LeagueTest.java
java -cp /tmp/tc ppitch.Tests        # 95 checks
java -cp /tmp/tc ppitch.LeagueTest   # 32 checks

# Screen test (Robolectric) - renders every screen into /tmp/shots
export ANDROID_HOME=/path/to/android-sdk
./gradlew test --tests 'ppitch.SmokeTest.screenshots'
```
The screen test needs `monitor-classes.jar` from `tools/lib` inside the SDK, or point `MONITOR_JAR` at it.

### Layout
```
src/ppitch/Sim.java        UI-free match logic, covered by the JVM tests
src/ppitch/Meta.java       Local storage, teams, names, Arabic copy
src/ppitch/GameView.java   Every screen, drawn with Canvas
src/ppitch/Render3D.java   Software 3D renderer on top of Canvas
src/ppitch/MainActivity.java  Entry point
src/ppitch/Sfx.java        Sound effects
test/                      Logic tests and the screen test
res/                       App icon (adaptive: background + foreground, every density)
```

### Version
| | |
|---|---|
| versionName | 0.58 |
| versionCode | 58 |
| package | com.novyra.powerpitch |
| minSdk / targetSdk | 24 / 34 |

---

## Online play (أونلاين) — v0.44

Two phones, anywhere in the world, through a small relay you can host for free.

**How it works.** The relay (`server/`) pairs two sockets in a room and forwards bytes; it holds
no game logic and no data. The **host** phone owns the match: it runs the simulation and sends a
snapshot 20 times a second. The **guest** phone sends only its stick (30 times a second) and its
buttons, and draws the snapshots it receives, blended between the last two so motion stays smooth.
That keeps the two phones in agreement without ever simulating twice.

**الطريقة.** الخادم (`server/`) بيوصّل هاتفين بغرفة ويمرّر الرسائل بس، بلا منطق لعبة وبلا تخزين. هاتف
**المستضيف** هو اللي بيحسب المباراة وبيبعت الحالة ٢٠ مرة بالثانية، و**الضيف** بيبعت عصايته وأزراره بس
ويرسم اللي بيوصله. هيك الطرفان بيضلّوا متطابقين بلا محاكاة مزدوجة.

- Room code: six characters from the relay (never derived from an IP address), no `0/O/1/I`.
- Reconnect: a dropped seat can be taken back with its token for 90 seconds.
- Guards: 16 KB per message, ~150 messages/second per socket, text frames only, unknown message
  types refused, a payload that does not parse is dropped instead of crashing the game.
- A friendly online match never touches the ladder, coins or trophies.

**Deploying the relay** (free, ~5 minutes): see `server/README.md`. Then put its address in
`src/ppitch/NetConfig.java`. With no relay deployed, the online screen says it cannot connect and
the rest of the game is untouched.

**Tests.**

```bash
# Never point an automated test at the deployed relay: it writes real rows into the
# leaderboard and the weekly league. Start a relay on localhost and pass it with -Drelay.

# the relay on its own
cd server && npm install && npm test        # 15 checks

# two phones, one match, over a relay on localhost
PORT=8787 node server/server.js &
javac -encoding UTF-8 -d out/test src/ppitch/Sim.java src/ppitch/Meta.java \
      src/ppitch/NetCodec.java src/ppitch/NetLink.java src/ppitch/RelayLink.java \
      src/ppitch/OnlineSession.java test/OnlineTest.java
java -cp out/test -Drelay=ws://127.0.0.1:8787/ws ppitch.OnlineTest   # 38 checks
```
