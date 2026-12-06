"""CREASTMT.JCL STEP010 의 SORT 를 재현해 CBSTM03A/B 가 읽는 TRNXFILE(카드번호+거래 ID 키, 350바이트)을 만든다.

  SORT FIELDS=(263,16,CH,A,1,16,CH,A)
  OUTREC FIELDS=(1:263,16,17:1,262,279:279,50)

입력은 거래 파일(TRANSACT 와 같은 350바이트 레이아웃, 예: dailytran.txt). 남는 자리(329~350)는 공백.
사용법: python make_trnxfl.py <거래.txt> <출력 trnxfl.txt>
"""
import sys

src, dst = sys.argv[1], sys.argv[2]
with open(src, "rb") as f:
    recs = [ln.ljust(350, b" ") for ln in f.read().replace(b"\r", b"").split(b"\n") if ln]
recs.sort(key=lambda r: (r[262:278], r[0:16]))
with open(dst, "wb") as f:
    for r in recs:
        out = (r[262:278] + r[0:262] + r[278:328]).ljust(350, b" ")
        f.write(out + b"\n")
