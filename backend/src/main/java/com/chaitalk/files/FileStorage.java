package com.chaitalk.files;

import java.io.IOException;
import java.io.InputStream;

/** Where the bytes live. Metadata and access rules are in MongoDB; this only stores/reads objects by key. */
public interface FileStorage {
    void put(String key, byte[] data, String contentType) throws IOException;

    InputStream get(String key) throws IOException;

    void delete(String key);
}
