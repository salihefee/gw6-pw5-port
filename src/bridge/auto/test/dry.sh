#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Rehearsal of install.sh on the laptop with stand-ins for the watch's commands. usage: dry.sh <new work dir>
cd "$(dirname "$0")/.."
W=$1
rm -rf $W
mkdir -p $W
one() {
  c=$1
  want=$2
  R=$W/$c
  P=$R/data/local/tmp/r930shim
  A=$R/data/local/tmp/r930auto
  D=$R/data/system/r930spo2
  mkdir -p $P $R/bin $D $R/data/local/tmp/r930hr $R/dev/r930shimlog
  touch $D/sleep.bin.sent
  : >$R/calls
  mk() {
    echo "jar $1" >$2
    s=$(sha256sum $2 | cut -c1-64)
    printf ': x W=%s;\necho "10 %s" > %s/on.log; cp %s/wear-service.jar %s/active.jar; echo switch-%s >> %s/calls\n' $s "$4" $P $P $R $1 $R >$3
  }
  o="ON: x"
  [ $c = undo ] && o="UNDO: x"
  mk v4 $P/wear-service.jar $P/on.sh "ON: x"
  mk v5 $P/new.jar $P/new_on.sh "$o"
  cp $P/wear-service.jar $R/active.jar
  echo up4 >$P/up.sh
  echo up5 >$P/new_up.sh
  [ $c = already ] && {
    cp $P/new.jar $R/active.jar
    mkdir $P/old
    cp $P/wear-service.jar $P/on.sh $P/up.sh $P/old/
    cp $P/new.jar $P/wear-service.jar
    cp $P/new_on.sh $P/on.sh
  }
  [ $c = badjar ] && echo x >>$P/new.jar
  [ $c = waiting ] && touch $D/20261227-010101.night
  echo rec >$P/r930night
  N=$(sha256sum $P/r930night | cut -c1-64)
  [ $c = badrec ] && echo x >>$P/r930night
  l="listening: 0 0"
  [ $c = recorder ] && l="listening: -1 0"
  cat >$P/auto.sh <<Z
case \$1 in start) echo "clock sent 10:00:00 UTC, zone 10800 s: 0 0" >> $A/log.txt; echo "$l" >> $A/log.txt; touch $R/rec; echo rec-start >> $R/calls;; stop) rm -f $R/rec; echo rec-stop >> $R/calls;; esac
Z
  echo 'n=4; [ "$CASE" = fixes ] && n=3; [ "$CASE" = fixes2 ] && grep -q switch-v5 $R/calls 2>/dev/null && ! grep -q switch-v4 $R/calls && n=3; for i in 1 2 3 4; do [ $i -le $n ] && echo "OK   file"; done' >$R/data/local/tmp/r930hr/status.sh
  mkdir -p $R/data/local/tmp/r930hal
  if [ $c = already ]; then echo og >$R/drv; else echo patched >$R/drv; fi
  echo new >$P/new_status.sh
  cp $R/data/local/tmp/r930hr/status.sh $P/new_status.sh
  echo "# old" >>$R/data/local/tmp/r930hr/status.sh
  cat >$R/data/local/tmp/r930hal/on2.sh <<Z
if [ \$1 = off ]; then [ $c = drvfile ] || echo og > $R/drv; [ $c = drvdead ] || echo 2 > $R/hal; echo drv-off >> $R/calls; else echo patched > $R/drv; echo drv-on >> $R/calls; fi
Z
  echo 1 >$R/hal
  printf '#!/bin/bash\nexit 0\n' >$R/bin/kill
  cat >$R/bin/sha256sum <<'Z'
#!/bin/bash
[ "$1" = "$R/drv" ] && { [ "$(cat $R/drv)" = og ] && echo "924fd4fe00  x" || echo "4b8f0fe900  x"; exit; }; exec /usr/bin/sha256sum "$@"
Z
  for b in chcon chown; do printf '#!/bin/bash\ntrue\n' >$R/bin/$b; done
  cat >$R/bin/df <<'Z'
#!/bin/bash
echo h; [ $CASE = storage ] && echo "a b c 9000 e" || echo "a b c 72000 e"
Z
  cat >$R/bin/pidof <<'Z'
#!/bin/bash
case $1 in *multihal) cat $R/hal;; com.google.android.wearable.healthservices) [ $CASE = whsloop ] && [ "$(cat $R/drv)" = og ] && echo $RANDOM$RANDOM || echo 6;; system_server) [ $CASE = restarted ] && [ -e $R/rec ] && echo 78 || echo 77;; night) [ $CASE = oldrec ] && echo 9;; r930night) [ -e $R/rec ] && [ $CASE != ended ] && echo 8;; hrkeep) [ $CASE = hrkeep ] || echo 5;; *) echo 6;; esac; true
Z
  cat >$R/bin/logcat <<'Z'
#!/bin/bash
f=; p=; for x in "$@"; do [ "$p" = -f ] && f=$x; p=$x; done
case "$*" in *"-d -b crash"*) [ $CASE = crash ] && echo "x Process: com.fitbit.FitbitMobile, PID: 1"; [ $CASE = face ] && echo "x Process: com.google.android.wearable.watchface.rwf, PID: 1"; exit 0;; *"-d -v threadtime -T"*) [ $CASE = noask2 ] || echo "x R930Spo2: start requested [65539]"; exit 0;; esac
[ -n "$f" ] || exit 0; [ $CASE = noask ] || echo "12-27 11:00:00.000    77    78 I R930Spo2: start requested [1, 65538, 65539]" > $f
D=$R/data/system/r930spo2; for i in $(seq 300); do [ $CASE != deaf ] && [ -e $D/00000000-000000.night ] && { mv $D/00000000-000000.night $D/00000000-000000.bad; echo "77 78 I R930Spo2: night 00000000-000000: nothing to send" >> $f; exit; }; /usr/bin/sleep .02; done
Z
  chmod 755 $R/bin/*
  sed -e "s#N=[0-9a-f]\{64\}#N=$N#; s#/data/data/#/nodata/#g; s#/data/local/tmp#$R/data/local/tmp#g; s#=/data/system#=$R/data/system#; s#/dev/r930#$R/dev/r930#g; s#/sys/power/wake_lock#/dev/null#; s#sleep [0-9]*#sleep 0.02#g; s#/system/framework/wear-service.jar#$R/active.jar#g; s#=/vendor/lib/hw/sensors.default.so#=$R/drv#; s#kill \$w .*#:#" install.sh >$R/i.sh
  python3 -I - $R/i.sh $c <<'Z'
import sys; p,c=sys.argv[1:]; L=open(p).read().split('\n'); i=[k for k,l in enumerate(L) if l.startswith('cd ')][0]; j=[k for k,l in enumerate(L) if l.startswith('[ $a = 0 ]')][0]
d=p[:-4]+'dev/r930v'; L[i:j]=[f'mkdir -p {d}; echo x > {d}/new.vdex; a=0; b={1 if c=="compile" else 0}; X=']; open(p,'w').write('\n'.join(L))
Z
  CASE=$c R=$R PATH=$R/bin:$PATH timeout 60 bash $R/i.sh
  g="$(cat $R/active.jar 2>/dev/null) $([ -e $R/rec ] && echo rec-on || echo rec-off) $(tail -1 $P/install.log)"
  [ "$g" = "$want FINISHED" ] && v=PASS || v=FAIL
  [ $v = PASS ] && case "$want" in *v4*)
    [ "$(cat $P/wear-service.jar $P/up.sh | tr '\n' ' ')" = "jar v4 up4 " ] || v="FAIL files"
    grep -q "# old" $R/data/local/tmp/r930hr/status.sh && [ "$(cat $R/drv)" = patched ] || v="FAIL driver not put back"
    ;;
  *) [ "$(cat $R/drv)" = og ] && { [ $c = already ] || ! grep -q "# old" $R/data/local/tmp/r930hr/status.sh; } || v="FAIL driver" ;; esac
  ls $D | grep -q 00000000 && v="FAIL test file left"
  echo "$v $c: $g | $(grep -E 'STOPPED|INSTALLED' $P/install.log | cut -c1-90) | $(tr '\n' ' ' <$R/calls 2>/dev/null)"
}
one ok "jar v5 rec-on" &
one already "jar v5 rec-on" &
for c in drvfile drvdead noask2 whsloop face badjar badrec storage oldrec fixes compile undo noask hrkeep fixes2 deaf crash recorder ended restarted waiting; do one $c "jar v4 rec-off" & done
wait
