#!/system/bin/sh
echo 0 > /sys/class/power_supply/battery/batt_slate_mode
setprop service.adb.tcp.port -1
