package ru.trkpo.cloudstorage.infrastructure.time;

import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.port.ClockPort;

import java.time.Instant;

@Component
public class SystemClockAdapter implements ClockPort {

    @Override
    public Instant now() {
        return Instant.now();
    }
}
