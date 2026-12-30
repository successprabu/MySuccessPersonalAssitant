"""Check a signed Phase 25 preview with Android build-tools on PATH."""
import hashlib
import re
import subprocess
import sys
import zipfile
from pathlib import Path

apk = Path(sys.argv[1])


def require(ok, reason):
    if not ok:
        raise SystemExit(reason)


def run(*args):
    return subprocess.check_output(args, text=True)


certs = run("apksigner", "verify", "--print-certs", apk)
require("73c7f923c176138a9edd7967e07dbb3a9a189c3a88d9bf8ddc7933e6e0502d58" in certs, "Unexpected preview signer")
subprocess.run(["zipalign", "-c", "4", apk], check=True)
info = run("aapt", "dump", "badging", apk)
for expected in ("package: name='com.mysuccessai.voice.preview'", "versionCode='30'",
                 "versionName='3.3.2'", "application-label:'MySuccess PA'",
                 "sdkVersion:'26'", "targetSdkVersion:'35'"):
    require(expected in info, "Missing " + expected)
require("application-debuggable" not in info, "Debug build")
allowed = {"android.permission." + p for p in """
RECORD_AUDIO WRITE_SETTINGS CALL_PHONE CAMERA READ_CONTACTS MODIFY_AUDIO_SETTINGS INTERNET ACCESS_COARSE_LOCATION READ_CALENDAR
POST_NOTIFICATIONS RECEIVE_BOOT_COMPLETED FOREGROUND_SERVICE FOREGROUND_SERVICE_MICROPHONE
WAKE_LOCK BLUETOOTH BLUETOOTH_CONNECT""".split()}
allowed.add("com.android.alarm.permission.SET_ALARM")
permissions = set(re.findall(r"uses-permission[^:]*: name='([^']+)'", info))
require(permissions == allowed, f"Check permission changes {permissions ^ allowed}")
with zipfile.ZipFile(apk) as archive:
    require(archive.testzip() is None, "Corrupt APK")
    for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64"):
        for lib in ("vosk", "jnidispatch", "llm_inference_engine_jni"):
            archive.getinfo(f"lib/{abi}/lib{lib}.so")
    require(archive.read('assets/user_guide.txt') == (Path(__file__).resolve().parents[1] / 'app/src/main/assets/user_guide.txt').read_bytes(), 'Guide mismatch')
    digest = hashlib.sha256(archive.read("assets/wake.zip")).hexdigest()
    require(digest == "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498",
            "Wrong wake model")
print("Verified", apk.name, hashlib.sha256(apk.read_bytes()).hexdigest())
