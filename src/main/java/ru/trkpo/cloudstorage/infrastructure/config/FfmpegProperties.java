package ru.trkpo.cloudstorage.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "cloud-storage.ffmpeg")
public record FfmpegProperties(String executable, Duration timeout) {
}
