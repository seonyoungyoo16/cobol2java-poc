"""CBTRN01C 경계 데이터: 조회 실패 경로(INVALID KEY)를 일부러 지나가게 만든다.

- 일일 거래 7건마다 1건: 교차참조에 없는 카드 번호 → 'INVALID CARD NUMBER FOR XREF'
- 일일 거래 11건마다 1건: 교차참조에는 있지만 계좌가 없는 카드 → 'INVALID ACCOUNT NUMBER FOUND'
- 계좌 00000000020 삭제: 원래 데이터 중 이 계좌로 가는 거래도 계좌 조회 실패
- 카드 번호가 공백인 거래 1건

사용법: python make_trn_edge.py <CardDemo ASCII 폴더> <출력 폴더>
"""
import sys
from pathlib import Path

CARD_OFF = 262  # DALYTRAN-CARD-NUM (CVTRA06Y): 16+2+4+10+100+11+9+50+50+10


def lines(p: Path) -> list[str]:
    return p.read_text(encoding="ascii").replace("\r", "").splitlines()


def main(src: Path, out: Path) -> None:
    out.mkdir(parents=True, exist_ok=True)
    xref = lines(src / "cardxref.txt")
    acct = [a for a in lines(src / "acctdata.txt") if not a.startswith("00000000020")]
    orphan_cards = []
    for i in range(3):
        card = f"77770000000000{i:02d}"
        orphan_cards.append(card)
        xref.append(card + f"{900 + i:09d}" + f"{99999999901 + i:011d}" + " " * 14)
    tran = lines(src / "dailytran.txt")
    for n, t in enumerate(tran):
        t = t.ljust(350)
        if n % 7 == 3:
            t = t[:CARD_OFF] + f"99990000{n:08d}" + t[CARD_OFF + 16:]
        elif n % 11 == 5:
            t = t[:CARD_OFF] + orphan_cards[n % 3] + t[CARD_OFF + 16:]
        elif n == 42:
            t = t[:CARD_OFF] + " " * 16 + t[CARD_OFF + 16:]
        tran[n] = t.rstrip()
    (out / "cardxref.txt").write_text("\n".join(xref) + "\n", encoding="ascii")
    (out / "acctdata.txt").write_text("\n".join(acct) + "\n", encoding="ascii")
    (out / "dailytran.txt").write_text("\n".join(tran) + "\n", encoding="ascii")
    print(f"xref {len(xref)}, acct {len(acct)}, dailytran {len(tran)} -> {out}")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
