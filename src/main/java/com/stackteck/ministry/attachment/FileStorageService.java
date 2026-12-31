package com.stackteck.ministry.attachment;

public interface FileStorageService {

    StorageProvider provider();

    String upload(byte[] contents, String storageKey, String mimeType);

    byte[] download(String storageKey, String mimeType, boolean attachment);

    void delete(String storageKey, String mimeType);
}
