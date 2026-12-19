package c2j.conv;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 파싱 결과 전체. */
public final class CobolProgramModel {
    public String programId;
    public String sourceFile;
    public int sourceLines;
    public final Set<String> copybooks = new LinkedHashSet<>();
    public final Map<String, FileDef> files = new LinkedHashMap<>();
    /** 01/77 루트 항목 (섹션 순서). */
    public final List<DataItem> roots = new ArrayList<>();
    public final List<String> using = new ArrayList<>();
    /** PROCEDURE DIVISION 첫 문단 앞 문장들. */
    public final List<Ast.Stmt> mainBody = new ArrayList<>();
    public final List<Ast.Paragraph> paragraphs = new ArrayList<>();
    public final List<String> sections = new ArrayList<>();
    /** 변환을 막는 문제 (미지원 구문 등). 위치 포함 문장. */
    public final List<Diagnostic> diagnostics = new ArrayList<>();
    public final Map<String, Integer> verbCounts = new LinkedHashMap<>();
    public final Set<String> calls = new LinkedHashSet<>();
    public boolean hasExecSql;
    /** GO TO 가 있으면 문단 번호로 실행하는 틀로 생성한다. */
    public boolean usesGoTo;
    public boolean hasExecCics;
    /** 변환 시점 컴파일 옵션 (docs/spec/compile-options.md). */
    public CompileOptions options = CompileOptions.DEFAULT;
    /** 소스의 PROGRAM COLLATING SEQUENCE 가 EBCDIC 알파벳을 가리킨다. */
    public boolean collateEbcdic;
    /** SPECIAL-NAMES 의 기능 이름 → 니모닉 이름 (예: TOP-OF-PAGE → C01). WRITE … ADVANCING 니모닉에 쓴다. */
    public final Map<String, String> mnemonics = new LinkedHashMap<>();

    public record Diagnostic(String where, String feature, String message) {
    }

    public static final class FileDef {
        public final String name;
        public String assign;
        public String organization = "SEQUENTIAL";
        public String access = "SEQUENTIAL";
        public String recordKey;
        public final List<String> alternateKeys = new ArrayList<>();
        public final List<Boolean> alternateDuplicates = new ArrayList<>();
        public String status;
        public final List<DataItem> records = new ArrayList<>();
        public int recordLength;
        /** RECORD IS VARYING IN SIZE FROM min TO max DEPENDING ON 항목 (가변 길이 순차 파일). */
        public boolean varying;
        public int minLength;
        public int maxLength;
        public String dependingOn;
        public Token at;
        /** FD ... EXTERNAL: 파일 연결과 레코드 영역을 실행 단위가 나눠 쓴다 (RT-41). */
        public boolean external;
        /** SELECT OPTIONAL: 없는 파일을 열면 05. */
        public boolean optional;

        /**
         * 레코드 최소 길이 (GnuCOBOL 3.1.2 실측): RECORD CONTAINS·VARYING 의 최소와 가장 짧은 01 중 작은 값.
         * 최소가 없으면 가장 짧은 01. 01 이 절의 범위를 벗어나면 cobc 도 경고하고 범위를 넓힌다.
         */
        public int recordMin() {
            int shortest = records.stream().mapToInt(r -> r.length).min().orElse(recordLength);
            return minLength > 0 ? Math.min(minLength, shortest) : shortest;
        }

        /** 레코드 최대 길이: RECORD CONTAINS·VARYING 의 최대와 가장 긴 01 중 큰 값. */
        public int recordMax() {
            return Math.max(maxLength, recordLength);
        }

        /** 레코드 길이가 여럿인가: GnuCOBOL 은 최소와 최대가 다르면 가변 길이 형식으로 쓴다. */
        public boolean variableRecords() {
            return varying || recordMin() != recordMax();
        }

        public FileDef(String name) {
            this.name = name;
        }
    }

    public void diag(Token at, String feature, String message) {
        diagnostics.add(new Diagnostic(at == null ? sourceFile : at.where(), feature, message));
    }

    public void countVerb(String verb) {
        verbCounts.merge(verb, 1, Integer::sum);
    }

    public int statementCount() {
        return verbCounts.values().stream().mapToInt(Integer::intValue).sum();
    }
}
