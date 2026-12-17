package ru.trkpo.cloudstorage.infrastructure.id;

import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;

import java.util.UUID;

@Component
public class UuidIdGenerator implements IdGeneratorPort {

    @Override
    public UUID nextId() {
        return UUID.randomUUID();
    }
}
