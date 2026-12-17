package ru.trkpo.cloudstorage.infrastructure.media;

import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.port.MediaConversionException;
import ru.trkpo.cloudstorage.application.port.MediaConverter;
import ru.trkpo.cloudstorage.application.port.MediaFormat;
import ru.trkpo.cloudstorage.infrastructure.config.FfmpegProperties;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

@Component
public class FfmpegMediaConverter implements MediaConverter {

    private final FfmpegProperties properties;

    public FfmpegMediaConverter(FfmpegProperties properties) {
        this.properties = properties;
        if (properties.executable() == null || properties.executable().isBlank()) {
            throw new IllegalArgumentException("ffmpeg executable must not be blank");
        }
        if (properties.timeout() == null
                || properties.timeout().isZero()
                || properties.timeout().isNegative()) {
            throw new IllegalArgumentException("ffmpeg timeout must be positive");
        }
    }

    @Override
    public void convert(InputStream source, OutputStream target, MediaFormat outputFormat) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(outputFormat, "outputFormat must not be null");

        Path workDirectory;
        try {
            workDirectory = Files.createTempDirectory("cloud-storage-ffmpeg-");
        } catch (IOException e) {
            throw new MediaConversionException("Could not create ffmpeg working directory", e);
        }

        RuntimeException failure = null;
        try {
            convertInDirectory(source, target, outputFormat, workDirectory);
        } catch (MediaConversionException e) {
            failure = e;
            throw e;
        } catch (IOException e) {
            failure = new MediaConversionException("Could not process media with ffmpeg", e);
            throw failure;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            failure = new MediaConversionException("Interrupted while waiting for ffmpeg", e);
            throw failure;
        } finally {
            cleanup(workDirectory, failure);
        }
    }

    private void convertInDirectory(
            InputStream source,
            OutputStream target,
            MediaFormat outputFormat,
            Path workDirectory
    ) throws IOException, InterruptedException {
        Path inputPath = workDirectory.resolve("input");
        Path outputPath = workDirectory.resolve("converted." + outputFormat.extension());
        Path errorPath = workDirectory.resolve("ffmpeg-errors.log");
        Files.copy(source, inputPath);

        List<String> command = new ArrayList<>(List.of(
                properties.executable(),
                "-nostdin",
                "-hide_banner",
                "-loglevel",
                "error",
                "-y",
                "-i",
                inputPath.toString()
        ));
        if (outputFormat == MediaFormat.WEBM) {
            command.addAll(List.of(
                    "-vf",
                    "scale=1280:720:force_original_aspect_ratio=decrease:force_divisible_by=2",
                    "-c:v",
                    "libvpx-vp9",
                    "-b:v",
                    "3500k",
                    "-maxrate",
                    "3500k",
                    "-bufsize",
                    "7000k",
                    "-c:a",
                    "libopus"
            ));
        }
        command.addAll(List.of(
                "-f",
                outputFormat.extension(),
                outputPath.toString()
        ));

        Process process = new ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(errorPath.toFile())
                .start();

        Duration timeout = properties.timeout();
        boolean finished;
        try {
            finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            process.destroyForcibly();
            process.waitFor();
            throw e;
        }
        if (!finished) {
            process.destroyForcibly();
            process.waitFor();
            throw new MediaConversionException("ffmpeg exceeded timeout " + timeout);
        }

        if (process.exitValue() != 0) {
            String errorDetails = Files.exists(errorPath) ? Files.readString(errorPath).trim() : "";
            throw new MediaConversionException(
                    "ffmpeg exited with code " + process.exitValue() + ": " + errorDetails
            );
        }

        try (InputStream converted = Files.newInputStream(outputPath)) {
            converted.transferTo(target);
        }
    }

    private static void cleanup(Path workDirectory, RuntimeException failure) {
        IOException cleanupFailure = null;
        try (Stream<Path> paths = Files.walk(workDirectory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    cleanupFailure = accumulate(cleanupFailure, e);
                }
            }
        } catch (IOException e) {
            cleanupFailure = accumulate(cleanupFailure, e);
        }

        if (cleanupFailure != null) {
            if (failure != null) {
                failure.addSuppressed(cleanupFailure);
            } else {
                throw new MediaConversionException(
                        "Could not clean up ffmpeg working directory",
                        cleanupFailure
                );
            }
        }
    }

    private static IOException accumulate(IOException current, IOException next) {
        if (current == null) {
            return next;
        }
        current.addSuppressed(next);
        return current;
    }
}
