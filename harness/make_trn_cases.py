"""CBTRN01C 추가 경계 데이터 (AI 검토가 짚은 빈틈을 실행 비교로 확인).

- trn-empty : 일일 거래 0건. EOF 직후 초기값(공백) 레코드로 한 번 조회하는 경로
- trn-one   : 일일 거래 1건. 마지막 레코드를 EOF 뒤 한 번 더 조회하는 경로
- trn-bytes : DISPLAY 바이트 보존과 숫자 MOVE
    UTF-8·EUC-KR 한글, 음수 금액 오버펀치(-5, -0), FILLER 제어 바이트(0x00 포함),
    교차참조 ACCT-ID가 숫자가 아님('0000ABC1234') / 공백
파일이 없는 경우(ABEND)는 데이터가 아니라 scripts/verify.sh 의 MISSING=CUSTFILE 로 만든다.

사용법: python make_trn_cases.py <CardDemo ASCII 폴더> <test-data 폴더>
"""
import sys
from pathlib import Path

# CVTRA06Y 오프셋
AMT, NAME, CITY, DESC, CARD, FILLER = (132, 143), (152, 202), (202, 252), (32, 132), (262, 278), (330, 350)


def put(rec: bytearray, span, value: bytes) -> None:
    a, b = span
    rec[a:b] = value[: b - a].ljust(b - a, b" ")


def main(src: Path, root: Path) -> None:
    tran = [l for l in (src / "dailytran.txt").read_bytes().replace(b"\r", b"").split(b"\n") if l]
    xref = [l for l in (src / "cardxref.txt").read_bytes().replace(b"\r", b"").split(b"\n") if l]

    (root / "trn-empty").mkdir(parents=True, exist_ok=True)
    (root / "trn-empty" / "dailytran.txt").write_bytes(b"")

    (root / "trn-one").mkdir(parents=True, exist_ok=True)
    (root / "trn-one" / "dailytran.txt").write_bytes(tran[0] + b"\n")

    out = root / "trn-bytes"
    out.mkdir(parents=True, exist_ok=True)
    recs = [bytearray(t.ljust(350)) for t in tran[:6]]
    put(recs[0], NAME, "한국상점 강남점".encode("utf-8"))
    put(recs[0], CITY, "서울특별시".encode("utf-8"))
    put(recs[1], AMT, b"0000012345N")          # -123.45
    put(recs[2], AMT, b"0000000000}")          # -0.00
    put(recs[2], DESC, "환불 처리".encode("euc-kr"))
    recs[3][FILLER[0]:FILLER[1]] = bytes([0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 11, 12, 14, 15, 16, 17, 18, 27, 31, 127])
    put(recs[4], CARD, b"8888000000000001")
    put(recs[5], CARD, b"8888000000000002")
    xref.append(b"8888000000000001" + b"000000901" + b"0000ABC1234" + b" " * 14)
    xref.append(b"8888000000000002" + b"000000902" + b" " * 11 + b" " * 14)
    (out / "dailytran.txt").write_bytes(b"".join(bytes(r).rstrip(b" ") + b"\n" for r in recs))
    (out / "cardxref.txt").write_bytes(b"".join(x + b"\n" for x in xref))
    print(f"trn-empty 0, trn-one 1, trn-bytes {len(recs)} (+2 xref) -> {root}")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
