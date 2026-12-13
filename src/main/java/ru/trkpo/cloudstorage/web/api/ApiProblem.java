package ru.trkpo.cloudstorage.web.api;

public record ApiProblem(
        String type,
        String title,
        int status,
        String detail,
        String code
) {
}
