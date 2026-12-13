package ru.trkpo.cloudstorage.web.quota;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestController
@RequestMapping("/api/user")
public class StorageQuotaController {

    private final QuotaService quotaService;

    public StorageQuotaController(QuotaService quotaService) {
        this.quotaService = quotaService;
    }

    @GetMapping("/storage")
    public StorageQuotaResponse getStorageQuota(HttpServletRequest request) {
        var userId = (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
        return StorageQuotaResponse.from(quotaService.getQuota(userId));
    }
}
