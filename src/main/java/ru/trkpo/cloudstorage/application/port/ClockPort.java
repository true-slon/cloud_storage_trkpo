package ru.trkpo.cloudstorage.application.port;

import java.time.Instant;

public interface ClockPort {

    Instant now();
}
