package com.ssafy.apseogage.financial.importfile.domain;

/** Private immutable original; implementations must bound reads and never expose locations publicly. */
public interface ImportObjectStorage {
    int MAX_BYTES = 20 * 1024 * 1024;
    String put(byte[] bytes, String sha256);
    byte[] read(String location);
}
