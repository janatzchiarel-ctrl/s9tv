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
