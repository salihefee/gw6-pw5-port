#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Laptop: lpm_guard of r930boot.sh with stand-ins, eight cases. usage: lpm.sh <work dir>
S=$(cd "$(dirname "$0")/../../targets/r930/patches/30-boot-fixes" && pwd)/r930boot.sh
D=$1
rm -rf $D
mkdir -p $D
one() {
  W=$D/$1
  case_=$1
  mkdir -p $W
  F=$W/tries
  cd $W
  eval "$(sed -n '/^lpm_guard()/,/^}/p' $S)"
  say() { echo "$*" >>log; }
  sync() { :; }
  t=0
  c=100
  sleep() { t=$((t + 1)); }
  setprop() {
    [ $1 = ctl.start ] && : >run || rm -f run
    echo "$*" >>props
  }
  getprop() {
    [ $case_ = unplug ] && [ $t -gt 5 ] && echo shutdown
    :
  }
  pidof() {
    [ -e run ] || return
    case $case_ in never) ;; crash)
      n_=$(($(cat c 2>/dev/null || echo 100) + 1))
      echo $n_ >c
      echo $n_
      ;;
    once) [ $t -lt 4 ] && echo 100 || echo 101 ;; *) echo 100 ;; esac
  }
  case $case_ in used5) echo 5 >$F ;; full) echo 6 >$F ;; nocount) mkdir $F ;; esac
  lpm_guard 2>/dev/null
  got="$(cat $F 2>/dev/null) $([ -e run ] && echo on || echo off)"
  case $case_ in good | used5 | once | unplug) want="0 on" ;; crash | never) want="1 off" ;; full) want="6 off" ;; nocount) want=" off" ;; esac
  [ "$got" = "$want" ] && echo "PASS $case_: count, lpm = $got" || echo "FAIL $case_: $got, expected $want"
}
for c in good used5 full nocount crash never once unplug; do (one $c) & done
wait
