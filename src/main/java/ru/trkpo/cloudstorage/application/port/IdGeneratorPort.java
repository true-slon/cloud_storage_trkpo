package ru.trkpo.cloudstorage.application.port;

import java.util.UUID;

public interface IdGeneratorPort {

    UUID nextId();
}
