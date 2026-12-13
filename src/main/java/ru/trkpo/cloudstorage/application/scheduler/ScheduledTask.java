package ru.trkpo.cloudstorage.application.scheduler;

import java.time.Instant;

public interface ScheduledTask {

    void run(Instant currentTime);
}
