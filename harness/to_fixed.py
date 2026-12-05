"""줄 단위 텍스트를 고정 길이 레코드 순차 파일(줄바꿈 없음)로 바꾼다. 짧은 줄은 공백으로 채운다.

사용법: python to_fixed.py <입력.txt> <출력.dat> <레코드 길이>
"""
import sys

src, dst, n = sys.argv[1], sys.argv[2], int(sys.argv[3])
with open(src, "rb") as f:
    lines = f.read().replace(b"\r", b"").split(b"\n")
if lines and lines[-1] == b"":
    lines.pop()
with open(dst, "wb") as f:
    for ln in lines:
        if len(ln) > n:
            sys.exit(f"record longer than {n}: {len(ln)}")
        f.write(ln.ljust(n, b" "))
