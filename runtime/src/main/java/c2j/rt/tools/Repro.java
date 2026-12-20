package c2j.rt.tools;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeMap;

/**
 * IDCAMS REPRO 대응: 줄 단위 텍스트 데이터를 인덱스 파일 데이터셋(주 키 순 고정 길이 레코드)으로 적재한다.
 * 사용법: Repro <입력.txt> <출력.ksds> <레코드길이> <키오프셋> <키길이> [보조키오프셋:길이 ...]
 * 중복 주 키·보조 키 레코드는 건너뛰고 표준오류에 알린다 (GnuCOBOL 적재 프로그램의 상태 22와 같은 처리).
 */
public final class Repro {
    public static void main(String[] args) throws IOException {
        Path in = Paths.get(args[0]);
        Path out = Paths.get(args[1]);
        int recLen = Integer.parseInt(args[2]);
        int keyOff = Integer.parseInt(args[3]);
        int keyLen = Integer.parseInt(args[4]);
        int alts = args.length - 5;
        int[][] alt = new int[alts][2];
        for (int i = 0; i < alts; i++) {
            String[] p = args[5 + i].split(":");
            alt[i][0] = Integer.parseInt(p[0]);
            alt[i][1] = Integer.parseInt(p[1]);
        }
        java.util.List<Set<String>> altSeen = new java.util.ArrayList<>();
        for (int i = 0; i < alts; i++) {
            altSeen.add(new HashSet<>());
        }
        TreeMap<String, byte[]> data = new TreeMap<>();
        byte[] all = Files.readAllBytes(in);
        int start = 0;
        int loaded = 0;
        int rejected = 0;
        while (start < all.length) {
            int end = start;
            while (end < all.length && all[end] != '\n') {
                end++;
            }
            byte[] rec = new byte[recLen];
            Arrays.fill(rec, (byte) ' ');
            System.arraycopy(all, start, rec, 0, Math.min(recLen, end - start));
            start = end + 1;
            String key = new String(rec, keyOff, keyLen, StandardCharsets.ISO_8859_1);
            boolean ok = !data.containsKey(key);
            for (int i = 0; ok && i < alts; i++) {
                ok = !altSeen.get(i).contains(new String(rec, alt[i][0], alt[i][1], StandardCharsets.ISO_8859_1));
            }
            if (!ok) {
                rejected++;
                System.err.println("REPRO duplicate key skipped: " + key);
                continue;
            }
            for (int i = 0; i < alts; i++) {
                altSeen.get(i).add(new String(rec, alt[i][0], alt[i][1], StandardCharsets.ISO_8859_1));
            }
            data.put(key, rec);
            loaded++;
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        for (byte[] r : data.values()) {
            bos.write(r);
        }
        Files.write(out, bos.toByteArray());
        System.out.println("REPRO " + in.getFileName() + " -> " + out.getFileName() + " loaded=" + loaded + " rejected=" + rejected);
    }
}
