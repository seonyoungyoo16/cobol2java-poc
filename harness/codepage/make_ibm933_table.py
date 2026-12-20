"""IBM933 기준표 만들기 (독립 오라클, c2j-gnucobol:3 컨테이너의 glibc iconv 로 실행).

  python3 harness/codepage/make_ibm933_table.py > test-data/codepage/ibm933-glibc.tsv

줄 형식 (탭 구분):
  S  <EBCDIC 1바이트 hex>  <유니코드 hex 또는 ->     한 바이트(SBCS) 영역, SO(0E)·SI(0F) 제외
  D  <유니코드 hex>  <IBM933 2바이트 hex 또는 ->     KS X 1001 두 바이트 문자 전체(EUC-KR 로 읽히는 것)
CodePageTest 가 JDK x-IBM933 과 줄마다 비교한다.
"""
import subprocess
import sys


def iconv(data, src, dst):
    p = subprocess.run(["iconv", "-f", src, "-t", dst], input=data, capture_output=True)
    return p.stdout if p.returncode == 0 else None


out = []
for b in range(256):
    if b in (0x0E, 0x0F):
        continue
    u = iconv(bytes([b]), "IBM933", "UTF-8")
    s = u.decode("utf-8") if u else ""
    out.append(f"S\t{b:02x}\t{ord(s):04x}" if len(s) == 1 else f"S\t{b:02x}\t-")

chars = []
for hi in range(0xA1, 0xFF):
    for lo in range(0xA1, 0xFF):
        try:
            chars.append(bytes([hi, lo]).decode("euc_kr"))
        except UnicodeDecodeError:
            pass
# 한 번에 바꾸고(SO + 2바이트 × n + SI), 실패하면 글자마다 바꾼다
whole = iconv("".join(chars).encode("utf-8"), "UTF-8", "IBM933")
if whole and whole[0] == 0x0E and whole[-1] == 0x0F and len(whole) == 2 + 2 * len(chars):
    pairs = [whole[1 + 2 * i:3 + 2 * i] for i in range(len(chars))]
else:
    pairs = []
    for c in chars:
        e = iconv(c.encode("utf-8"), "UTF-8", "IBM933")
        pairs.append(e[1:3] if e and len(e) == 4 and e[0] == 0x0E and e[3] == 0x0F else None)
for c, e in zip(chars, pairs):
    out.append(f"D\t{ord(c):04x}\t{e.hex() if e else '-'}")
sys.stdout.write("\n".join(out) + "\n")
