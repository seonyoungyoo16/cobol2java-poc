"""경계값 데이터셋 생성기 (결정적, seed 고정).

CardDemo 원본 데이터를 바탕으로 다음 상황을 일부러 만든다.
- 음수·0.01·최댓값에 가까운 잔액, 소수 셋째 자리 이하가 잘리는 이자
- 계좌 그룹: 공백(→ DEFAULT 금리로 재조회), A000000000, ZEROAPR(이자 0), PROMO(음수 금리 포함, 일부 조합 누락 → DEFAULT)
- 계좌당 거래 분류 1~3개 (이자 합산)

사용법: python make_edge_dataset.py <원본 ASCII 폴더> <출력 폴더>
"""
import random
import sys
from pathlib import Path

POS = "{ABCDEFGHI"
NEG = "}JKLMNOPQR"


def zoned(value_cents: int, digits: int) -> str:
    """부호 있는 존드 십진(오버펀치) 문자열."""
    s = str(abs(value_cents)).rjust(digits, "0")[-digits:]
    last = int(s[-1])
    return s[:-1] + (NEG[last] if value_cents < 0 else POS[last])


def read_lines(p: Path) -> list[str]:
    return p.read_text(encoding="latin-1").replace("\r", "").splitlines()


def main(src: Path, out: Path) -> None:
    rnd = random.Random(20261205)
    out.mkdir(parents=True, exist_ok=True)
    accts = [l.ljust(300) for l in read_lines(src / "acctdata.txt") if l.strip()]
    xref = [l for l in read_lines(src / "cardxref.txt") if l.strip()]
    disc = [l for l in read_lines(src / "discgrp.txt") if l.strip()]

    groups = ["          ", "A000000000", "ZEROAPR   ", "PROMO     "]
    new_accts = []
    for i, a in enumerate(accts):
        g = groups[i % 4]
        new_accts.append(a[:112] + g + a[122:300])

    # PROMO 금리: 일부 조합만 정의 → 나머지는 DEFAULT로 재조회
    promo = [("01", "0001", 99), ("01", "0002", 2499), ("04", "0001", -125), ("05", "0001", 1)]
    for tc, cat, rate in promo:
        disc.append(("PROMO".ljust(10) + tc + cat + zoned(rate, 6)).ljust(50, "0"))

    combos = [("01", "0001"), ("01", "0002"), ("01", "0003"), ("01", "0004"), ("04", "0001"),
              ("05", "0001"), ("06", "0002"), ("07", "0001")]
    special = [1, -1, 99999999999, -99999999999, 12345678901, 333, -333, 7, 0]
    tcat = []
    for i, a in enumerate(new_accts):
        acct_id = a[:11]
        for tc, cat in rnd.sample(combos, rnd.randint(1, 3)):
            if rnd.random() < 0.3:
                cents = special[rnd.randrange(len(special))]
            else:
                cents = rnd.randint(-5_000_000, 50_000_000)
            tcat.append((acct_id + tc + cat + zoned(cents, 11)).ljust(50, "0"))
    tcat.sort()

    (out / "acctdata.txt").write_text("\n".join(new_accts) + "\n", encoding="latin-1")
    (out / "cardxref.txt").write_text("\n".join(xref) + "\n", encoding="latin-1")
    (out / "discgrp.txt").write_text("\n".join(disc) + "\n", encoding="latin-1")
    (out / "tcatbal.txt").write_text("\n".join(tcat) + "\n", encoding="latin-1")
    print(f"edge dataset: accounts={len(new_accts)} tcatbal={len(tcat)} discgrp={len(disc)} -> {out}")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
