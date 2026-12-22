package ru.trkpo.cloudstorage.application;

import org.springframework.http.HttpStatus;

public interface ApplicationError {

    String code();

    HttpStatus status();

    String detail();
}
