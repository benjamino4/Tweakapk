#!/system/bin/sh
# TUNER bootstrap helper script (Android 7-10 USB ADB reference)
# Usage:
#   adb shell sh /sdcard/Android/data/dev.tuner.app/files/start.sh

echo "TUNER bootstrap diagnostic:"
id
getprop ro.build.version.sdk
getprop ro.product.model

if pm path moe.shizuku.privileged.api >/dev/null 2>&1; then
  echo "Shizuku package detected. Attempting standard starter if present..."
  if [ -f /sdcard/Android/data/moe.shizuku.privileged.api/start.sh ]; then
    sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh
  else
    echo "Shizuku starter not found at /sdcard/Android/data/moe.shizuku.privileged.api/start.sh"
  fi
else
  echo "Shizuku package not installed (moe.shizuku.privileged.api)."
fi
