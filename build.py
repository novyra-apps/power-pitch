import os
import shutil
import subprocess
import glob
import zipfile

SDK = r"C:\Users\alkae\AppData\Local\Android\Sdk"
BT = os.path.join(SDK, "build-tools", "35.0.0")
AJ = os.path.join(SDK, "platforms", "android-35", "android.jar")

AAPT2 = os.path.join(BT, "aapt2.exe")
D8_JAR = os.path.join(BT, "lib", "d8.jar")
ZIPALIGN = os.path.join(BT, "zipalign.exe")
APKSIGNER = os.path.join(BT, "apksigner.bat") if os.path.exists(os.path.join(BT, "apksigner.bat")) else os.path.join(BT, "apksigner")
ADB = os.path.join(SDK, "platform-tools", "adb.exe")
SERIAL = "adb-R5CYA1FALYF-HsgRAI._adb-tls-connect._tcp"

print("=== Cleaning out/apk ===")
if os.path.exists("out/apk"):
    shutil.rmtree("out/apk")
os.makedirs("out/apk/classes", exist_ok=True)
os.makedirs("out/apk/res", exist_ok=True)
os.makedirs("out/apk/gen", exist_ok=True)

print("=== Compiling resources with aapt2 ===")
res_zip = "out/apk/res.zip"
subprocess.run([AAPT2, "compile", "--dir", "res", "-o", res_zip], check=True)

print("=== Linking resources with aapt2 ===")
base_apk = "out/apk/base.apk"
subprocess.run([
    AAPT2, "link", "-o", base_apk, "-I", AJ,
    "--manifest", "AndroidManifest.xml", res_zip,
    "--java", "out/apk/gen", "--min-sdk-version", "24", "--target-sdk-version", "35"
], check=True)

print("=== Compiling Java source files with javac ===")
java_files = glob.glob("src/ppitch/*.java")
gen_files = glob.glob("out/apk/gen/**/*.java", recursive=True)
javac_cmd = [
    "javac", "-encoding", "UTF-8", "-source", "17", "-target", "17",
    "-classpath", AJ, "-d", "out/apk/classes"
] + java_files + gen_files
subprocess.run(javac_cmd, check=True)

print("=== Converting to dex with d8 ===")
class_files = glob.glob("out/apk/classes/**/*.class", recursive=True)
d8_cmd = [
    "java", "-cp", D8_JAR, "com.android.tools.r8.D8",
    "--release", "--lib", AJ, "--min-api", "24", "--output", "out/apk"
] + class_files
subprocess.run(d8_cmd, check=True)

print("=== Packaging classes.dex into APK ===")
unsigned_apk = "out/apk/unsigned.apk"
shutil.copy(base_apk, unsigned_apk)
with zipfile.ZipFile(unsigned_apk, "a") as zf:
    zf.write("out/apk/classes.dex", "classes.dex")

print("=== Aligning APK with zipalign ===")
aligned_apk = "out/apk/aligned.apk"
if os.path.exists(aligned_apk):
    os.remove(aligned_apk)
subprocess.run([ZIPALIGN, "-f", "4", unsigned_apk, aligned_apk], check=True)

keystore = "release.keystore"
if not os.path.exists(keystore):
    print("=== Generating release keystore ===")
    subprocess.run([
        "keytool", "-genkeypair", "-keystore", keystore,
        "-storepass", "REDACTED_SET_PP_KEYSTORE_PASS", "-keypass", "REDACTED_SET_PP_KEYSTORE_PASS",
        "-alias", "pp", "-keyalg", "RSA", "-keysize", "2048",
        "-validity", "10000", "-dname", "CN=Novyra, O=Novyra"
    ], check=True)

apk_name = "HatTrick-v0.43.apk"
print(f"=== Signing APK: {apk_name} ===")
if os.path.exists(apk_name):
    os.remove(apk_name)
subprocess.run([
    APKSIGNER, "sign", "--ks", keystore,
    "--ks-pass", "pass:REDACTED_SET_PP_KEYSTORE_PASS", "--key-pass", "pass:REDACTED_SET_PP_KEYSTORE_PASS",
    "--out", apk_name, aligned_apk
], check=True)

print("=== Verifying APK ===")
subprocess.run([APKSIGNER, "verify", apk_name], check=True)
print(f"Build successful: {apk_name}")

print("=== Uninstalling existing app if present ===")
subprocess.run([ADB, "-s", SERIAL, "uninstall", "com.novyra.powerpitch"], capture_output=True)

print("=== Installing APK on connected device via adb ===")
subprocess.run([ADB, "-s", SERIAL, "install", apk_name], check=True)

print("=== Launching App ===")
subprocess.run([ADB, "-s", SERIAL, "shell", "am", "start", "-n", "com.novyra.powerpitch/ppitch.MainActivity"], check=True)
print("=== Done! App installed and launched successfully ===")
