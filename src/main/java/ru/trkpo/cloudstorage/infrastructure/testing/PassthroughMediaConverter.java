package ru.trkpo.cloudstorage.infrastructure.testing;

import ru.trkpo.cloudstorage.application.port.MediaConversionException;
import ru.trkpo.cloudstorage.application.port.MediaConverter;
import ru.trkpo.cloudstorage.application.port.MediaFormat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;

public class PassthroughMediaConverter implements MediaConverter {

    @Override
    public void convert(InputStream source, OutputStream target, MediaFormat outputFormat) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(outputFormat, "outputFormat must not be null");
        try {
            source.transferTo(target);
        } catch (IOException e) {
            throw new MediaConversionException("Could not copy media content", e);
        }
    }
}
