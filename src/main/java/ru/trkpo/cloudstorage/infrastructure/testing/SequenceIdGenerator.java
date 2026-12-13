package ru.trkpo.cloudstorage.infrastructure.testing;

import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

public class SequenceIdGenerator implements IdGeneratorPort {

    private final AtomicLong sequence = new AtomicLong();

    @Override
    public UUID nextId() {
        return new UUID(0, sequence.incrementAndGet());
    }
}
