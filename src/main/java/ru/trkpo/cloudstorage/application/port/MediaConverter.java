package ru.trkpo.cloudstorage.application.port;

import java.io.InputStream;
import java.io.OutputStream;

public interface MediaConverter {

    void convert(InputStream source, OutputStream target, MediaFormat outputFormat);
}
