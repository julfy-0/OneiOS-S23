#!/system/bin/sh
MODDIR=${0%/*}
(
  until [ "$(getprop sys.boot_completed)" = "1" ]; do sleep 5; done
  sleep 10
  while [ ! -f "$MODDIR/disable" ]; do
    P=$(pidof vendor.samsung.hardware.biometrics.fingerprint-service)
    if [ -n "$P" ]; then
      CLASSPATH=$MODDIR/touch.jar nsenter -t ${P%% *} -m /system/bin/app_process /system/bin TouchServer > "$MODDIR/touch.log" 2>&1
    fi
    sleep 5
  done
) &
