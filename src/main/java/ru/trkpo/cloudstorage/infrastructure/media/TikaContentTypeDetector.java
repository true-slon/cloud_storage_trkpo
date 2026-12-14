package ru.trkpo.cloudstorage.infrastructure.media;

import org.apache.tika.Tika;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.port.ContentTypeDetector;

@Component
public class TikaContentTypeDetector implements ContentTypeDetector {

    private final Tika tika = new Tika();

    @Override
    public String detect(byte[] contentPrefix, String fileName) {
        return tika.detect(contentPrefix, fileName);
    }
}
