"""파일 명세(converter `files` 출력)로 원본 쪽 보조 COBOL을 만든다.

- KSDSLOAD.cbl: 입력 인덱스 파일마다 줄 단위 텍스트 → BDB 인덱스 파일 적재 (키 정의는 대상 프로그램과 같게)
- KSDSUNLD.cbl: I-O/OUTPUT 인덱스 파일마다 주 키 순 고정 길이 순차 파일로 내리기 (DD: <ASSIGN>OUT)

사용법: python gen_ksds_utils.py <spec.tsv> <출력 폴더>
"""
import sys
from pathlib import Path


def read_spec(p: Path):
    rows = []
    for line in p.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        name, assign, org, access, reclen, key, alts, modes, using = line.split("\t")
        rows.append(dict(name=name, assign=assign, org=org, access=access, reclen=int(reclen), key=key,
                         alts=[] if alts == "-" else alts.split(","), modes=modes.split(","), using=using))
    return rows


def c(line: str) -> str:
    """8열부터 시작 (긴 줄이 있어 -free로 컴파일한다)."""
    return "       " + line


def key_records(prefix: str, f: dict) -> list[str]:
    """주 키와 보조 키를 각각 별도 01 레코드(같은 FD = 묵시적 REDEFINES)에 둔다."""
    out = []
    keys = [f["key"]] + f["alts"]
    for i, k in enumerate(keys):
        off, ln = map(int, k.split(":"))
        out.append(c(f"01  {prefix}-R{i}."))
        if off > 0:
            out.append(c(f"    05 FILLER PIC X({off})."))
        out.append(c(f"    05 {prefix}-K{i} PIC X({ln})."))
        rest = f["reclen"] - off - ln
        if rest > 0:
            out.append(c(f"    05 FILLER PIC X({rest})."))
    return out


def select(prefix: str, f: dict, access: str) -> list[str]:
    out = [c(f"    SELECT {prefix}-KSDS ASSIGN TO {f['assign']}"),
           c("           ORGANIZATION IS INDEXED"),
           c(f"           ACCESS MODE IS {access}"),
           c(f"           RECORD KEY IS {prefix}-K0")]
    for i in range(1, len(f["alts"]) + 1):
        out.append(c(f"           ALTERNATE RECORD KEY IS {prefix}-K{i}"))
    out.append(c("           FILE STATUS IS WS-STATUS."))
    return out


def loader(files: list[dict]) -> str:
    sel, fd, proc = [], [], []
    for n, f in enumerate(files):
        p = f"F{n}"
        sel.append(c(f"    SELECT {p}-IN ASSIGN TO {f['assign']}IN ORGANIZATION IS LINE SEQUENTIAL."))
        sel += select(p, f, "RANDOM")
        fd += [c(f"FD  {p}-IN."), c(f"01  {p}-IN-REC PIC X({f['reclen']}).")]
        fd += [c(f"FD  {p}-KSDS.")] + key_records(p, f)
        proc += [
            c(f"    OPEN INPUT {p}-IN OUTPUT {p}-KSDS"),
            c("    MOVE 'N' TO WS-EOF MOVE 0 TO WS-LOADED WS-REJECTED"),
            c("    PERFORM UNTIL WS-EOF = 'Y'"),
            c(f"       READ {p}-IN AT END MOVE 'Y' TO WS-EOF"),
            c("       NOT AT END"),
            c(f"          WRITE {p}-R0 FROM {p}-IN-REC"),
            c("          IF WS-STATUS = '00' ADD 1 TO WS-LOADED"),
            c("          ELSE ADD 1 TO WS-REJECTED END-IF"),
            c("       END-READ"),
            c("    END-PERFORM"),
            c(f"    DISPLAY 'LOAD {f['assign']} loaded=' WS-LOADED ' rejected=' WS-REJECTED"),
            c(f"    CLOSE {p}-IN {p}-KSDS"),
        ]
    return "\n".join([
        c("IDENTIFICATION DIVISION."), c("PROGRAM-ID. KSDSLOAD."), c("ENVIRONMENT DIVISION."),
        c("INPUT-OUTPUT SECTION."), c("FILE-CONTROL."), *sel, c("DATA DIVISION."), c("FILE SECTION."), *fd,
        c("WORKING-STORAGE SECTION."), c("01  WS-STATUS PIC XX."), c("01  WS-EOF PIC X."),
        c("01  WS-LOADED PIC 9(6)."), c("01  WS-REJECTED PIC 9(6)."), c("PROCEDURE DIVISION."), *proc,
        c("    STOP RUN."), ""])


def unloader(files: list[dict]) -> str:
    sel, fd, proc = [], [], []
    for n, f in enumerate(files):
        p = f"U{n}"
        sel += select(p, f, "SEQUENTIAL")
        sel.append(c(f"    SELECT {p}-OUT ASSIGN TO {f['assign']}OUT ORGANIZATION IS SEQUENTIAL."))
        fd += [c(f"FD  {p}-KSDS.")] + key_records(p, f)
        fd += [c(f"FD  {p}-OUT."), c(f"01  {p}-OUT-REC PIC X({f['reclen']}).")]
        proc += [
            c(f"    OPEN INPUT {p}-KSDS OUTPUT {p}-OUT"),
            c("    MOVE 'N' TO WS-EOF"),
            c("    PERFORM UNTIL WS-EOF = 'Y'"),
            c(f"       READ {p}-KSDS NEXT AT END MOVE 'Y' TO WS-EOF"),
            c(f"       NOT AT END WRITE {p}-OUT-REC FROM {p}-R0"),
            c("       END-READ"),
            c("    END-PERFORM"),
            c(f"    CLOSE {p}-KSDS {p}-OUT"),
        ]
    if not files:
        proc = [c("    CONTINUE")]
    return "\n".join([
        c("IDENTIFICATION DIVISION."), c("PROGRAM-ID. KSDSUNLD."), c("ENVIRONMENT DIVISION."),
        c("INPUT-OUTPUT SECTION."), c("FILE-CONTROL."), *sel, c("DATA DIVISION."), c("FILE SECTION."), *fd,
        c("WORKING-STORAGE SECTION."), c("01  WS-STATUS PIC XX."), c("01  WS-EOF PIC X."),
        c("PROCEDURE DIVISION."), *proc, c("    STOP RUN."), ""])


def main(spec: Path, out: Path) -> None:
    rows = read_spec(spec)
    idx = [r for r in rows if r["org"] == "INDEXED"]
    load = [r for r in idx if {"INPUT", "I-O"} & set(r["modes"])]
    unld = [r for r in idx if {"I-O", "OUTPUT"} & set(r["modes"])]
    out.mkdir(parents=True, exist_ok=True)
    (out / "KSDSLOAD.cbl").write_text(loader(load), encoding="ascii")
    (out / "KSDSUNLD.cbl").write_text(unloader(unld), encoding="ascii")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
