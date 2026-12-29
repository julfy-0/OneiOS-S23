#!/usr/bin/env bash
# Автонастройка xnuhost.conf, только для Galaxy S23 (SM-S911*).
#   bash s23-tune.sh            применить
#   bash s23-tune.sh --dry-run  только показать изменения
#   bash s23-tune.sh --restore  вернуть конфиг из последнего бэкапа
set -euo pipefail

ADB=${ADB:-adb.exe}
CONF=/data/local/tmp/oneios/config/xnuhost.conf
# список из строки galaxy-s23 в host_device.rs
JOBS="routined duetexpertd PerfPowerServices mediaanalysisd mediaanalysisd.service
intelligenceflowd intelligenceplatformd biomed modelcatalogd analyticsd photoanalysisd
suggestd siriknowledged spotlightknowledged spotlightknowledged.updater tipsd triald"

die() { echo "Ошибка: $*" >&2; exit 1; }
sh_() { "$ADB" ${SERIAL:+-s "$SERIAL"} shell "$1" </dev/null | tr -d '\r'; }
root() { sh_ "su -c '$1'"; }

model=$(sh_ "getprop ro.product.model") || die "телефон не найден (adb devices)"
[[ $model == SM-S911* ]] || die "это не S23, а '$model'"
[[ $(root "id -u") == 0 ]] || die "нет root"
root "test -f $CONF && echo ok" | grep -q ok || die "нет $CONF"

if [[ ${1:-} == --restore ]]; then
  last=$(root "ls -1 $CONF.tune-* 2>/dev/null" | tail -1)
  [[ -n $last ]] || die "бэкапов нет"
  root "cp $last $CONF"
  echo "Восстановлено из $last. Перезапусти iOS."
  exit 0
fi
[[ -z ${1:-} || $1 == --dry-run ]] || die "неизвестный параметр $1"

old=$(root "cat $CONF")
[[ -n $old ]] || die "конфиг пустой или не читается"

want=""
for j in $JOBS; do want+="com.apple.$j "; done

new=$(printf '%s\n' "$old" | awk -v want="$want" '
  function jobs(line,   i, n, w, m, k, l, out, list, seen) {
    n = split(line, w, /[ \t]+/)
    for (i = 1; i <= n; i++) {
      if (w[i] ~ /^oneios-disable-jobs-add=/) {
        sub(/^oneios-disable-jobs-add=/, "", w[i])
        list = list "," w[i]
      } else if (w[i] != "") out = out (out == "" ? "" : " ") w[i]
    }
    gsub(/ +/, ",", want); list = want list
    m = split(list, l, ",")
    list = ""
    for (k = 1; k <= m; k++)
      if (l[k] != "" && !seen[l[k]]++) list = list (list == "" ? "" : ",") l[k]
    return out (out == "" ? "" : " ") "oneios-disable-jobs-add=" list
  }
  /^native-cellular=/ { print "native-cellular=0"; nc = 1; next }
  /^boot-args-add=/   { print "boot-args-add=" jobs(substr($0, 15)); ba = 1; next }
  { print }
  END {
    if (!nc) print "native-cellular=0"
    if (!ba) print "boot-args-add=" jobs("")
  }')

len=$(printf '%s\n' "$new" | awk '/^boot-args-add=/ { print length($0) - 14 }')
(( len < 900 )) || die "boot-args-add слишком длинный ($len байт)"

if [[ $new == "$old" ]]; then echo "Уже настроено, менять нечего."; exit 0; fi
diff <(printf '%s\n' "$old") <(printf '%s\n' "$new") || true
[[ ${1:-} == --dry-run ]] && exit 0

bak=$CONF.tune-$(date +%Y%m%d-%H%M%S)
root "cp $CONF $bak"
b64=$(printf '%s\n' "$new" | base64 -w0)
root "echo $b64 | base64 -d > $CONF"
[[ $(root "cat $CONF") == "$new" ]] || { root "cp $bak $CONF"; die "запись не прошла, вернул бэкап"; }
echo "Готово. Бэкап: $bak. Перезапусти iOS."
