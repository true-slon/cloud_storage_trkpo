package ru.trkpo.cloudstorage.application.filesystem;

import java.io.IOException;
import java.io.InputStream;

@FunctionalInterface
public interface UploadContentSource {

    InputStream open() throws IOException;
}
