package c2j.console;

import c2j.console.Governance.Denied;
import c2j.console.Governance.Session;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 확정된 프로그램의 증적 보고서(JSON → 화면)와 증적 패키지(ZIP). */
final class Evidence {
    private final Governance gov;
    private final Approvals approvals;

    Evidence(Governance gov, Approvals approvals) {
        this.gov = gov;
        this.approvals = approvals;
    }

    record Pack(String docNo, Map<String, Object> report, Map<String, String> files) {
    }

    @SuppressWarnings("unchecked")
    private Pack build(Session s, String id) throws IOException {
        Map<String, Object> d = approvals.detail(s, id);
        if (!"approved".equals(d.get("state"))) {
            throw new Denied(409, "이관 승인이 끝난 버전만 증적 보고서를 만들 수 있습니다.");
        }
        List<Map<String, Object>> hist = (List<Map<String, Object>>) d.get("history");
        int from = 0;
        for (int i = 0; i < hist.size(); i++) {
            if ("request".equals(hist.get(i).get("action"))) {
                from = i;
            }
        }
        List<Map<String, Object>> sign = hist.subList(from, hist.size());
        Map<String, Object> approve = sign.get(sign.size() - 1);
        String docNo = "EVD-" + ((String) approve.get("at")).substring(0, 10).replace("-", "") + "-" + id;
        List<Map<String, Object>> runs = ((List<Map<String, Object>>) d.get("runs")).stream()
                .filter(r -> Boolean.TRUE.equals(r.get("current"))).toList();
        List<Map<String, Object>> excerpt = gov.audit.all().stream()
                .filter(r -> id.equals(r.get("target")) || ((String) r.get("target")).startsWith(id + "/")).toList();
        Map<String, Object> target = new LinkedHashMap<>((Map<String, Object>) d.get("current"));
        target.put("program", id);
        target.put("converter", d.get("converter"));
        target.put("runtime", d.get("runtime"));
        target.put("baseline", d.get("baseline"));

        Map<String, String> files = new LinkedHashMap<>();
        files.put("target.json", Json.write(target));
        files.put("approvals.json", Json.write(Map.of("program", id, "state", d.get("state"), "history", sign)));
        files.put("runs.json", Json.write(runs));
        StringBuilder jl = new StringBuilder();
        excerpt.forEach(r -> jl.append(Json.write(r)).append('\n'));
        files.put("audit-excerpt.jsonl", jl.toString());
        // 판정에 쓰인 승인된 비교 예외·마스킹 규칙 (엄격 판정과 따로, 왜 이 차이를 받아들였는지)
        List<Map<String, Object>> rules = runs.isEmpty() ? List.of()
                : (List<Map<String, Object>>) approvals.ws.run((String) runs.get(0).get("program"), (String) runs.get(0).get("dataset")).get("rules");
        files.put("compare-rules.json", Json.write(rules));
        // 실행마다 증거 스냅샷(원본·카피북·데이터셋·입력·생성 Java·런타임 해시와 봉인)을 그대로 넣는다
        List<Map<String, Object>> seals = new ArrayList<>();
        for (Map<String, Object> r : runs) {
            String prog = (String) r.get("program");
            String ds = (String) r.get("dataset");
            String ev = approvals.ws.evidenceText(prog, ds);
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("run", prog + "/" + ds);
            if (ev != null) {
                files.put("evidence/" + prog + "-" + ds + ".json", ev);
                Map<String, Object> m = (Map<String, Object>) Json.parse(ev);
                x.put("seal", m.get("seal"));
                x.put("createdAt", m.get("createdAt"));
            }
            x.put("state", r.get("evidence"));
            seals.add(x);
        }

        Map<String, Object> rep = new LinkedHashMap<>();
        rep.put("docNo", docNo);
        rep.put("issuedAt", gov.audit.now());
        rep.put("issuedBy", gov.nameOf(s.userId));
        rep.put("target", target);
        rep.put("runs", runs);
        rep.put("signatures", sign);
        rep.put("audit", excerpt);
        rep.put("evidence", seals);
        rep.put("rules", rules);
        Map<String, Object> shas = new LinkedHashMap<>();
        files.forEach((k, v) -> shas.put(k, AuditLog.sha256(v)));
        rep.put("files", shas);
        files.put("evidence.html", html(rep));
        return new Pack(docNo, rep, files);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> report(Session s, String id) throws IOException {
        Pack p = build(s, id);
        gov.record(s, "REPORT_VIEWED", id, Map.of("docNo", p.docNo()));
        Map<String, Object> out = new LinkedHashMap<>(p.report());
        List<Map<String, Object>> exports = new ArrayList<>();
        for (Map<String, Object> r : gov.audit.all()) {
            if ("EVIDENCE_EXPORTED".equals(r.get("action")) && id.equals(r.get("target"))) {
                Map<String, Object> x = new LinkedHashMap<>(r);
                x.put("actorName", gov.nameOf((String) r.get("actor")));
                exports.add(0, x);
            }
        }
        out.put("exports", exports);
        List<Map<String, Object>> named = new ArrayList<>();
        for (Map<String, Object> r : p.report().get("audit") instanceof List<?> l ? (List<Map<String, Object>>) l : List.<Map<String, Object>>of()) {
            Map<String, Object> x = new LinkedHashMap<>(r);
            x.put("actorName", gov.nameOf((String) r.get("actor")));
            named.add(x);
        }
        out.put("audit", named);
        return out;
    }

    record Zip(String name, byte[] bytes) {
    }

    Zip zip(Session s, String id) throws IOException {
        Pack p = build(s, id);
        Map<String, String> files = new LinkedHashMap<>(p.files());
        StringBuilder man = new StringBuilder();
        files.forEach((k, v) -> man.append(AuditLog.sha256(v)).append("  ").append(k).append('\n'));
        files.put("manifest.sha256", man.toString());
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> e : files.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        byte[] b = bo.toByteArray();
        String name = p.docNo() + ".zip";
        gov.record(s, "EVIDENCE_EXPORTED", id, Map.of("file", name, "sha256", AuditLog.sha256(b), "bytes", (long) b.length));
        return new Zip(name, b);
    }

    private static String e(Object o) {
        return String.valueOf(o == null ? "" : o).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    @SuppressWarnings("unchecked")
    private String html(Map<String, Object> rep) {
        Map<String, Object> t = (Map<String, Object>) rep.get("target");
        StringBuilder sb = new StringBuilder();
        sb.append("<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\"><title>").append(e(rep.get("docNo")))
                .append("</title><style>body{font:13px/1.6 'Malgun Gothic',sans-serif;max-width:960px;margin:24px auto;padding:0 24px}")
                .append("table{border-collapse:collapse;width:100%;margin:8px 0 16px}th,td{border:1px solid #ccc;padding:4px 8px;text-align:left;vertical-align:top}")
                .append("code{font:11px Consolas,monospace;word-break:break-all}h1{font-size:20px}h2{font-size:15px;color:#0f2a5c}</style></head><body>");
        sb.append("<p>COBOL 전환 동등성 증적 보고서</p><h1>").append(e(t.get("program"))).append(" 이관 승인 증적</h1>");
        sb.append("<p>문서 번호 ").append(e(rep.get("docNo"))).append(" · 발행 ").append(e(rep.get("issuedAt"))).append(" · ").append(e(rep.get("issuedBy"))).append("</p>");
        sb.append("<h2>1. 승인 대상</h2><table>");
        sb.append("<tr><th>원본 COBOL</th><td>").append(e(t.get("cobolFile"))).append("<br><code>").append(e(t.get("cobolSha"))).append("</code></td></tr>");
        sb.append("<tr><th>변환 Java</th><td>").append(e(t.get("javaFile"))).append("<br><code>").append(e(t.get("javaSha"))).append("</code></td></tr>");
        sb.append("<tr><th>변환 엔진</th><td>").append(e(t.get("converter"))).append(" · 런타임 ").append(e(t.get("runtime"))).append("</td></tr>");
        sb.append("<tr><th>원본 실행 환경</th><td>").append(e(t.get("baseline"))).append("</td></tr></table>");
        sb.append("<h2>2. 동등성 검증 결과</h2><table><tr><th>데이터셋</th><th>산출물</th><th>레코드</th><th>바이트</th><th>SHA-256 (원본 = 변환본)</th><th>판정</th></tr>");
        for (Map<String, Object> r : (List<Map<String, Object>>) rep.get("runs")) {
            for (Map<String, Object> a : (List<Map<String, Object>>) r.get("artifactDetails")) {
                boolean same = Boolean.TRUE.equals(a.get("same")) && String.valueOf(a.get("cobolSha256")).equals(a.get("javaSha256"));
                sb.append("<tr><td>").append(e(r.get("dataset"))).append("</td><td>").append(e(a.get("file"))).append("</td><td>").append(e(a.get("records")))
                        .append("</td><td>").append(e(a.get("cobolBytes"))).append("</td><td><code>").append(e(a.get("cobolSha256"))).append("</code></td><td>")
                        .append(same ? "같음" : a.get("intended") instanceof Map<?, ?> i
                                ? "의도한 차이 (규칙 " + e(i.get("rule")) + " " + e(i.get("title")) + ", " + e(i.get("lines")) + "줄)" : "다름").append("</td></tr>");
            }
        }
        sb.append("</table><p>실행별 증거 스냅샷(원본·카피북·데이터셋·런타임 해시)과 봉인:</p><table><tr><th>실행</th><th>스냅샷 시각</th><th>봉인 SHA-256</th><th>상태</th></tr>");
        for (Map<String, Object> x : (List<Map<String, Object>>) rep.get("evidence")) {
            sb.append("<tr><td>").append(e(x.get("run"))).append("</td><td>").append(e(x.get("createdAt"))).append("</td><td><code>")
                    .append(e(x.get("seal") == null ? "스냅샷 없음" : x.get("seal"))).append("</code></td><td>")
                    .append(e("fresh".equals(x.get("state")) ? "유효" : x.get("seal") == null ? "—" : x.get("state"))).append("</td></tr>");
        }
        sb.append("</table><p>승인된 비교 예외·마스킹 규칙:</p><table><tr><th>규칙</th><th>산출물·필드</th><th>종류</th><th>사유</th><th>승인</th></tr>");
        List<Map<String, Object>> rl = (List<Map<String, Object>>) rep.get("rules");
        if (rl.isEmpty()) {
            sb.append("<tr><td colspan=\"5\">없음 — 모든 판정은 바이트 비교 그대로입니다</td></tr>");
        }
        for (Map<String, Object> r : rl) {
            sb.append("<tr><td>").append(e(r.get("id"))).append("</td><td>").append(e(r.get("file"))).append(" · ").append(e(r.get("field")))
                    .append("</td><td>").append(e(r.get("type"))).append(e("".equals(r.get("value")) ? "" : " " + r.get("value"))).append("</td><td>")
                    .append(e(r.get("reason"))).append("</td><td>").append(e(gov.nameOf((String) r.get("decidedBy")))).append(" · ").append(e(r.get("decidedAt")))
                    .append("</td></tr>");
        }
        sb.append("</table><h2>3. 승인 이력</h2><table><tr><th>단계</th><th>처리자</th><th>일시</th><th>의견</th></tr>");
        Map<String, String> step = Map.of("request", "승인 요청", "review", "검토", "approve", "이관 승인", "reject", "반려");
        for (Map<String, Object> h : (List<Map<String, Object>>) rep.get("signatures")) {
            sb.append("<tr><td>").append(e(step.getOrDefault((String) h.get("action"), (String) h.get("action")))).append("</td><td>").append(e(h.get("actorName")))
                    .append("</td><td>").append(e(h.get("at"))).append("</td><td>").append(e(h.get("comment"))).append("</td></tr>");
        }
        sb.append("</table><p>요청자·검토자·승인자는 서로 다른 사용자이며, 각 처리 때 비밀번호로 본인을 다시 확인했습니다.</p>");
        sb.append("<h2>4. 감사 기록 발췌</h2><table><tr><th>번호</th><th>일시</th><th>사용자</th><th>행위</th><th>기록 해시</th></tr>");
        for (Map<String, Object> r : (List<Map<String, Object>>) rep.get("audit")) {
            sb.append("<tr><td>").append(e(r.get("seq"))).append("</td><td>").append(e(r.get("at"))).append("</td><td>").append(e(gov.nameOf((String) r.get("actor"))))
                    .append("</td><td>").append(e(r.get("action"))).append("</td><td><code>").append(e(r.get("hash"))).append("</code></td></tr>");
        }
        sb.append("</table><h2>5. 패키지 파일</h2><table><tr><th>파일</th><th>SHA-256</th></tr>");
        ((Map<String, Object>) rep.get("files")).forEach((k, v) -> sb.append("<tr><td>").append(e(k)).append("</td><td><code>").append(e(v)).append("</code></td></tr>"));
        sb.append("</table><p>manifest.sha256 로 각 파일을 sha256sum -c 로 검증할 수 있습니다.</p></body></html>\n");
        return sb.toString();
    }
}
