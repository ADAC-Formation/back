package com.adac.portail.service;

import org.springframework.web.multipart.MultipartFile;

public interface StorageService {

    String upload(MultipartFile file, String path, String contentType);

    // Octets déjà en mémoire, par exemple la copie d'un support dans une formation (NOTES-08).
    String upload(byte[] content, String path, String contentType);

    byte[] download(String path);

    void delete(String path);
}
