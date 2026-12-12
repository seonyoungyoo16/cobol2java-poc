"""INTCALC 입력 데이터 생성기: 메인프레임 EBCDIC(IBM037) 원장 추출본과, 같은 내용의 ASCII 기대본을 따로 만든다.

ASCII 기대본은 Java 변환 도구(c2j.rt.tools.CodePage)와 독립된 구현이다:
  - 문자 항목: Python 표준 코덱 cp037 로 EBCDIC, latin-1 로 ASCII
  - 존드 항목: 니블 계산으로 직접 (EBCDIC 존 F/C/D, ASCII 는 GnuCOBOL -fsign=EBCDIC 오버펀치 문자)
  - COMP-3: 니블 계산으로 직접, 두 파일에 같은 바이트

한국어 원장(korean, IBM933 혼합 DBCS)은 Python 에 cp933 코덱이 없어 glibc iconv 로 EBCDIC 을 만든다 (컨테이너에서 실행):
  docker run --rm -v "<저장소>:/proj" -w /proj c2j-gnucobol:3 python3 samples/bankint/tools/make_data.py korean
  문자 항목: EBCDIC = iconv UTF-8 → IBM933 (SO/SI 포함) 뒤를 0x40, ASCII = cp949 뒤를 공백으로 채움

사용법: python samples/bankint/tools/make_data.py [데이터셋 ...]  (samples/bankint/datasets/<이름>/ 에 씀)
  acctmast.ebc        EBCDIC 원장 (68바이트 고정 길이, 줄바꿈 없음)
  acctmast.expected   같은 레코드의 ASCII 기대본 (CodePage to-ascii 결과와 바이트 비교)
"""
import random
import subprocess
import sys
from decimal import Decimal
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1] / "datasets"
POS = "{ABCDEFGHI"
NEG = "}JKLMNOPQR"


def packed(value, digits, scale, sign_nibble=None):
    """COMP-3: (digits+1)/2 바이트 올림, 마지막 니블이 부호 (C 양수, D 음수, 지정하면 그 값)."""
    unscaled = int((Decimal(value) * (10 ** scale)).to_integral_value())
    neg = unscaled < 0
    s = str(abs(unscaled)).rjust(digits, "0")
    if len(s) > digits:
        raise ValueError(f"{value} does not fit {digits} digits")
    nib = sign_nibble if sign_nibble is not None else (0xD if neg else 0xC)
    if len(s) % 2 == 0:
        s = "0" + s
    nibbles = [int(c) for c in s] + [nib]
    return bytes(nibbles[i] << 4 | nibbles[i + 1] for i in range(0, len(nibbles), 2))


def zoned(value, digits, scale, signed):
    """존드 십진 → (EBCDIC 바이트, ASCII 바이트)."""
    unscaled = int((Decimal(value) * (10 ** scale)).to_integral_value())
    neg = unscaled < 0
    s = str(abs(unscaled)).rjust(digits, "0")
    if len(s) > digits:
        raise ValueError(f"{value} does not fit {digits} digits")
    ebc = bytearray(0xF0 | int(c) for c in s)
    asc = bytearray(s.encode("ascii"))
    if signed:
        last = int(s[-1])
        ebc[-1] = (0xD0 if neg else 0xC0) | last
        asc[-1] = ord((NEG if neg else POS)[last])
    return bytes(ebc), bytes(asc)


CODEPAGE = "cp037"


def text(s, n):
    if CODEPAGE == "ibm933":
        ebc = subprocess.run(["iconv", "-f", "UTF-8", "-t", "IBM933"], input=s.encode("utf-8"),
                             capture_output=True, check=True).stdout
        asc = s.encode("cp949")
        if len(ebc) > n or len(asc) > n:
            raise ValueError(f"{s!r} does not fit {n} bytes (IBM933 {len(ebc)}, CP949 {len(asc)})")
        return ebc.ljust(n, b"\x40"), asc.ljust(n, b" ")
    s = s.ljust(n)[:n]
    return s.encode("cp037"), s.encode("latin-1")


def record(acct, name, product, balance, rate, days, fee, status=" ", rate_sign=None):
    parts = [
        text(acct, 12),
        text(name, 20),
        text(product, 2),
        (packed(balance, 15, 2),) * 2,
        (packed(rate, 9, 6, rate_sign),) * 2,
        zoned(days, 3, 0, False),
        zoned(fee, 7, 2, True),
        text(status, 1),
        text("", 10),
    ]
    ebc = b"".join(p[0] for p in parts)
    asc = b"".join(p[1] for p in parts)
    assert len(ebc) == len(asc) == 68, len(ebc)
    return ebc, asc


def boundary_records():
    """반올림·넘침·0일 경계. 365일·연 1% 면 이자 = 잔액/100 이라 0.5원 경계를 직접 만든다."""
    r = []
    add = lambda *a, **k: r.append(record(*a, **k))
    add("110000000001", "KIM MINSU", "SV", "1234.50", "1.000000", 365, "0")       # 12.345 → 12.35 / 12.34
    add("110000000002", "LEE JIYOUNG", "SV", "1235.50", "1.000000", 365, "0")     # 12.355 → 12.36 / 12.36
    add("110000000003", "PARK SEOYEON", "LN", "-1234.50", "1.000000", 365, "0")   # 음수 0.5 경계
    add("110000000004", "CHOI HYUNWOO", "LN", "-1235.50", "1.000000", 365, "1.50")
    add("110000000005", "JUNG HAEUN", "SV", "0.50", "1.000000", 365, "0")         # 0.005 → 0.01 / 0.00
    add("110000000006", "KANG DOYUN", "SV", "-0.50", "1.000000", 365, "0")
    add("110000000007", "YOON SUA", "SV", "1000000.00", "2.500000", 0, "0")       # 경과일수 0 → Z
    add("110000000008", "JANG MINJUN", "TD", "99999999.99", "3.400000", 365, "0")   # 우대 기준 직전
    add("110000000009", "LIM SEOJUN", "TD", "100000000.00", "3.400000", 365, "0")   # 우대 기준
    add("110000000010", "HAN JIWOO", "TD", "9999999999999.99", "9.999999", 999, "0")  # S 한도·B 잔액 넘침
    add("110000000011", "OH YEJUN", "SV", "9999999999990.00", "0.100000", 365, "-99999.99")  # B 잔액 넘침
    add("110000000012", "SEO HAYOON", "SV", "5000.00", "1.500000", 30, "-500.00")  # 수수료 환급(음수)
    add("110000000013", "SHIN EUNWOO", "SV", "777777.77", "0.000001", 1, "0")       # 아주 작은 이자
    add("110000000014", "KWON JIAN", "SV", "123456.78", "2.000000", 180, "0", rate_sign=0xF)  # 부호 없는(F) 팩드
    add("110000000015", "O'NEIL & CO. |CAF¢|", "SV", "100.00", "0.000000", 365, "0")  # IBM037 특수 문자
    add("110000000016", "HWANG ¬ BANG !", "LN", "-50000000.00", "5.250000", 31, "12000.00", status="D")
    return r


def random_records(seed, n):
    rnd = random.Random(seed)
    names = ["KIM", "LEE", "PARK", "CHOI", "JUNG", "KANG", "CHO", "YOON", "JANG", "LIM"]
    out = []
    for i in range(n):
        product = rnd.choice(["SV", "SV", "TD", "LN"])
        bal = Decimal(rnd.randint(0, 50_000_000_000)) / 100
        if product == "TD":
            bal = Decimal(rnd.randint(1_000_000_000, 30_000_000_000)) / 100
        if product == "LN":
            bal = -bal
        rate = Decimal(rnd.randint(0, 9_999_999)) / 1_000_000
        days = rnd.choice([1, 7, 30, 31, 90, 91, 180, 181, 365, 366])
        fee = Decimal(rnd.choice([0, 0, 0, 500, 1000, -300, 2500])) + Decimal(rnd.randint(0, 99)) / 100
        name = f"{rnd.choice(names)} {rnd.choice(names)}{i:03d}"
        out.append(record(f"2200{i:08d}", name, product, bal, rate, days, fee))
    return out


def korean_records():
    """한글·영문 섞인 이름, KS X 1001 기호(가운뎃점·물결), 한자, 전각 공백. 금액 규칙은 boundary 와 같은 경계."""
    r = []
    add = lambda *a, **k: r.append(record(*a, **k))
    add("330000000001", "김민수", "SV", "1234.50", "1.000000", 365, "0")
    add("330000000002", "이지영 LEE", "SV", "1235.50", "1.000000", 365, "0")
    add("330000000003", "(주)한빛·상사", "LN", "-1234.50", "1.000000", 365, "1.50")
    add("330000000004", "박서연～최", "TD", "100000000.00", "3.400000", 365, "0")
    add("330000000005", "金哲洙", "SV", "123456.78", "2.000000", 180, "0", rate_sign=0xF)
    add("330000000006", "정　하은", "SV", "5000.00", "1.500000", 30, "-500.00")   # 전각 공백 U+3000
    add("330000000007", "KANG 강도윤", "SV", "1000000.00", "2.500000", 0, "0")
    add("330000000008", "윤수아", "LN", "-50000000.00", "5.250000", 31, "12000.00", status="D")
    add("330000000009", "누리상사 본점", "SV", "9999999999990.00", "0.100000", 365, "-99999.99")
    add("330000000010", "ABC", "SV", "0.50", "1.000000", 365, "0")
    return r


def write(name, recs):
    d = ROOT / name
    d.mkdir(parents=True, exist_ok=True)
    (d / "acctmast.ebc").write_bytes(b"".join(e for e, _ in recs))
    (d / "acctmast.expected").write_bytes(b"".join(a for _, a in recs))
    print(f"{d}: {len(recs)} records")


if __name__ == "__main__":
    want = sys.argv[1:] or ["boundary", "random", "empty"]
    if "boundary" in want:
        write("boundary", boundary_records())
    if "random" in want:
        write("random", random_records(20261212, 60))
    if "empty" in want:
        write("empty", [])
    if "korean" in want:
        CODEPAGE = "ibm933"
        write("korean", korean_records())
        (ROOT / "korean" / "codepage").write_text("IBM933 MS949\n")
