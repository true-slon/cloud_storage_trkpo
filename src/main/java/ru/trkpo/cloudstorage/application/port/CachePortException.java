package ru.trkpo.cloudstorage.application.port;

import org.zalando.problem.AbstractThrowableProblem;
import org.zalando.problem.Status;

import java.net.URI;
import java.util.Map;

public class CachePortException extends AbstractThrowableProblem {

    private static final URI TYPE = URI.create("about:blank");

    public CachePortException(String message) {
        super(
                TYPE,
                "Cache unavailable",
                Status.SERVICE_UNAVAILABLE,
                message,
                null,
                null,
                Map.of("code", "CACHE_UNAVAILABLE")
        );
    }
}
