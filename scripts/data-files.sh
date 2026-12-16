#!/usr/bin/env bash
# verify.sh·boundary.sh 가 같이 쓰는 데이터 파일 이름 규칙.
# ASSIGN(DD) 이름 → 데이터 파일 이름. 입력 폴더에도 CardDemo 원본에도 없으면 빈 파일.
# TRANFILE(거래 마스터)·DATEPARM(보고 기간)은 CardDemo ASCII 에 없어 데이터셋 폴더에서만 읽는다.
data_file() {
  case "$1" in
    CARDFILE) echo carddata ;; XREFFILE|CARDXREF) echo cardxref ;; CUSTFILE) echo custdata ;;
    ACCTFILE) echo acctdata ;; DALYTRAN) echo dailytran ;; TCATBALF) echo tcatbal ;;
    DISCGRP) echo discgrp ;; TRANTYPE) echo trantype ;; TRANCATG) echo trancatg ;;
    TRANFILE) echo transact ;; DATEPARM) echo dateparm ;;
    ACCTMAST) echo acctmast ;;
    USRSEC) echo usrsec ;; SIGNREQ) echo signreq ;; TAUDIS) echo taudis ;; TFREQ) echo tfreq ;; *) echo "" ;;
  esac
}
