"""SIGNON 샘플 데이터: 사용자 보안 파일(usrsec.txt)과 검증용 요청 데이터셋(datasets/<이름>/signreq.txt).

비밀번호 해시는 AUTHSVC 8000-HASH-PASSWORD 와 같은 계산이다 (솔트 + 32회 반복, 9999999967 로 나눈 나머지).
암호학적 해시가 아니다: 원본 COBOL(GnuCOBOL 3.1.2)에 해시 함수가 없어 산술로 만든 것이고,
변환 검증 대상으로서의 의미만 있다. 실제 메인프레임은 RACF·ICSF 같은 외부 보안 제품에 맡긴다.

사용법: python samples/signon/tools/make_data.py
"""
from datetime import date, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CHARSET = ("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrs"
           "tuvwxyz0123456789!#$%&()*+,-./:;<=>?@[]^_{|}~")
assert len(CHARSET) == 90
TODAY = date(2026, 12, 7)  # 검증 데이터의 기준일 (요청마다 날짜를 직접 준다)


def pw_hash(pw: str, salt: int) -> int:
    pw = pw[:16].ljust(16)
    n = len(pw.rstrip(" "))
    h = salt + 1000003
    for r in range(1, 33):
        for i in range(1, n + 1):
            k = CHARSET.find(pw[i - 1]) + 1
            h = (h * 131 + k * 7919 + i + r) % 9999999967
    return h


def ymd(d: date) -> str:
    return d.strftime("%Y%m%d")


# (ID, 이름, 유형, 상태, 솔트, 비밀번호, 변경일까지 지난 날, 실패 횟수, 마지막 로그인)
USERS = [
    ("ADMIN01", "운영관리자", "A", "A", 4711, "Adm!n2026#", 12, 0, "20261204183000"),
    ("USER0001", "김서연", "U", "A", 1203, "Seoyeon#1203", 30, 0, "20261205091522"),
    ("USER0002", "박지훈", "U", "A", 2207, "Jihoon$0715", 100, 0, "20260828174410"),
    ("USER0003", "이하린", "U", "L", 3301, "Harin&0303", 20, 5, "20261120080102"),
    ("USER0004", "최도윤", "U", "D", 4402, "Doyun*0404", 40, 0, "20261001120000"),
    ("USER0005", "정민서", "U", "A", 5503, "Minseo@0505", 10, 3, "20261202140500"),
    ("USER0006", "강예준", "U", "A", 6604, "Yejun%0606", 85, 0, "20261206101010"),
]
PASSWORDS = {u[0]: u[5] for u in USERS}


def usrsec_record(u) -> bytes:
    uid, name, typ, status, salt, pw, age, fails, last = u
    name_b = name.encode("utf-8")
    assert len(name_b) <= 25
    rec = (uid.ljust(8).encode() + name_b + b" " * (25 - len(name_b)) + typ.encode() + status.encode()
           + f"{salt:04d}".encode() + f"{pw_hash(pw, salt):010d}".encode() + ymd(TODAY - timedelta(days=age)).encode()
           + str(fails).encode() + last.encode() + b" " * 8)
    assert len(rec) == 80, len(rec)
    return rec


def req(func, user, pw="", new="", target="", when="20261207090000"):
    line = f"{func:1} {user:8} {pw:16} {new:16} {target:8} {when[:8]} {when[8:]}"
    assert len(line) == 69, line
    return line


def datasets():
    p = PASSWORDS
    basic = [
        req("L", "ADMIN01", p["ADMIN01"], when="20261207083000"),
        req("L", "USER0001", p["USER0001"], when="20261207090000"),
        req("L", "user0001", p["USER0001"], when="20261207090100"),        # 아이디 소문자
        req("L", "USER0001", "seoyeon#1203", when="20261207090200"),       # 대소문자 다른 비밀번호
        req("L", "USER0001", p["USER0001"], when="20261207090300"),        # 성공하면 실패 횟수 0
        req("L", "NOBODY", "Whatever#1", when="20261207090400"),           # 없는 사용자
        req("L", "", "", when="20261207090500"),                           # 빈 입력
        req("L", "USER0004", p["USER0004"], when="20261207090600"),        # 사용 중지
        req("L", "USER0003", p["USER0003"], when="20261207090700"),        # 잠김
        req("L", "USER0006", p["USER0006"], when="20261207090800"),        # 만료 5일 전
        req("L", "USER0002", p["USER0002"], when="20261207091000"),        # 만료 -> 변경 요구
        req("C", "USER0002", p["USER0002"], "short1!", when="20261207091100"),       # 짧음
        req("C", "USER0002", p["USER0002"], "LongPassword", when="20261207091200"),  # 숫자·기호 없음
        req("C", "USER0002", p["USER0002"], "Has Space#12", when="20261207091300"),  # 공백
        req("C", "USER0002", p["USER0002"], "Grave`mark12", when="20261207091400"), # 허용 안 되는 문자(`)
        req("C", "USER0002", p["USER0002"], p["USER0002"], when="20261207091500"),   # 현재와 같음
        req("C", "USER0002", "Wrong#0000", "Jihoon$2026", when="20261207091600"),     # 현재 비밀번호 틀림
        req("C", "USER0002", p["USER0002"], "Jihoon$2026", when="20261207091700"),   # 변경
        req("L", "USER0002", p["USER0002"], when="20261207091800"),                  # 옛 비밀번호
        req("L", "USER0002", "Jihoon$2026", when="20261207091900"),                  # 새 비밀번호
        req("X", "USER0001", p["USER0001"], when="20261207092000"),                  # 잘못된 기능
    ]
    lockout = [
        req("L", "USER0005", "Wrong#0001", when="20261207100000"),         # 4회째 실패 (남은 1)
        req("L", "USER0005", "Wrong#0002", when="20261207100100"),         # 5회째 -> 잠금
        req("L", "USER0005", p["USER0005"], when="20261207100200"),        # 맞아도 잠김
        req("U", "USER0001", p["USER0001"], target="USER0005", when="20261207100300"),  # 관리자 아님
        req("U", "ADMIN01", "Wrong#Admin1", target="USER0005", when="20261207100400"),  # 관리자 비밀번호 틀림
        req("U", "ADMIN01", p["ADMIN01"], target="NOBODY", when="20261207100500"),      # 대상 없음
        req("U", "ADMIN01", p["ADMIN01"], target="USER0004", when="20261207100600"),    # 대상 사용 중지
        req("U", "admin01", p["ADMIN01"], target="user0005", when="20261207100700"),    # 해제
        req("L", "USER0005", p["USER0005"], when="20261207100800"),        # 다시 로그인
        req("U", "ADMIN01", p["ADMIN01"], target="USER0003", when="20261207100900"),    # 이하린 해제
        req("L", "USER0003", p["USER0003"], when="20261207101000"),
    ]
    return {"basic": basic, "lockout": lockout, "empty": []}


def main():
    data = ROOT / "data" / "ASCII"
    data.mkdir(parents=True, exist_ok=True)
    (data / "usrsec.txt").write_bytes(b"\n".join(usrsec_record(u) for u in USERS) + b"\n")
    for name, lines in datasets().items():
        d = ROOT / "datasets" / name
        d.mkdir(parents=True, exist_ok=True)
        (d / "signreq.txt").write_text("".join(l + "\n" for l in lines), encoding="ascii")
        print(f"{name}: {len(lines)} requests")
    # 초기 계정 (화면의 로그인 칸 기본값, 통합 테스트). 실제 사용자 계정이 아니다.
    props = ["# generated by samples/signon/tools/make_data.py (sample accounts)", "prefill=ADMIN01"]
    props += [f"{u[0]}={u[5]}" for u in USERS]
    (ROOT / "data" / "seed-accounts.properties").write_text("".join(p + "\n" for p in props), encoding="ascii")
    print(f"usrsec: {len(USERS)} users")


if __name__ == "__main__":
    main()
