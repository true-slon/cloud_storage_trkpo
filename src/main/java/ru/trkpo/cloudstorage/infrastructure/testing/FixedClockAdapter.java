package ru.trkpo.cloudstorage.infrastructure.testing;

import ru.trkpo.cloudstorage.application.port.ClockPort;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public class FixedClockAdapter implements ClockPort {

    private final AtomicReference<Instant> currentTime;

    public FixedClockAdapter(Instant initialTime) {
        currentTime = new AtomicReference<>(
                Objects.requireNonNull(initialTime, "initialTime must not be null")
        );
    }

    @Override
    public Instant now() {
        return currentTime.get();
    }

    public void set(Instant instant) {
        currentTime.set(Objects.requireNonNull(instant, "instant must not be null"));
    }

    public void advance(Duration duration) {
        Objects.requireNonNull(duration, "duration must not be null");
        currentTime.updateAndGet(current -> current.plus(duration));
    }
}
