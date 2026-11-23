package com.ssafy.apseogage.financial.importfile.domain;

import com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.CoupangEatsStatementParser.Result;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

public final class ImportDigest {
    private ImportDigest() {}
    public static String bytes(byte[] bytes) { return HexFormat.of().formatHex(digest().digest(bytes)); }
    public static String framed(Object... values) {
        var digest = digest();
        for (Object value : values) frame(digest, String.valueOf(value));
        return HexFormat.of().formatHex(digest.digest());
    }
    public static String result(Result result) {
        var digest = digest();
        frame(digest, result.formatVersion()); frame(digest, result.fileSha256());
        frame(digest, "rows:" + result.rows().size()); frame(digest, "errors:" + result.errors().size());
        result.rows().stream().sorted(Comparator.comparing(com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.CoupangEatsStatementParser.StatementRow::sheetName).thenComparingInt(com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.CoupangEatsStatementParser.StatementRow::rowNumber)).forEach(row -> {
            frame(digest, row.sheetName()); frame(digest, ""+row.rowNumber()); frame(digest, row.rowSha256());
            new TreeMap<>(row.amounts()).forEach((key,value) -> { frame(digest,key); frame(digest,""+value); });
            new TreeMap<>(row.sourceCells()).forEach((key,value) -> { frame(digest,key); frame(digest,value); });
            row.pendingReasons().stream().sorted().forEach(value -> frame(digest,value));
        });
        result.errors().stream().sorted(Comparator.comparing(com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.CoupangEatsStatementParser.Problem::sheetName).thenComparingInt(com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.CoupangEatsStatementParser.Problem::rowNumber).thenComparing(com.ssafy.apseogage.financial.integration.infrastructure.settlementfile.CoupangEatsStatementParser.Problem::column)).forEach(error -> {
            frame(digest,error.sheetName()); frame(digest,""+error.rowNumber()); frame(digest,error.column()); frame(digest,error.code()); frame(digest,error.message());
        });
        return HexFormat.of().formatHex(digest.digest());
    }
    private static void frame(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes);
    }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
