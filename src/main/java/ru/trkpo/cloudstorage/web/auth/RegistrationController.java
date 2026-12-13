package ru.trkpo.cloudstorage.web.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.auth.RegistrationCommand;
import ru.trkpo.cloudstorage.application.auth.RegistrationService;

@RestController
@RequestMapping("/app/v1/auth")
public class RegistrationController {

    private final RegistrationService registrationService;

    public RegistrationController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public RegistrationResponse register(
            @Valid @RequestBody RegistrationRequest request,
            HttpServletRequest servletRequest
    ) {
        var command = new RegistrationCommand(
                request.email(),
                request.password(),
                request.displayName(),
                servletRequest.getRemoteAddr()
        );
        return RegistrationResponse.from(registrationService.register(command));
    }
}
