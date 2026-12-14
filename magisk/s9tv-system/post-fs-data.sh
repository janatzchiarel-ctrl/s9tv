#!/system/bin/sh
# Rulează devreme la boot. Setări opționale controlate prin fișiere-flag în /data/adb/s9tv/
CFG=/data/adb/s9tv
mkdir -p $CFG
# ro.build.characteristics=tv doar dacă există flag-ul (testat separat; ștergi fișierul = revii la normal)
if [ -f $CFG/tv_characteristics ]; then
  resetprop ro.build.characteristics tv
fi
