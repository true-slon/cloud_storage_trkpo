package ru.trkpo.cloudstorage.application.scheduler;

import org.junit.jupiter.api.Test;
import ru.trkpo.cloudstorage.application.port.ClockPort;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduledTaskSchedulerTests {

    @Test
    void passesTheSameClockSnapshotToEveryTask() {
        var currentTime = Instant.parse("2026-01-01T00:00:00Z");
        ClockPort clock = () -> currentTime;
        var receivedTimes = new ArrayList<Instant>();
        var scheduler = new ScheduledTaskScheduler(
                List.of(receivedTimes::add, receivedTimes::add),
                clock
        );

        scheduler.runTasks();

        assertThat(receivedTimes).containsExactly(currentTime, currentTime);
    }
}
