"""CBTRN03C(거래 상세 보고서) 검증 데이터.

원본 JCL(TRANREPT)은 CBTRN02C 가 처리 시각(TRAN-PROC-TS)을 채운 거래 파일을 카드 번호로 정렬해 넘긴다.
CardDemo dailytran 은 처리 시각이 공백이라, 처리 시각을 2022-01~07 사이로 채우고 카드 번호로 정렬해 만든다.

- trn03       : 모두 날짜 범위 안(2022-01-01 ~ 2022-07-06). 카드 바뀜 합계, 20줄 페이지 넘김, 음수 금액 편집
- trn03-cut   : 중간(40번째) 거래 하나가 범위 밖. NEXT SENTENCE 로 반복이 끝나 이후 거래와 마지막 합계가 없다
- trn03-empty : 거래 0건. EOF 분기에서 머리글 없이 페이지·총합계만 쓴다
- trn03-noparm: 날짜 파라미터 레코드 없음. 시작부터 EOF 로 보고 반복을 돌지 않는다
- trn03-badcard: 교차참조에 없는 카드. INVALID KEY → CEE3ABD ABEND(반환 코드 16)

사용법: python make_trn03_cases.py <CardDemo ASCII 폴더> <test-data 폴더>
"""
import sys
from pathlib import Path

TYPE, CAT, CARD, PROC = (16, 18), (18, 22), (262, 278), (304, 330)
PARM = b"2022-01-01 2022-07-06"


def lines(p: Path):
    return [l for l in p.read_bytes().replace(b"\r", b"").split(b"\n") if l]


def write(dirp: Path, name: str, recs) -> None:
    dirp.mkdir(parents=True, exist_ok=True)
    (dirp / name).write_bytes(b"".join(bytes(r).rstrip(b" ") + b"\n" for r in recs))


def main(src: Path, root: Path) -> None:
    xref = {l[:16] for l in lines(src / "cardxref.txt")}
    types = {l[:2] for l in lines(src / "trantype.txt")}
    cats = {l[:6] for l in lines(src / "trancatg.txt")}
    good = []
    for i, t in enumerate(lines(src / "dailytran.txt")):
        r = bytearray(t.ljust(350))
        key = bytes(r[TYPE[0]:TYPE[1]])
        if bytes(r[CARD[0]:CARD[1]]) in xref and key in types and key + bytes(r[CAT[0]:CAT[1]]) in cats:
            month = 1 + i % 7
            day = 1 + (i * 3) % 28
            if month == 7:
                day = 1 + i % 6           # 07-01 ~ 07-06 (끝 날짜 포함 경계)
            ts = f"2022-{month:02d}-{day:02d} 10:{i % 60:02d}:00.000000".encode()
            r[PROC[0]:PROC[1]] = ts
            good.append(r)
    good.sort(key=lambda r: (bytes(r[CARD[0]:CARD[1]]), bytes(r[:16])))
    good[0][PROC[0]:PROC[1]] = b"2022-01-01 00:00:00.000000"   # 시작 날짜 경계
    good[1][PROC[0]:PROC[1]] = b"2022-07-06 23:59:59.999999"   # 끝 날짜 경계

    write(root / "trn03", "transact.txt", good)
    write(root / "trn03", "dateparm.txt", [PARM])

    cut = [bytearray(r) for r in good[:80]]
    cut[39][PROC[0]:PROC[1]] = b"2022-07-07 00:00:00.000000"
    write(root / "trn03-cut", "transact.txt", cut)
    write(root / "trn03-cut", "dateparm.txt", [PARM])

    write(root / "trn03-empty", "transact.txt", [])
    write(root / "trn03-empty", "dateparm.txt", [PARM])

    write(root / "trn03-noparm", "transact.txt", good[:5])
    write(root / "trn03-noparm", "dateparm.txt", [])

    bad = [bytearray(r) for r in good[:12]]
    bad[7][CARD[0]:CARD[1]] = b"9999000000000009"
    write(root / "trn03-badcard", "transact.txt", bad)
    write(root / "trn03-badcard", "dateparm.txt", [PARM])
    print(f"trn03 {len(good)}, trn03-cut {len(cut)}, trn03-empty 0, trn03-noparm 5, trn03-badcard {len(bad)} -> {root}")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
