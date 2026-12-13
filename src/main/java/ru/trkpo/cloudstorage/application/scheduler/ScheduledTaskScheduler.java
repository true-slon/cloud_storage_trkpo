package ru.trkpo.cloudstorage.application.scheduler;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.port.ClockPort;

import java.util.List;

@Component
public class ScheduledTaskScheduler {

    private final List<ScheduledTask> tasks;
    private final ClockPort clock;

    public ScheduledTaskScheduler(List<ScheduledTask> tasks, ClockPort clock) {
        this.tasks = tasks;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${cloud-storage.scheduler.fixed-delay:PT1M}")
    public void runTasks() {
        var currentTime = clock.now();
        tasks.forEach(task -> task.run(currentTime));
    }
}
