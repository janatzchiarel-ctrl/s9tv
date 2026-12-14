#!/system/bin/sh
# Rulează după boot.
CFG=/data/adb/s9tv
LOG=$CFG/service.log
mkdir -p $CFG
until [ "$(getprop sys.boot_completed)" = "1" ]; do sleep 2; done

# --- ADB pe Wi-Fi, port 5555 (pentru când portul USB e ocupat de adaptorul HDMI) ---
# Cheia PC-ului trebuie să fie deja autorizată; dezactivare: touch $CFG/no_adb_wifi
if [ ! -f $CFG/no_adb_wifi ]; then
  setprop service.adb.tcp.port 5555
  stop adbd; start adbd
fi

# --- API-uri ascunse permise (S9 TV cere fullscreen în DeX prin ActivityOptions) ---
settings put global hidden_api_policy 1
# Aplicațiile pe tot ecranul în DeX, nu în ferestre de telefon (DeX citește politica la pornire).
settings put global force_resizable_activities 1
content call --uri content://com.sec.android.desktopmode.uiservice.SettingsProvider/settings --method setSettings --extra key:s:launch_policy_developer_enabled --extra val:s:true >/dev/null 2>&1
content call --uri content://com.sec.android.desktopmode.uiservice.SettingsProvider/settings --method setSettings --extra key:s:taskbar_hide_bar_enabled --extra val:s:true >/dev/null 2>&1
# Tastatura pe ecranul DeX (TV), nu pe telefon: touch_keyboard=true = doar pe telefon.
content call --uri content://com.sec.android.desktopmode.uiservice.SettingsProvider/settings --method setSettings --extra key:s:touch_keyboard --extra val:s:false >/dev/null 2>&1
# --- Permisiunile S9 TV care nu se pot cere din aplicație ---
# setări sistem (policy_control, tastatura TV) și fereastra de volum pe ecranul DeX.
pm grant ro.ioan.s9tv android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1
appops set ro.ioan.s9tv SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1

# --- Paznic pentru serviciul S9 TV (taste, pornire automată pe TV) ---
# La ieșirea din DeX Samsung omoară procesele aplicației (proc_dex_display_disabled), iar
# Android 10 nu mai repornește singur serviciul de accesibilitate. Dacă e activat în setări
# dar procesul lipsește, îl scoatem și îl punem la loc în listă: asta îl repornește.
# Dezactivare: touch $CFG/no_watchdog
SVC=ro.ioan.s9tv/ro.ioan.s9tv.VoiceKeyService
(
  MISS=0
  while true; do
    sleep 3
    [ -f $CFG/no_watchdog ] && continue
    V=$(settings get secure enabled_accessibility_services)
    case "$V" in *$SVC*) ;; *) MISS=0; continue ;; esac
    if [ -n "$(pidof ro.ioan.s9tv)" ]; then MISS=0; continue; fi
    MISS=$((MISS+1))
    [ $MISS -lt 2 ] && continue
    settings put secure enabled_accessibility_services ""
    sleep 1
    settings put secure enabled_accessibility_services "$V"
    settings put secure accessibility_enabled 1
    echo "$(date) serviciu S9 TV repornit" >> $LOG
    MISS=0
  done
) &

# --- Limitator încărcare: oprește la HIGH%, repornește la LOW% ---
# Valori în $CFG/charge_limit (ex. "85 80"); dezactivare: echo 0 > $CFG/charge_limit
B=/sys/class/power_supply/battery
[ -f $CFG/charge_limit ] || echo "85 80" > $CFG/charge_limit
echo "$(date) service start" > $LOG
while true; do
  set -- $(cat $CFG/charge_limit 2>/dev/null)
  HIGH=${1:-85}; LOW=${2:-80}
  CAP=$(cat $B/capacity)
  SLATE=$(cat $B/batt_slate_mode)
  if [ "$HIGH" = "0" ]; then
    [ "$SLATE" = "1" ] && echo 0 > $B/batt_slate_mode
  elif [ "$CAP" -ge "$HIGH" ] && [ "$SLATE" = "0" ]; then
    echo 1 > $B/batt_slate_mode; echo "$(date) $CAP% -> stop" >> $LOG
  elif [ "$CAP" -le "$LOW" ] && [ "$SLATE" = "1" ]; then
    echo 0 > $B/batt_slate_mode; echo "$(date) $CAP% -> start" >> $LOG
  fi
  sleep 60
done
