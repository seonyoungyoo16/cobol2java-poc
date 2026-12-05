"""은행 통제 화면 설계안용 데이터: 실행 중인 콘솔 API에서 실제 프로그램·해시·검증 결과를 읽어 data.js로 쓴다."""
import hashlib, json, sys, urllib.request

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8790"
get = lambda p: json.load(urllib.request.urlopen(BASE + p))
sha = lambda s: hashlib.sha256(s.encode("utf-8")).hexdigest()

ov = get("/api/overview")
runs = get("/api/runs")
progs = []
for p in ov["programs"]:
    d = get("/api/programs/" + p["id"])
    cobol = "\n".join(d["cobol"]) if isinstance(d["cobol"], list) else d["cobol"]
    java = d.get("java")
    java = ("\n".join(java) if isinstance(java, list) else java) if java else None
    progs.append({
        "id": p["id"], "file": p["file"], "lines": p["lines"], "statements": p["statements"],
        "blockers": p["blockers"], "status": p["status"], "javaClass": d.get("javaClass"),
        "cobolSha": sha(cobol), "javaSha": sha(java) if java else None,
        "javaLines": java.count("\n") + 1 if java else 0,
        "copybooks": [c if isinstance(c, str) else c.get("name") for c in d.get("copybooks", [])],
    })
detail = {}
for r in runs:
    x = get(f"/api/runs/{r['program']}/{r['dataset']}")
    arts = [{"name": a["file"], "bytes": a["cobolBytes"], "records": a["records"], "sha": a["cobolSha256"],
             "javaSha": a["javaSha256"], "same": a["same"]} for a in x["artifactDetails"]]
    detail[f"{r['program']}/{r['dataset']}"] = {"artifacts": arts, "inputDir": x.get("inputDir"), "missing": x.get("missing")}
src = get("/api/programs/CBTRN01C")
cob = src["cobol"] if isinstance(src["cobol"], list) else src["cobol"].split("\n")
import os
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "../../../.."))
rv = json.load(open(os.path.join(ROOT, "out/assist/CBTRN01C/review.json"), encoding="utf-8"))
cut = rv["text"].find("- **3.")
review = {k: rv[k] for k in ("model", "modelLabel", "createdAt", "seconds", "inputTokens", "outputTokens")}
review["text"] = rv["text"][:cut].rstrip()
def size(path):
    return os.path.getsize(os.path.join(ROOT, path)) if os.path.exists(os.path.join(ROOT, path)) else 0
send = [{"name": "CBTRN01C.cbl", "bytes": size("vendor/carddemo/app/cbl/CBTRN01C.cbl")}]
send += [{"name": c + ".cpy", "bytes": size(f"vendor/carddemo/app/cpy/{c}.cpy")} for c in src["copybooks"]]
jsrc = "\n".join(src["java"]) if isinstance(src["java"], list) else src["java"]
send += [{"name": "Cbtrn01c.java", "bytes": len(jsrc.encode("utf-8"))}]
out = {"review": review, "sendFiles": send, "project": ov["project"], "totals": ov["totals"], "programs": progs, "runs": runs, "runDetail": detail,
       "snippet": {"from": 164, "lines": cob[163:206]}}
open("data.js", "w", encoding="utf-8").write("window.SEED = " + json.dumps(out, ensure_ascii=False, indent=1) + ";\n")
print(len(progs), "programs", len(runs), "runs")
