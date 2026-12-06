"""재산세 계산 일괄 검증용 입력 데이터 생성 (시드 고정).

산출물 (samples/taxe/data/ASCII):
  taudis.txt  세율 파일 TAUDIS (3000자 고정, 키 12자 순서) — 국세청 원본의 레코드 구조
              (T800 + T84D/T84C/T84R) 를 그대로 따른다.
  tfreq.txt   계산 요청 (609자) — 건물분(XCOMBAT) / 토지분(XCOMNBA) 입력 600자.

원본 카피북은 vendor/taxe-fonciere/src 에서 읽는다. 값은 자릿수·부호·소수점 규칙만 지킨
임의 값이다 (실제 세율·과세표준이 아님). 검증 목적은 같은 입력에서 원본과 변환본의 결과가
바이트 단위로 같은지 확인하는 것이다.

python samples/taxe/tools/make_data.py
"""
import random
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
SRC = ROOT / "vendor" / "taxe-fonciere" / "src"
OUT = ROOT / "samples" / "taxe" / "data" / "ASCII"
RNG = random.Random(20181231)
LOW = "\x00"


# ------------------------------------------------------------------ 카피북 배치 계산

def logical_text(copybook, prefix):
    """8~72열 코드만 모으고 'X' 를 접두어로 바꾼다 (COPY ... REPLACING 'X' BY 접두어)."""
    out = []
    for raw in (SRC / f"{copybook}.cpy").read_text(encoding="latin-1").splitlines():
        raw = raw.replace("\t", "    ")
        if len(raw) < 7 or raw[6] in "*/":
            continue
        out.append(raw[7:72])
    return " ".join(out).replace("'X'", prefix)


def pic_info(pic):
    p = pic.upper()
    expanded = re.sub(r"(.)\((\d+)\)", lambda m: m.group(1) * int(m.group(2)), p)
    signed = expanded.startswith("S")
    body = expanded.lstrip("S")
    if "V" in body:
        ip, fp = body.split("V")
    else:
        ip, fp = body, ""
    numeric = set(body) <= set("9V")
    length = len(ip) + len(fp)
    return {"numeric": numeric, "len": length, "int": len(ip), "scale": len(fp), "signed": signed}


def parse_entries(text):
    """레벨 항목 목록: (level, name, pic, occurs, redefines)."""
    entries = []
    for stmt in re.split(r"\.(?:\s|$)", text):
        toks = stmt.split()
        if not toks or not toks[0].isdigit():
            continue
        level = int(toks[0])
        if level == 88:
            continue
        name = toks[1] if len(toks) > 1 else "FILLER"
        pic = occurs = redef = None
        i = 2
        while i < len(toks):
            t = toks[i].upper()
            if t in ("PIC", "PICTURE"):
                i += 1
                if toks[i].upper() == "IS":
                    i += 1
                pic = toks[i]
            elif t == "OCCURS":
                occurs = int(toks[i + 1])
                i += 1
            elif t == "REDEFINES":
                redef = toks[i + 1]
                i += 1
            i += 1
        entries.append({"level": level, "name": name, "pic": pic, "occurs": occurs or 1, "redef": redef, "kids": []})
    return entries


def tree(entries):
    root = {"level": 0, "name": "ROOT", "pic": None, "occurs": 1, "redef": None, "kids": []}
    stack = [root]
    for e in entries:
        while stack[-1]["level"] >= e["level"]:
            stack.pop()
        stack[-1]["kids"].append(e)
        stack.append(e)
    return root


def size(node):
    if node["pic"]:
        return pic_info(node["pic"])["len"]
    return sum(size(k) * k["occurs"] for k in node["kids"] if not k["redef"])


def leaves(node, off=0):
    """REDEFINES 가 아닌 기본 항목: (이름, 위치, PIC 정보)."""
    if node["pic"]:
        yield node["name"], off, pic_info(node["pic"])
        return
    pos = off
    for k in node["kids"]:
        if k["redef"]:
            continue
        one = size(k)
        for n in range(k["occurs"]):
            yield from leaves(k, pos + n * one)
        pos += one * k["occurs"]


def layout(copybooks, prefix):
    text = " ".join(logical_text(c, prefix) for c in copybooks)
    root = tree(parse_entries(text))
    return list(leaves(root)), size(root)


# ------------------------------------------------------------------ 값

def zoned(value, info):
    """부호 있는 존 10진수: 마지막 자리에 부호를 겹친다 (-fsign=EBCDIC: + {A..I, - }J..R)."""
    digits = f"{abs(value):0{info['len']}d}"[-info['len']:]
    if not info["signed"]:
        return digits
    last = int(digits[-1])
    over = "{ABCDEFGHI"[last] if value >= 0 else "}JKLMNOPQR"[last]
    return digits[:-1] + over


def number(info, hi=None):
    if info["scale"]:
        # 세율·비율: 정수부는 작게, 소수부는 끝까지 채운다
        ip = RNG.randint(0, min(10 ** info["int"] - 1, 45))
        fp = RNG.randint(0, 10 ** info["scale"] - 1)
        return zoned(ip * 10 ** info["scale"] + fp, info)
    top = hi if hi is not None else 10 ** min(info["len"], 6) - 1
    return zoned(RNG.randint(0, top), info)


FLAGS = [" ", " ", "O", "N", "1", "2"]


def text_value(name, info):
    if "FILLER" in name:
        return " " * info["len"]
    if info["len"] == 1:
        return RNG.choice(FLAGS)
    letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ "
    return "".join(RNG.choice(letters) for _ in range(info["len"])).rstrip().ljust(info["len"])


def fill(fields, length, overrides):
    buf = [" "] * length
    for name, off, info in fields:
        short = name.split("-", 2)[-1]
        if name in overrides:
            v = overrides[name]
        elif short in overrides:
            v = overrides[short]
        elif info["numeric"]:
            v = number(info)
        else:
            v = text_value(name, info)
        if callable(v):
            v = v(info)
        v = str(v)
        if info["numeric"] and v.lstrip("-").isdigit():
            v = zoned(int(v), info)
        v = v.ljust(info["len"])[: info["len"]]
        buf[off: off + info["len"]] = list(v)
    return "".join(buf)


# ------------------------------------------------------------------ 세율 파일 TAUDIS

COMMUNES = {  # 부서(DEPDIR) -> 코뮌 코드
    "750": ["101", "102", "103", "104"],
    "691": ["123", "266"],
    "130": ["055"],
}
IFPS = {("750", "101"): [("751", "001")], ("750", "102"): [("751", "002")], ("691", "123"): [("692", "010")],
        ("750", "103"): [("751", "003")], ("691", "266"): [("692", "011")], ("130", "055"): [("131", "001")]}
NOT_VALIDATED = {("750", "104")}  # GCOVEF 가 'V' 가 아닌 코뮌: EFITAUX2 가 CR 12 / RC 10


def taudis():
    recs = []
    year = 2018
    for dep, coms in COMMUNES.items():
        fields, n = layout(["T800", "T84D"], "T-D")
        key = dep + LOW * 9
        recs.append(key + fill(fields, n, {"JANROL": year, "PNBAGN": (lambda i: "9999000000") if dep == "130" else number})[12:])
        for com in coms:
            fields, n = layout(["T800", "T84C"], "T-C")
            v = "N" if (dep, com) in NOT_VALIDATED else "V"
            key = dep + com + LOW * 6
            recs.append(key + fill(fields, n, {"GCOVEF": v, "DEPDIR": dep, "CCOCOM": com, "JANROL": year})[12:])
            for ifp, per in IFPS.get((dep, com), []):
                fields, n = layout(["T800", "T84R"], "T-R")
                key = dep + com + ifp + per
                recs.append(key + fill(fields, n, {"JAN": year, "JANROL": year})[12:])
    recs = [r.ljust(3000)[:3000] for r in recs]
    recs.sort(key=lambda r: r[:12].encode("latin-1"))
    return recs


# ------------------------------------------------------------------ 요청

def base_amount(info):
    return RNG.choice([0, RNG.randint(1, 9999), RNG.randint(10000, 999999), RNG.randint(1000000, 50000000)])


def request(no, kind, mode, dep, com, ifp=None, year="2018", bad=None):
    if kind == "B":
        fields, n = layout(["XCOMBAT"], "COMBAT")
        ov = {"CCOBNB": "2", "GTAUOM": lambda i: RNG.choice(["  ", " P", "RA", "RB", "RE"])}
    else:
        fields, n = layout(["XCOMNBA"], "COMNONBA")
        ov = {"CCOBNB": "1"}
    ov.update({"DAN": year, "CC2DEP": dep[:2], "CCODIR": dep[2], "CCOCOM": com, "DSRPAR": "A",
               "CGROUP": "+", "NNUPRO": RNG.randint(1, 99999),
               "GTOTAU": lambda i: RNG.choice(["O", "N", " "]),
               "CCOIFP": ifp[0] if ifp else "   ", "CCPPER": ifp[1] if ifp else "   ",
               "PVLTOM": lambda i: zoned(RNG.randint(0, 10 ** 15), i)})
    for name, off, info in fields:
        short = name.split("-", 1)[1]
        if info["numeric"] and info["signed"] and short not in ov:
            ov[name] = lambda i: zoned(base_amount(i) * (-1 if RNG.random() < 0.05 else 1), i)
    if bad:
        prefix = "COMBAT" if kind == "B" else "COMNONBA"
        ov.update({f"{prefix}-{k}": v for k, v in bad.items()})  # 이름 전체 키가 짧은 키보다 먼저 쓰인다
    area = fill(fields, n, ov).ljust(600)[:600]
    return f"{no:08d}" + kind + mode + area


def requests():
    out = []
    no = 1
    pairs = [(d, c) for d, cs in COMMUNES.items() for c in cs]
    for kind in ("B", "N"):
        for k in range(18):
            dep, com = pairs[k % len(pairs)]
            ifp = IFPS.get((dep, com), [None])[0] if k % 3 else None
            out.append(request(no, kind, "M", dep, com, ifp))
            no += 1
            if k % 4 == 0:  # 같은 코뮌 연속 요청: 앞 건의 세율을 다시 쓰는 경로
                out.append(request(no, kind, "M", dep, com, ifp))
                no += 1
        # 오류·경계 경로
        cases = [
            dict(year="2005"),                                # 라우터에 없는 연도 → 계산 모듈을 부르지 않음
            dict(year="2009"),                                # EFITA?8 로 가지만 2018 이 아님 → CR 12 RC 2
            dict(bad={"CCOBNB": "9"}),                         # 구분 코드 오류 → RC 1
            dict(bad={"MBACOM": "12AB45678 "}),               # 과세표준 숫자 아님 → RC 11
            dict(dep="750", com="104"),                       # 세율 미확정 코뮌 → CR 12 RC 10 (IFP 있음)
            dict(dep="750", com="999"),                       # 코뮌 없음 → CR 21
            dict(dep="999", com="101"),                       # 부서 없음 → CR 20
            dict(dep="750", com="101", ifp=("751", "999")),   # IFP 없음 → CR 23
        ]
        if kind == "B":
            cases.append(dict(bad={"GTAUOM": "ZZ"}))          # 쓰레기 수거 구역 코드 오류 → RC 5
        for c in cases:
            dep = c.get("dep", "750")
            com = c.get("com", "102")
            ifp = c.get("ifp", ("751", "002") if (dep, com) == ("750", "102") else (("751", "003") if com == "104" else None))
            if com == "104":
                ifp = ("751", "003")
            out.append(request(no, kind, "M", dep, com, ifp, year=c.get("year", "2018"), bad=c.get("bad")))
            no += 1
        # 세율 DB 경로(FMSTAU2): 이 저장소에 없는 모듈 → CALL ON EXCEPTION → CR 24
        out.append(request(no, kind, " ", "691", "266", ("692", "011")))
        no += 1
    return out


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    t = taudis()
    (OUT / "taudis.txt").write_bytes(("\n".join(t) + "\n").encode("latin-1"))
    r = requests()
    (OUT / "tfreq.txt").write_bytes(("\n".join(x.rstrip() for x in r) + "\n").encode("latin-1"))
    print(f"taudis.txt {len(t)} records, tfreq.txt {len(r)} requests -> {OUT}")


if __name__ == "__main__":
    main()
