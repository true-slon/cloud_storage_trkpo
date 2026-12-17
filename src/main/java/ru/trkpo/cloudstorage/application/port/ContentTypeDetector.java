package ru.trkpo.cloudstorage.application.port;

public interface ContentTypeDetector {

    String detect(byte[] contentPrefix, String fileName);
}
